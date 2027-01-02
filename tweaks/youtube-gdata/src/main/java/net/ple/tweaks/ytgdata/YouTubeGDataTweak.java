package net.ple.tweaks.ytgdata;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.Router;
import net.ple.sdk.TweakContext;

/**
 * Revives the old YouTube Android apps (GData v2 API, versions 2.x–5.x) by answering their requests to
 * gdata.youtube.com (and a few www.youtube.com paths) with data from today's YouTube. The endpoint code is a port of
 * the viitube proxy (MIT, same author as the user); this class maps the proxy's route table onto the PLE router and
 * converts requests and responses.
 */
public final class YouTubeGDataTweak extends AbstractTweak {

    static final String GDATA = "gdata.youtube.com";
    static final String WWW = "www.youtube.com";
    /**
     * Community GData server several re-hosted 4.x/5.x builds were pointed at (e.g. the 4.1.23 build on the test
     * phone); answered exactly like gdata.youtube.com.
     */
    static final String TRUEHOSTING = "gdatav2.truehosting.net";

    /** Host header without a trailing {@code :port}. */
    static String stripPort(String host) {
        int colon = host.lastIndexOf(':');
        return colon > 0 && host.indexOf(']') < colon ? host.substring(0, colon) : host;
    }

    /** Proxy route table (ProxyServer.registerRoutes), GData part. Order does not matter: the router picks the most specific. */
    static final Object[][] GDATA_ROUTES = {
        {"/youtube/accounts/registerDevice", new RegisterDeviceEndpoint()},
        {"/schemas/2007/categories.cat", new CategoriesSchemeEndpoint()},
        {"/feeds/api/standardfeeds/*/most_popular", new MostPopularEndpoint()},
        {"/feeds/api/standardfeeds/*/most_popular/*", new MostPopularEndpoint()},
        {"/feeds/api/standardfeeds/*/*", new MostPopularEndpoint()},
        {"/feeds/api/standardfeeds/*", new MostPopularEndpoint()},
        {"/feeds/api/charts/live/events/live_now", new LiveEventsEndpoint()},
        {"/feeds/api/videoCategories", new VideoCategoriesEndpoint()},
        {"/feeds/api/videos/categories", new VideoCategoriesEndpoint()},
        {"/feeds/api/channels", new ChannelSearchEndpoint()},
        {"/feeds/api/channels/*", new ChannelEndpoint("channel")},
        {"/feeds/api/videos", new InnertubeEndpoint("search")},
        {"/feeds/api/videos/*/comments", new InnertubeEndpoint("comments")},
        {"/feeds/api/videos/*/captions", new CaptionsEndpoint("gdata")},
        {"/feeds/api/videos/*/related", new InnertubeEndpoint("related")},
        {"/feeds/api/users/*/uploads", new ChannelEndpoint("uploads")},
        {"/feeds/api/users/*/playlists", new ChannelEndpoint("playlists")},
        {"/feeds/api/users/*/playlists/*", new PlaylistEndpoint(true)},
        {"/feeds/api/users/*/activity", new ChannelEndpoint("activity")},
        {"/feeds/api/users/*/events", new ChannelEndpoint("activity")},
        {"/feeds/api/events", new ChannelEndpoint("events")},
        {"/feeds/api/users/*", new ChannelEndpoint("channel")},
        {"/feeds/api/playlists/*", new PlaylistEndpoint()},
        {"/video/*", new VideoRedirectEndpoint()},
        {"/feeds/api/videos/*", new VideoInfoEndpoint()},
        {"/feeds/player/videos/*", new VideoInfoEndpoint()},
        {"/api/timedtext", new CaptionsEndpoint()},
        {"/timedtext", new CaptionsEndpoint()},
        {"/complete/search", new InnertubeEndpoint("suggestions")},
        {"/get_video", new VideoRedirectEndpoint()},
        {"/getraw", new VideoRedirectEndpoint()},
        // The account routes (GDataAccountEndpoint): answered from the PLE YouTube session for an app that sends the
        // token GmsAuthHandler issued, signed out otherwise.
        {"/feeds/api/users", new GDataAccountEndpoint("users")},
        {"/feeds/api/users/default", new GDataAccountEndpoint("profile")},
        {"/feeds/api/users/default/*", new GDataAccountEndpoint("feed")},
        {"/feeds/api/users/default/*/*", new GDataAccountEndpoint("feed")},
        {"/feeds/api/users/*/favorites", new GDataAccountEndpoint("favorites")},
        {"/feeds/api/videos/*/ratings", new GDataAccountEndpoint("ratings")},
        {"/feeds/api/playlists/*/*", new GDataAccountEndpoint("playlist")},
        {"/feeds/api/users/*/icon", new StubEndpoint()},
        // Pictures the 2017-2019 InnerTube answers point at (category icons, "+", profile).
        {"/proxy/icon/*", new IconEndpoint()},
    };

    /** Paths on www.youtube.com the old apps call; the rest of that host is passed through. */
    static final Object[][] WWW_ROUTES = {
        {"/get_video", new VideoRedirectEndpoint()},
        {"/channel_fh264_getvideo", new VideoRedirectEndpoint()},
        {"/get_480", new VideoRedirectEndpoint()},
        {"/exp_hd", new VideoRedirectEndpoint()},
        {"/ple/stream/*", new StreamRelayEndpoint()},
        {"/api/timedtext", new CaptionsEndpoint()},
        {"/timedtext", new CaptionsEndpoint()},
    };

    private static final String[] METHODS = {"GET", "POST", "PUT", "DELETE"};

    @Override
    public void onLoad(TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        Host.log = ctx.log();
        Host.upstream = ctx.upstream();
        Host.settings = ctx.settings();
        Host.storage = ctx.storage();
        Host.cacheDir = Host.findCacheDir();
        YouTubeAuth.reload();
        register(ctx.router(), GDATA, GDATA_ROUTES);
        register(ctx.router(), TRUEHOSTING, GDATA_ROUTES);
        register(ctx.router(), WWW, WWW_ROUTES);
        // Unmodified 4.x builds register the device at www.google.com before anything else; without an answer the app
        // does not start. Other www.google.com paths are forwarded to Google by the engine.
        // YouTube 5.x asks an early InnerTube "player" (protobuf) on www.googleapis.com; only that path is handled,
        // every other googleapis.com path goes to Google (other Google apps use the host).
        // YouTube 10.x (2015) uses the same protobuf InnerTube API as 12.x, but on www.googleapis.com; its player
        // call carries the video id in the body, 5.x's in the "id" query parameter.
        register(ctx.router(), "www.googleapis.com", new Object[][] {
            {"/youtubei/v1/player", new PlayerSwitch(new PlayerProtoEndpoint(), new YoutubeiEndpoint("player"))},
            {"/youtube/v3/*", new DataApiV3Endpoint()},
            {"/youtubei/v1/browse", new YoutubeiEndpoint("browse")},
            {"/youtubei/v1/next", new YoutubeiEndpoint("next")},
            {"/youtubei/v1/search", new YoutubeiEndpoint("search")},
            {"/youtubei/v1/guide", new YoutubeiEndpoint("guide")},
            {"/youtubei/v1/navigation/resolve_url", new YoutubeiEndpoint("resolve_url")},
            {"/youtubei/v1/config", new YoutubeiEndpoint("config")},
            {"/youtubei/v1/account/accounts_list", new YoutubeiEndpoint("accounts_list")},
            // 5.10-5.18 register the device here, not on youtubei.googleapis.com.
            {"/deviceregistration/v1/devices", new YoutubeiEndpoint("deviceregistration")},
            {"/youtubei/v1/*", new YoutubeiEndpoint("unknown")},
            {"/youtubei/v1/*/*", new YoutubeiEndpoint("unknown")},
            // 10.x reads comments from the Google+ API.
            // The stream id is the URL-encoded watch link; routes match the decoded path.
            {"/plus/v1whitelisted/streams/http://www.youtube.com/*/activities/filtered", new PlusCommentsEndpoint()},
            {"/plus/v1whitelisted/activities/*/comments", new PlusCommentsEndpoint()},
        });
        // YouTube 10.x-12.x (2015-2017): the protobuf InnerTube API on youtubei.googleapis.com (ported from the
        // viitube proxy's YoutubeiEndpoint). Other paths of the host go to Google.
        register(ctx.router(), "youtubei.googleapis.com", new Object[][] {
            {"/youtubei/v1/browse", new YoutubeiEndpoint("browse")},
            {"/youtubei/v1/next", new YoutubeiEndpoint("next")},
            {"/youtubei/v1/player", new YoutubeiEndpoint("player")},
            {"/youtubei/v1/search", new YoutubeiEndpoint("search")},
            {"/youtubei/v1/guide", new YoutubeiEndpoint("guide")},
            {"/youtubei/v1/navigation/resolve_url", new YoutubeiEndpoint("resolve_url")},
            {"/youtubei/v1/config", new YoutubeiEndpoint("config")},
            {"/youtubei/v1/account/accounts_list", new YoutubeiEndpoint("accounts_list")},
            {"/deviceregistration/v1/devices", new YoutubeiEndpoint("deviceregistration")},
            // Everything else under /youtubei/v1 (liking, subscribing, notifications): YoutubeiEndpoint's fallback.
            {"/youtubei/v1/*", new YoutubeiEndpoint("unknown")},
            {"/youtubei/v1/*/*", new YoutubeiEndpoint("unknown")},
        });
        // Google Play services' token endpoint: YouTube's own sign-in, answered from the PLE session (GmsAuthHandler).
        ctx.router().route("POST", GmsAuthHandler.HOST, GmsAuthHandler.PATH, new GmsAuthHandler());
        // GSF's checkin: YouTube's minimum-version settings are reset in Google's answer (no root needed).
        ctx.router().route("POST", CheckinFilter.HOST, CheckinFilter.PATH, new CheckinFilter());
        // YouTube 5.x reads captions from video.google.com/timedtext (type=list, then type=track).
        register(ctx.router(), "video.google.com", new Object[][] {
            {"/timedtext", new CaptionsEndpoint()},
        });
        register(ctx.router(), "www.google.com", new Object[][] {
            {"/youtube/accounts/registerDevice", new RegisterDeviceEndpoint()},
        });
        ctx.log().info("youtube-gdata routes registered (cache " + (Host.cacheDir != null ? Host.cacheDir : "memory only")
                + ")");
    }

    @Override
    public void onEnable() throws Exception {
        UpdateCheckBypass.apply(context(), true);
        PlusServiceBlock.apply(context(), true);
        SignOutKeeper.apply(context(), true);
        // Rebuild the home page once a day at night, so YT apps open on a ready cache.
        HomePreloader.start();
    }

    @Override
    public void onDisable() throws Exception {
        // ADR-0015 §4: undo root changes when the tweak is turned off.
        UpdateCheckBypass.apply(context(), false);
        PlusServiceBlock.apply(context(), false);
        SignOutKeeper.apply(context(), false);
        HomePreloader.stop();
    }

    @Override
    public void onUnload() throws Exception {
        // An update loads the new classes next to these; whatever still points at them (a
        // request finishing, a pool thread waiting out its idle time) should not also keep
        // tens of megabytes of answers, which every garbage collection would walk through.
        HomePreloader.stop();
        PlayerLookup.clearMemory();
        YoutubeiEndpoint.clearMemory();
        InnertubeEndpoint.clearMemory();
        ChannelEndpoint.clearMemory();
        PlaylistEndpoint.clearMemory();
        InvidiousLookup.clearMemory();
        ChannelNames.clearMemory();
        AudioWarmup.clearMemory();
        VideoRedirectEndpoint.clearMemory();
        Mp4Mux.clearMemory();
        super.onUnload();
    }

    private static void register(Router router, String host, Object[][] routes) {
        for (Object[] r : routes) {
            String pattern = (String) r[0];
            Endpoint endpoint = (Endpoint) r[1];
            String sdkPattern = toSdkPattern(pattern);
            Handler handler = new EndpointHandler(endpoint, pattern);
            for (String m : METHODS) {
                router.route(m, host, sdkPattern, handler);
            }
        }
    }

    /** The Authorization scheme only (never the credential), for the request log: "no auth" when absent. */
    static String authScheme(NanoHTTPD.IHTTPSession session) {
        String auth = session.getHeaders().get("authorization");
        if (auth == null || auth.trim().isEmpty()) return "no auth";
        String scheme = auth.trim().split("[\\s=]", 2)[0];
        return scheme.length() > 20 ? "auth" : scheme;
    }

    /** Proxy "*" segments become SDK {pN} parameters. */
    static String toSdkPattern(String pattern) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String seg : pattern.substring(1).split("/")) {
            sb.append('/');
            sb.append(seg.equals("*") ? "{p" + (n++) + "}" : seg);
        }
        return sb.toString();
    }

    /** Runs one proxy endpoint for an engine request. */
    static final class EndpointHandler implements Handler {
        private final Endpoint endpoint;
        private final int params;

        EndpointHandler(Endpoint endpoint, String pattern) {
            this.endpoint = endpoint;
            int count = 0;
            for (String seg : pattern.split("/")) {
                if (seg.equals("*")) {
                    count++;
                }
            }
            this.params = count;
        }

        @Override
        public Response handle(Request request) throws Exception {
            String[] pathParams = new String[params];
            for (int i = 0; i < params; i++) {
                pathParams[i] = request.pathParam("p" + i);
            }
            long started = System.currentTimeMillis();
            Session session = new Session(request);
            // A GData request without the token GmsAuthHandler issued is the app signed out: nothing of the account
            // may be read for it (the proxy's rule). Other hosts decide this themselves.
            boolean gdata = GDATA.equalsIgnoreCase(stripPort(request.host()))
                    || TRUEHOSTING.equalsIgnoreCase(stripPort(request.host()));
            boolean authorized = gdata && GDataAccountEndpoint.authorized(session);
            if (gdata) YouTubeAuth.setAnonymous(!authorized);
            if (authorized && YouTubeAuth.usesPhoneAccount()) YouTubeAuth.ensureAccount(Config.get());
            NanoHTTPD.Response r;
            try {
                r = endpoint instanceof VideoRedirectEndpoint ? video(request, session, pathParams)
                        : endpoint.handle(session, pathParams, Config.get(), Ctx.INSTANCE);
            } finally {
                if (gdata) YouTubeAuth.setAnonymous(false);
            }
            // One line per request (no headers, no query values beyond the path): what the old app asked for.
            Log.i("req", request.method() + " " + request.host() + request.path() + " -> "
                    + (r == null ? 404 : r.status.getRequestStatus()) + " " + (System.currentTimeMillis() - started)
                    + "ms" + (gdata ? (authorized ? " [account]" : " [" + authScheme(session) + "]") : ""));
            return convert(r);
        }

        /** A video's stream: see {@link SlowAnswers}. */
        private NanoHTTPD.Response video(Request request, final Session session, final String[] pathParams)
                throws Exception {
            final boolean anonymous = YouTubeAuth.isAnonymousRequest();
            String query = request.rawQuery();
            return VIDEOS.answer(new java.util.concurrent.Callable<NanoHTTPD.Response>() {
                @Override
                public NanoHTTPD.Response call() throws Exception {
                    boolean before = YouTubeAuth.isAnonymousRequest();
                    YouTubeAuth.setAnonymous(anonymous);
                    try {
                        return endpoint.handle(session, pathParams, Config.get(), Ctx.INSTANCE);
                    } finally {
                        YouTubeAuth.setAnonymous(before);
                    }
                }
            }, request.scheme() + "://" + request.host() + request.path()
                    + (query == null || query.length() == 0 ? "" : "?" + query), session.getParms().get(SlowAnswers.PARAM));
        }
    }

    private static final SlowAnswers VIDEOS = new SlowAnswers(SlowAnswers.ROUND_MS);

    static Response convert(NanoHTTPD.Response r) {
        if (r == null) {
            return Response.status(404);
        }
        int status = r.status.getRequestStatus();
        Response out;
        if (r.data == null || r.length == 0) {
            out = Response.status(status);
            if (r.mimeType != null && r.length == 0 && status != 204 && status != 304 && status != 302) {
                out = Response.bytes(status, r.mimeType, new byte[0]);
            }
        } else {
            out = Response.stream(status, r.mimeType != null ? r.mimeType : "application/octet-stream", r.data,
                    r.length);
        }
        for (String[] h : r.headers) {
            String name = h[0].toLowerCase(Locale.US);
            if (name.equals("content-length") || name.equals("connection") || name.equals("transfer-encoding")
                    || name.equals("keep-alive") || name.equals("content-type")) {
                continue;
            }
            out.header(h[0], h[1]);
        }
        return out;
    }

    /** NanoHTTPD-style view of an engine request. */
    static final class Session implements NanoHTTPD.IHTTPSession {
        private final Request request;
        private Map<String, String> headers;
        private Map<String, String> parms;

        Session(Request request) {
            this.request = request;
        }

        @Override
        public Map<String, String> getHeaders() {
            if (headers == null) {
                Map<String, String> m = new HashMap<String, String>();
                for (String name : request.headerNames()) {
                    m.put(name.toLowerCase(Locale.US), request.header(name));
                }
                // Every link the ported code writes into a feed uses the request's Host as its base. Always answer as
                // gdata.youtube.com, so links point at the real GData host the tweak intercepts — never at the
                // re-hosting server some patched builds used (gdatav2.truehosting.net) or at a loopback address.
                String host = m.get("host");
                if (host == null || !GDATA.equalsIgnoreCase(stripPort(host))) {
                    m.put("host", GDATA);
                }
                headers = m;
            }
            return headers;
        }

        @Override
        public Map<String, String> getParms() {
            if (parms == null) {
                parms = parseQuery(request.rawQuery());
            }
            return parms;
        }

        @Override
        public NanoHTTPD.Method getMethod() {
            try {
                return NanoHTTPD.Method.valueOf(request.method());
            } catch (IllegalArgumentException e) {
                return NanoHTTPD.Method.GET;
            }
        }

        @Override
        public String getUri() {
            return request.path();
        }

        @Override
        public java.io.InputStream getInputStream() {
            java.io.InputStream in = null;
            try {
                in = request.body();
            } catch (java.io.IOException e) {
                Log.i("req", "body unreadable: " + e);
            }
            return in != null ? in : new java.io.ByteArrayInputStream(new byte[0]);
        }
    }

    /** First value per name, URL-decoded (NanoHTTPD getParms semantics). */
    static Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new HashMap<String, String>();
        if (raw == null || raw.length() == 0) {
            return m;
        }
        List<String> pairs = new ArrayList<String>();
        for (String p : raw.split("&")) {
            pairs.add(p);
        }
        for (String p : pairs) {
            if (p.length() == 0) {
                continue;
            }
            int eq = p.indexOf('=');
            String k = decode(eq < 0 ? p : p.substring(0, eq));
            String v = eq < 0 ? "" : decode(p.substring(eq + 1));
            if (!m.containsKey(k)) {
                m.put(k, v);
            }
        }
        return m;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        } catch (IllegalArgumentException e) {
            return s;
        }
    }
}
