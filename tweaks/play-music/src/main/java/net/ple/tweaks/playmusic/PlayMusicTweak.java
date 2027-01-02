package net.ple.tweaks.playmusic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONObject;

/** Revives the unmodified Google Play Music app (5.x) with the music of YouTube Music. */
public final class PlayMusicTweak extends AbstractTweak {
    private static final String API_HOST = "www.googleapis.com";
    private static final String API = "/sj/v1/";
    private static final String STREAM_HOST = "android.clients.google.com";
    private static final String FEATURE = "subscription";
    private static final String HELP = "https://github.com/Basket5125/ple-official/blob/main/docs/play-music.md";
    /** The router has no catch-all, so a few depths are listed. */
    private static final int MAX_DEPTH = 3;

    private ThreadPoolExecutor parts;
    private Web web;
    private Streams streams;
    private Catalog catalog;
    private Skyjam skyjam;

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        final Log log = new Log() {
            public void info(String m) {
                ctx.log().info(m);
            }

            public void debug(String m) {
                ctx.log().debug(m);
            }

            public void tell(String title, String text) {
                ctx.log().info(title + ": " + text);
                ctx.notifyUser(title, text, HELP);
            }
        };
        parts = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(),
                new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "play-music");
                t.setDaemon(true);
                return t;
            }
        });
        parts.allowCoreThreadTimeOut(true);
        web = new PleWeb(ctx.upstream());
        Locale here = Locale.getDefault();
        String country = here.getCountry().length() == 2 ? here.getCountry() : "US";
        YouTube tube = new YouTube(web, here.getLanguage().length() == 2 ? here.getLanguage() : "en", country);
        streams = new Streams(tube, log);
        catalog = new Catalog(tube, new File(ctx.dataDir(), "recordings.txt"));
        skyjam = new Skyjam(catalog, new Library(new File(ctx.dataDir(), "library.json"), log), parts, log,
                country);
        routes(ctx);
        final RootAccess root = ctx.root(FEATURE);
        if (root != null) {
            parts.execute(new Runnable() {
                public void run() {
                    try {
                        log.info(Subscription.turnOn(root, ctx.dataDir()));
                    } catch (IOException e) {
                        log.info("subscription: " + e.getMessage());
                    } catch (RuntimeException e) {
                        log.info("subscription: " + e);
                    }
                    changes(ctx, root, true);
                }
            });
        }
    }

    private static void change(TweakContext ctx, RootAccess root, AppCode code, boolean on, String done) {
        try {
            String apk = ctx.installedPackagePath(Subscription.PACKAGE);
            if (apk != null && code.set(root, ctx.dataDir(), apk, on) && on) {
                ctx.log().info(done);
            }
        } catch (IOException e) {
            ctx.log().info("not done: " + done + ": " + e.getMessage());
        } catch (RuntimeException e) {
            ctx.log().info("not done: " + done + ": " + e);
        }
    }

    private static void changes(TweakContext ctx, RootAccess root, boolean on) {
        change(ctx, root, AppCode.QUEUE, on, "single songs go on with YouTube Music's queue");
        change(ctx, root, AppCode.SEEK, on, "moving in a loaded song starts at a frame");
    }

    private void routes(TweakContext ctx) {
        Handler api = new Handler() {
            public Response handle(Request request) throws Exception {
                return api(request);
            }
        };
        for (String method : new String[] {"GET", "POST", "PUT", "DELETE"}) {
            StringBuilder pattern = new StringBuilder("/sj/v1");
            for (int depth = 1; depth <= MAX_DEPTH; depth++) {
                pattern.append("/{p").append(depth).append('}');
                ctx.router().route(method, API_HOST, pattern.toString(), api);
            }
        }
        ctx.router().get(STREAM_HOST, "/music/mplay", new Handler() {
            public Response handle(Request request) throws Exception {
                return song(request);
            }
        });
        Handler art = new Handler() {
            public Response handle(Request request) throws Exception {
                String url = Art.inside(request.pathParam("id"));
                try {
                    url = url.startsWith(Art.VIDEO) ? catalog.cover(url.substring(Art.VIDEO.length())) : url;
                    url = Art.sized(url, request.pathParam("size"));
                    return url.length() == 0 ? Response.status(404)
                            : Response.bytes(200, "image/jpeg", web.get(url, "Mozilla/5.0", null))
                                    .header("Cache-Control", "public, max-age=604800");
                } catch (IOException e) {
                    return Response.status(503);
                }
            }
        };
        // The app asks for pictures with POST.
        for (String method : new String[] {"GET", "POST"}) {
            ctx.router().route(method, STREAM_HOST, Art.PATH + "{id}", art);
            ctx.router().route(method, STREAM_HOST, Art.PATH + "{size}/{id}", art);
        }
    }

    private Response api(final Request request) throws Exception {
        String path = request.path().substring(API.length());
        long start = System.currentTimeMillis();
        JSONObject answer;
        try {
            answer = skyjam.answer(path, new Skyjam.Params() {
                public String get(String name) {
                    return request.queryParam(name);
                }
            }, body(request));
        } catch (IOException e) {
            context().log().info(path + ": " + e.getMessage());
            return Response.status(503);
        }
        context().log().debug(path + " " + (System.currentTimeMillis() - start) + " ms" + (answer == null ? ", none" : ""));
        if (answer == null) {
            return Response.status(404);
        }
        if ("query".equals(path)) {
            prepare(request.queryParam("q"));
        }
        return Response.json(200, answer.toString());
    }

    /** Gets the start of the best result while the user still looks at the list. */
    private void prepare(final String query) {
        parts.execute(new Runnable() {
            public void run() {
                try {
                    String top = query == null ? "" : skyjam.top(query);
                    if (top.length() > 0) {
                        Adts.ahead(web, streams.resolve(top));
                    }
                } catch (IOException e) {
                    context().log().debug("nothing ready: " + e.getMessage());
                }
            }
        });
    }

    /** "mjck" is the id of a song of the store, "songid" that of one in the library. */
    private Response song(Request request) throws IOException {
        String id = request.queryParam("mjck") != null ? request.queryParam("mjck") : request.queryParam("songid");
        String video = id == null ? "" : Skyjam.video(id);
        long start = System.currentTimeMillis();
        if (video.length() == 0) {
            return Response.status(404);
        }
        video = catalog.playable(video);
        String from = request.queryParam("start");
        try {
            Adts song = new Adts(web, streams, video, "low".equals(request.queryParam("opt")),
                    from != null && from.matches("\\d{1,9}") ? Long.parseLong(from) : 0);
            context().log().info("song " + video + ", " + song.length() + " bytes, ready after "
                    + (System.currentTimeMillis() - start) + " ms");
            // The app takes nothing but this type; the player looks at the sound itself.
            return Response.stream(200, "audio/mpeg", song, song.length());
        } catch (IOException e) {
            context().log().info("song " + video + ": " + e.getMessage());
            return Response.status(503);
        }
    }

    /** The app sends some of its JSON compressed and does not always say so. */
    private static String body(Request request) throws IOException {
        byte[] b = all(request.body());
        boolean gzip = b.length > 1 && (b[0] & 0xff) == 0x1f && (b[1] & 0xff) == 0x8b;
        return new String(gzip ? all(new GZIPInputStream(new ByteArrayInputStream(b))) : b, "UTF-8");
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n = in.read(b); n > 0; n = in.read(b)) {
            o.write(b, 0, n);
        }
        return o.toByteArray();
    }

    @Override
    public void onDisable() throws Exception {
        if (parts != null) {
            parts.shutdownNow();
        }
        RootAccess root = context() == null ? null : context().root(FEATURE);
        if (root != null) {
            changes(context(), root, false);
        }
        super.onDisable();
    }

    private static final class PleWeb implements Web {
        private final UpstreamClient client;

        PleWeb(UpstreamClient client) {
            this.client = client;
        }

        public String postJson(String url, String json, Map<String, String> headers) throws IOException {
            UpstreamRequest r = UpstreamRequest.postJson(url, json);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                r.header(h.getKey(), h.getValue());
            }
            return Library.text(ask(r));
        }

        public byte[] get(String url, String userAgent, String range) throws IOException {
            UpstreamRequest r = UpstreamRequest.get(url).header("User-Agent", userAgent);
            if (range != null) {
                r.header("Range", range);
            }
            InputStream in = ask(r);
            try {
                return all(in);
            } finally {
                in.close();
            }
        }

        public InputStream open(String url, String userAgent, long from, long to) throws IOException {
            return ask(UpstreamRequest.get(url).header("User-Agent", userAgent)
                    .header("Range", "bytes=" + from + "-" + to));
        }

        private InputStream ask(UpstreamRequest request) throws IOException {
            final UpstreamResponse r = client.execute(request);
            int status = r.statusCode();
            if (status == 200 || status == 206) {
                return new FilterInputStream(r.body()) {
                    @Override
                    public void close() {
                        r.close();
                    }
                };
            }
            r.close();
            if (status == 403 || status == 429) {
                throw new Refused(status);
            }
            throw new IOException("HTTP " + status);
        }
    }
}
