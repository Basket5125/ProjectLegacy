package net.ple.tweaks.tunein;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * TuneIn Radio 11.x: the station list still comes from the live OPML API over plain HTTP, but most stations now
 * stream over HTTPS with TLS 1.2, which the app's player cannot open. Tune.ashx answers are passed through with every
 * {@code https://} stream URL rewritten to {@code http://opml.radiotime.com/ple/stream?u=...}; that path is served by
 * PLE, which opens the real stream with modern TLS and relays the bytes. Playlists (.pls/.m3u/.m3u8) fetched through
 * the relay get the same rewrite, so nested HTTPS links work too. Station logos on the TuneIn CDN are switched back
 * to plain HTTP, which the CDN still serves.
 */
public final class TuneInTweak extends AbstractTweak {

    static final String HOST = "opml.radiotime.com";
    static final String RELAY = "http://" + HOST + "/ple/stream?u=";
    private static final Pattern HTTPS = Pattern.compile("https://[^\\s\"'<>]+");
    /** OPML pages whose station logos point at the HTTPS CDN; Tune.ashx also carries the stream links. */
    static final String[] PAGES = {"/Tune.ashx", "/Describe.ashx", "/Browse.ashx", "/Search.ashx", "/Recommend.ashx"};
    private static final Pattern LOGO_CDN = Pattern.compile("https:(\\\\?/\\\\?/cdn-[a-z0-9-]+\\.tunein\\.com)");
    private static final int PLAYLIST_MAX = 256 * 1024;

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        for (final String path : PAGES) {
            ctx.router().get(HOST, path, new Handler() {
                @Override
                public Response handle(Request request) throws Exception {
                    return page(ctx.upstream(), request, path);
                }
            });
        }
        ctx.router().get(HOST, "/ple/stream", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return relay(ctx.upstream(), request);
            }
        });
    }

    private static Response page(UpstreamClient upstream, Request request, String path) throws Exception {
        String q = request.rawQuery();
        UpstreamRequest up = UpstreamRequest.get("http://" + HOST + path + (q == null ? "" : "?" + q));
        copy(request, up, "User-Agent");
        UpstreamResponse r = upstream.execute(up);
        try {
            String type = r.header("Content-Type");
            String body = rewrite(logos(r.bodyAsString()), null);
            return Response.bytes(r.statusCode(), type == null ? "text/plain; charset=utf-8" : type,
                    body.getBytes("UTF-8"));
        } finally {
            r.close();
        }
    }

    private static Response relay(UpstreamClient upstream, Request request) throws Exception {
        String url = request.queryParam("u");
        if (url == null || !url.toLowerCase(Locale.US).startsWith("https://")) {
            return Response.status(400);
        }
        UpstreamRequest up = UpstreamRequest.get(url);
        copy(request, up, "User-Agent");
        copy(request, up, "Icy-MetaData");
        copy(request, up, "Range");
        UpstreamResponse r = upstream.execute(up);
        String type = r.header("Content-Type");
        if (type == null) {
            type = "application/octet-stream";
        }
        if (isPlaylist(url, type)) {
            try {
                String text = readCapped(r.body());
                return Response.bytes(r.statusCode(), type, rewrite(text, url).getBytes("UTF-8"));
            } finally {
                r.close();
            }
        }
        Response out = Response.stream(r.statusCode(), type, r.body(), r.contentLength());
        for (String name : r.headerNames()) {
            String lower = name.toLowerCase(Locale.US);
            if (lower.startsWith("icy-") || lower.equals("content-range") || lower.equals("accept-ranges")) {
                String v = r.header(name);
                if (v != null) {
                    out.header(name, v);
                }
            }
        }
        return out;
    }

    /**
     * Rewrites every HTTPS URL in {@code text} to the relay. With {@code base} set (an M3U/M3U8 playlist), relative
     * entries are first resolved against it so they keep working once the playlist is served from the relay.
     */
    static String rewrite(String text, String base) throws UnsupportedEncodingException {
        if (base != null) {
            StringBuilder sb = new StringBuilder(text.length() + 64);
            for (String line : text.split("\r?\n", -1)) {
                String t = line.trim();
                if (t.length() > 0 && !t.startsWith("#") && t.indexOf("://") < 0 && t.indexOf('=') < 0) {
                    try {
                        line = URI.create(base).resolve(t).toString();
                    } catch (IllegalArgumentException ignored) {
                        // keep the line as it is
                    }
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(line);
            }
            text = sb.toString();
        }
        Matcher m = HTTPS.matcher(text);
        StringBuffer out = new StringBuffer(text.length() + 64);
        while (m.find()) {
            String u = m.group().replace("\\/", "/").replace("&amp;", "&");
            m.appendReplacement(out, Matcher.quoteReplacement(RELAY + URLEncoder.encode(u, "UTF-8")));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** The logo CDN still serves plain HTTP, which the app's image loader can open. */
    static String logos(String text) {
        return LOGO_CDN.matcher(text).replaceAll("http:$1");
    }

    static String unwrap(String relayUrl) throws UnsupportedEncodingException {
        return URLDecoder.decode(relayUrl.substring(RELAY.length()), "UTF-8");
    }

    static boolean isPlaylist(String url, String type) {
        String path = url.toLowerCase(Locale.US);
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        String t = type.toLowerCase(Locale.US);
        return path.endsWith(".pls") || path.endsWith(".m3u") || path.endsWith(".m3u8")
                || t.contains("mpegurl") || t.contains("scpls") || t.contains("pls+xml") || t.startsWith("text/");
    }

    private static String readCapped(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0 && buf.size() < PLAYLIST_MAX) {
            buf.write(b, 0, n);
        }
        return buf.toString("UTF-8");
    }

    private static void copy(Request from, UpstreamRequest to, String name) {
        String v = from.header(name);
        if (v != null) {
            to.header(name, v);
        }
    }
}
