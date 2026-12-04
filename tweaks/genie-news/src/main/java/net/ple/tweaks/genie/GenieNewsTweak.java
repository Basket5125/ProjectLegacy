package net.ple.tweaks.genie;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Revives Google News &amp; Weather 1.3.x ("Genie"). The app POSTs MASF macro requests to
 * {@code http://www.google.com/m/appreq}; service {@code g:gne/r} carries a GENIE_REQUEST protobuf and expects a
 * GENIE_RESPONSE with news stories and a weather forecast. News comes from Google News RSS, weather from Open-Meteo.
 * Every other www.google.com request is passed through unchanged (manifest passthrough rule).
 */
public final class GenieNewsTweak extends AbstractTweak {

    static final String HOST = "www.google.com";
    private static final int MAX_BODY = 256 * 1024;
    private static final long CACHE_MILLIS = 5 * 60 * 1000L;
    private static final long FETCH_TIMEOUT_MILLIS = 20000L;

    private final Map<String, Object[]> cache = Collections.synchronizedMap(new HashMap<String, Object[]>());

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        ctx.router().post(HOST, "/m/appreq", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return appreq(ctx, readBody(request));
            }
        });
        ctx.router().get(HOST, "/m/gne/newsTopics", new Handler() {
            @Override
            public Response handle(Request request) {
                String[] ed = edition(ctx, request.queryParam("hl"), null);
                return Response.bytes(200, "text/plain; charset=utf-8", Proto.utf8(Topics.topicList(ed[0])));
            }
        });
        ctx.log().info("genie-news routes registered");
    }

    Response appreq(TweakContext ctx, byte[] body) throws IOException {
        Masf.MacroRequest macro = Masf.parse(body);
        StringBuilder desc = new StringBuilder();
        for (Masf.Request r : macro.requests) {
            desc.append(' ').append(r.id).append(':').append(r.serviceUri).append('/').append(r.serviceVersion)
                    .append('(').append(r.payload.length).append(')');
        }
        ctx.log().info("MASF client=" + macro.clientVersion + " enc=" + macro.acceptEncodings + " cookie="
                + (macro.cookie != 0) + " requests:" + desc);
        List<Masf.Response> out = new ArrayList<Masf.Response>();
        for (Masf.Request r : macro.requests) {
            out.add(serve(ctx, macro, r));
        }
        return Response.bytes(200, "application/binary", Masf.encode(out));
    }

    private Masf.Response serve(TweakContext ctx, Masf.MacroRequest macro, Masf.Request r) {
        try {
            if (r.serviceUri.equals("g:c")) {
                // CookieService reads one long; any stable non-zero value works.
                long cookie = macro.cookie != 0 ? macro.cookie : 0x504c654c65676163L;
                return new Masf.Response(r.id, 200, longBytes(cookie));
            }
            if (r.serviceUri.endsWith("/l")) {
                return new Masf.Response(r.id, 200, new byte[0]); // click log: accept and drop
            }
            if (r.serviceUri.endsWith("/r")) {
                Genie.Query q = Genie.parseRequest(r.payload);
                byte[] payload = answer(ctx, q);
                ctx.log().info("served " + r.serviceUri + ": " + payload.length + " bytes");
                return new Masf.Response(r.id, 200, payload);
            }
            ctx.log().warn("unknown MASF service " + r.serviceUri);
            return new Masf.Response(r.id, 404, new byte[0]);
        } catch (Exception e) {
            ctx.log().error("MASF request " + r.serviceUri + " failed", e);
            return new Masf.Response(r.id, 500, new byte[0]);
        }
    }

    private byte[] answer(final TweakContext ctx, final Genie.Query q) throws InterruptedException {
        final String[] ed = edition(ctx, q.hl, q.country);
        final List<Genie.Story> stories = Collections.synchronizedList(new ArrayList<Genie.Story>());
        final Genie.Forecast[] forecast = new Genie.Forecast[1];
        List<Thread> work = new ArrayList<Thread>();
        if (q.wantNews) {
            List<String> topics = new ArrayList<String>(q.topics);
            if (topics.isEmpty() && q.customTopics.isEmpty()) {
                topics.add("h");
            }
            for (final String topic : topics) {
                work.add(start(new Runnable() {
                    @Override
                    public void run() {
                        stories.addAll(news(ctx, topic, false, q.perTopic, ed));
                    }
                }));
            }
            for (final String custom : q.customTopics) {
                work.add(start(new Runnable() {
                    @Override
                    public void run() {
                        stories.addAll(news(ctx, custom, true, q.perTopic, ed));
                    }
                }));
            }
        }
        if (q.wantWeather) {
            work.add(start(new Runnable() {
                @Override
                public void run() {
                    forecast[0] = weather(ctx, q, ed[0]);
                }
            }));
        }
        long deadline = System.currentTimeMillis() + FETCH_TIMEOUT_MILLIS;
        for (Thread t : work) {
            t.join(Math.max(1, deadline - System.currentTimeMillis()));
        }
        List<Genie.Story> ordered;
        synchronized (stories) {
            ordered = new ArrayList<Genie.Story>(stories);
        }
        return Genie.encodeResponse(ordered, forecast[0]);
    }

    private List<Genie.Story> news(TweakContext ctx, String topic, boolean custom, int max, String[] ed) {
        List<Genie.Story> out = new ArrayList<Genie.Story>();
        try {
            String xml = fetch(ctx.upstream(), Topics.feedUrl(topic, custom, ed[0], ed[1]));
            String category = custom ? topic : Topics.name(topic, ed[0]);
            for (Rss.Item it : Rss.parse(xml, max)) {
                Genie.Story s = new Genie.Story();
                s.topicId = topic;
                s.category = category;
                s.title = it.title;
                s.url = it.link;
                s.guid = it.guid != null ? it.guid : it.link;
                s.timeMillis = it.timeMillis;
                s.source = it.source != null ? it.source : "Google News";
                s.snippet = it.description;
                out.add(s);
            }
        } catch (Exception e) {
            ctx.log().warn("news topic " + topic + " failed: " + e);
        }
        return out;
    }

    private Genie.Forecast weather(TweakContext ctx, Genie.Query q, String language) {
        try {
            Double lat = q.lat;
            Double lon = q.lon;
            String city = ctx.settings().getString("weatherCity");
            if (q.fakeLocation != null && q.fakeLocation.length() > 0) {
                city = q.fakeLocation;
                lat = null;
            }
            if (lat == null || lon == null || !ctx.settings().getBoolean("useDeviceLocation")) {
                Object[] geo = Weather.parseGeocode(fetch(ctx.upstream(), Weather.geocodeUrl(city, language)));
                if (geo == null) {
                    ctx.log().warn("weather: city not found: " + city);
                    return null;
                }
                lat = (Double) geo[0];
                lon = (Double) geo[1];
                city = String.valueOf(geo[2]);
            }
            return Weather.parseForecast(fetch(ctx.upstream(), Weather.forecastUrl(lat, lon)), city, language);
        } catch (Exception e) {
            ctx.log().warn("weather failed: " + e);
            return null;
        }
    }

    /** {language, country} from the setting, else from the app's request, else pl/PL. */
    private static String[] edition(TweakContext ctx, String hl, String country) {
        String setting = ctx.settings().getString("edition");
        if (setting != null && !setting.equals("auto") && setting.indexOf('-') > 0) {
            return setting.split("-", 2);
        }
        String lang = hl;
        if (lang != null && lang.indexOf('-') > 0) {
            if (country == null || country.length() == 0) {
                country = lang.substring(lang.indexOf('-') + 1);
            }
            lang = lang.substring(0, lang.indexOf('-'));
        } else if (lang != null && lang.indexOf('_') > 0) {
            if (country == null || country.length() == 0) {
                country = lang.substring(lang.indexOf('_') + 1);
            }
            lang = lang.substring(0, lang.indexOf('_'));
        }
        if (lang == null || lang.length() == 0) {
            lang = "pl";
        }
        if (country == null || country.length() == 0) {
            country = "PL";
        }
        return new String[] {lang.toLowerCase(java.util.Locale.US), country.toUpperCase(java.util.Locale.US)};
    }

    private String fetch(UpstreamClient upstream, String url) throws IOException {
        Object[] hit = cache.get(url);
        if (hit != null && System.currentTimeMillis() - ((Long) hit[0]).longValue() < CACHE_MILLIS) {
            return (String) hit[1];
        }
        UpstreamResponse r = upstream.execute(UpstreamRequest.get(url));
        try {
            if (r.statusCode() != 200) {
                throw new IOException("HTTP " + r.statusCode() + " for " + url);
            }
            String body = r.bodyAsString();
            cache.put(url, new Object[] {Long.valueOf(System.currentTimeMillis()), body});
            return body;
        } finally {
            r.close();
        }
    }

    private static Thread start(Runnable r) {
        Thread t = new Thread(r, "genie-fetch");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static byte[] readBody(Request request) throws IOException {
        InputStream in = request.body();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) {
                throw new IOException("MASF request too large");
            }
        }
        return out.toByteArray();
    }

    private static byte[] longBytes(long v) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) v;
            v >>>= 8;
        }
        return b;
    }
}
