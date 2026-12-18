package net.ple.tweaks.ytgdata;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

import net.ple.sdk.UpstreamResponse;

/**
 * {@code GET http://www.youtube.com/ple/stream/TOKEN}: the media file of a link this tweak handed to the player,
 * fetched by the engine. The phone's media player (Android 4.4's stagefright) cannot open today's HTTPS video hosts
 * (root CAs such as GTS Root R4 and ECDSA certificates it does not know), so the player gets a plain-HTTP link on a
 * host PLE already handles, and the engine makes the HTTPS request with its own up-to-date TLS stack.
 *
 * <p>Only links the tweak registered itself are served, by an unguessable token: this is not an open proxy. Range
 * requests are passed on, so seeking works.
 */
public class StreamRelayEndpoint implements Endpoint {

    static final String PATH = "/ple/stream/";
    private static final int MAX_LINKS = 64;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, String> LINKS = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_LINKS;
        }
    };

    /** A relay link for {@code url}; links that are not HTTPS need no relay and are returned unchanged. */
    static String relay(String url) {
        if (url == null || !url.startsWith("https://")) {
            return url;
        }
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        StringBuilder token = new StringBuilder(32);
        for (byte x : b) {
            token.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        synchronized (LINKS) {
            LINKS.put(token.toString(), url);
        }
        return "http://www.youtube.com" + PATH + token;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params, Config config, Ctx context)
            throws Exception {
        String token = params.length > 0 ? params[0] : "";
        String url;
        synchronized (LINKS) {
            url = LINKS.get(token);
        }
        if (url == null) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "unknown link");
        }
        // Identify the tweak to the upstream (usually an Invidious instance) instead of forwarding the player's
        // own User-Agent; the instance-list maintainer asks every request to name the project. Range is still
        // forwarded so seeking works. googlevideo, the other upstream, accepts this User-Agent just as well.
        final UpstreamResponse r = HttpClient.open(url, session.getHeaders().get("range"),
                InvidiousLookup.INVIDIOUS_USER_AGENT);
        final int code = r.statusCode();
        long length = -1;
        String lengthHeader = r.header("Content-Length");
        try {
            if (lengthHeader != null) length = Long.parseLong(lengthHeader.trim());
        } catch (NumberFormatException ignored) {
            length = -1;
        }
        if (length < 0 || session.getMethod() == NanoHTTPD.Method.HEAD) {
            r.close();
            if (length < 0) {
                return NanoHTTPD.newFixedLengthResponse(status(code), "text/plain", "");
            }
        }
        InputStream body = session.getMethod() == NanoHTTPD.Method.HEAD
                ? new java.io.ByteArrayInputStream(new byte[0])
                : new FilterInputStream(r.body()) {
                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            r.close();
                        }
                    }
                };
        String type = r.header("Content-Type");
        NanoHTTPD.Response out = NanoHTTPD.newFixedLengthResponse(status(code),
                type != null ? type : "video/mp4", body, length);
        String range = r.header("Content-Range");
        if (range != null) out.addHeader("Content-Range", range);
        out.addHeader("Accept-Ranges", "bytes");
        out.addHeader("Cache-Control", "no-cache, no-store");
        return out;
    }

    private static NanoHTTPD.Response.IStatus status(final int code) {
        for (NanoHTTPD.Response.Status s : NanoHTTPD.Response.Status.values()) {
            if (s.getRequestStatus() == code) return s;
        }
        return new NanoHTTPD.Response.IStatus() {
            @Override
            public int getRequestStatus() {
                return code;
            }

            @Override
            public String getDescription() {
                return code == 403 ? "Forbidden" : "Status " + code;
            }
        };
    }
}
