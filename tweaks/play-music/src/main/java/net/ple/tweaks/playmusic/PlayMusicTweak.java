package net.ple.tweaks.playmusic;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;

/**
 * Revives the unmodified Google Play Music app (5.1, the "skyjam" API) with YouTube Music. The request handling is
 * ported from the viitube proxy (MIT); the app reaches it through PLE's interception of
 * {@code www.googleapis.com/sj/...} and {@code android.clients.google.com/music/...}.
 */
public final class PlayMusicTweak extends AbstractTweak {

    static final String API_HOST = "www.googleapis.com";
    static final String STREAM_HOST = "android.clients.google.com";
    private static final String[] METHODS = {"GET", "POST", "PUT", "DELETE"};
    /** The app's paths are /sj/v1/<call>[/<id>...]; the router has no catch-all, so a few depths are listed. */
    private static final int MAX_DEPTH = 5;

    private final GpmEndpoint endpoint = new GpmEndpoint();
    private Config config;
    private Context context;

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        Log.use(ctx.log());
        HttpClient.use(ctx.upstream());
        config = new Config(ctx.settings());
        context = new Context(ctx.storage());
        Handler handler = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return serve(request);
            }
        };
        for (String method : METHODS) {
            StringBuilder pattern = new StringBuilder("/sj/v1");
            for (int depth = 1; depth <= MAX_DEPTH; depth++) {
                pattern.append("/{p").append(depth).append('}');
                ctx.router().route(method, API_HOST, pattern.toString(), handler);
            }
        }
        ctx.router().route("GET", STREAM_HOST, "/music/mplay", handler);
        ctx.router().route("GET", STREAM_HOST, "/music/fplay", handler);
        // The app's image loader fetches art with POST.
        ctx.router().route("GET", STREAM_HOST, GpmEndpoint.ART_PATH + "{id}", handler);
        ctx.router().route("POST", STREAM_HOST, GpmEndpoint.ART_PATH + "{id}", handler);
        ctx.log().info("play-music routes registered on " + API_HOST + "/sj/v1 and " + STREAM_HOST + "/music");
    }

    @Override
    public void onUnload() throws Exception {
        GpmStream.clearMemory();
        GpmEndpoint.clearMemory();
        super.onUnload();
    }

    private Response serve(Request request) throws Exception {
        Nano.Response r = endpoint.handle(new Session(request), new String[0], config, context);
        Response out;
        if (r.length >= 0) {
            out = Response.stream(r.status.code, r.mime, r.body, r.length);
        } else {
            out = Response.stream(r.status.code, r.mime, r.body, -1);
        }
        for (String[] h : r.headers) {
            out.header(h[0], h[1]);
        }
        return out;
    }

    /** NanoHTTPD-shaped view of a PLE request. */
    static final class Session implements Nano.IHTTPSession {
        private final Request request;
        private final Map<String, String> parms = new HashMap<String, String>();
        private final Map<String, String> headers = new HashMap<String, String>();

        Session(Request request) {
            this.request = request;
            String raw = request.rawQuery();
            if (raw != null && raw.length() > 0) {
                for (String pair : raw.split("&")) {
                    int eq = pair.indexOf('=');
                    String name = eq < 0 ? pair : pair.substring(0, eq);
                    if (!parms.containsKey(name)) {
                        parms.put(name, request.queryParam(name));
                    }
                }
            }
            for (String name : request.headerNames()) {
                headers.put(name.toLowerCase(Locale.US), request.header(name));
            }
        }

        @Override
        public String getUri() {
            return request.path();
        }

        @Override
        public Nano.Method getMethod() {
            String m = request.method();
            for (Nano.Method value : Nano.Method.values()) {
                if (value.name().equals(m)) {
                    return value;
                }
            }
            return Nano.Method.OTHER;
        }

        @Override
        public Map<String, String> getParms() {
            return parms;
        }

        @Override
        public Map<String, String> getHeaders() {
            return headers;
        }

        @Override
        public String getQueryParameterString() {
            String raw = request.rawQuery();
            return raw == null ? "" : raw;
        }

        @Override
        public InputStream getInputStream() {
            try {
                return request.body();
            } catch (IOException e) {
                return null;
            }
        }
    }
}
