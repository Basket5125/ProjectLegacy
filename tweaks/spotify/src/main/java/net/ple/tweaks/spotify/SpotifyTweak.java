package net.ple.tweaks.spotify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.RawStreamHandler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/** Spotify of 2014 with the music of YouTube Music: PLE plays Spotify's access point on the phone itself. */
public final class SpotifyTweak extends AbstractTweak {
    private static final String AP_HOST = "mobile-ap.spotify.com";
    private static final String RESOLVE_HOST = "apresolve.spotify.com";
    private static final String IMAGE_HOST = "o.scdn.co";
    private static final String BROWSE_HOST = "api.tunigo.com";
    private static final String BROWSE_IMAGE_HOST = "d3rt1990lpmkn.cloudfront.net";
    private static final String FEATURE = "server-key";
    private static final String HELP = "https://github.com/Basket5125/ple-official/blob/main/docs/spotify.md";
    private static final String KEY = "server_key";
    /** The setting "source" that uses the user's own account. */
    private static final String ACCOUNT = "Spotify account";

    private Backend running;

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
        final PrivateKey key = key(ctx);
        File dir = ctx.dataDir();
        Web web = new PleWeb(ctx.upstream());
        java.util.Locale here = java.util.Locale.getDefault();
        String region = here.getCountry().length() == 2 ? here.getCountry() : "US";
        // English answers: the section titles of artist pages are looked at, and names stay as they are anyway.
        Catalog catalog = new Catalog(new YouTube(web, "en", region), new Store(new File(dir, "ids.txt")));
        final Account account = new Account(web, new File(dir, "account.txt"));
        if (ACCOUNT.equals(ctx.settings().getString("source"))) {
            catalog.spotify = new Spotify(account, catalog.store, region, new File(dir, "home.txt"),
                    new Spotify.Notice() {
                public void show(String title, String text, String url) {
                    ctx.notifyUser(title, text, url);
                }
            }, log);
            catalog.spotify.signIn();
        } else if (account.signedIn()) {
            account.signOut();
            new File(dir, "home.txt").delete();
        }
        long cache = Math.max(100, Math.min(2000, ctx.settings().getLong("cacheMb"))) * 1024L * 1024L;
        final Covers covers = new Covers(catalog, web);
        final Backend backend = new Backend(catalog, new Audio(catalog, web, new Converter(dir),
                new File(dir, "audio"), cache, log), covers, dir, log);
        running = backend;
        final RootAccess root = ctx.root(FEATURE);
        final Setup setup = root == null ? null : new Setup(ctx, root, backend, log,
                AppLibrary.modulus(((RSAPrivateKey) key).getModulus()));
        ctx.handleRawStream(AP_HOST, new RawStreamHandler() {
            public void serve(String host, InputStream in, OutputStream out) throws IOException {
                ApConnection conn;
                try {
                    conn = ApConnection.accept(in, out, key);
                } catch (java.security.GeneralSecurityException e) {
                    throw new IOException("handshake: " + e);
                } catch (java.io.EOFException e) {
                    // The app hangs up on a server it does not trust: an update put Spotify's own key back.
                    if (setup != null) {
                        setup.again();
                    }
                    throw e;
                }
                new ApSession(conn, backend, log).run();
            }
        });
        ctx.router().get(RESOLVE_HOST, "/", new Handler() {
            public Response handle(Request request) {
                return Response.json(200, "{\"ap_list\":[\"" + AP_HOST + ":443\"]}");
            }
        });
        Handler pictures = new Handler() {
            public Response handle(Request request) throws Exception {
                String id = request.pathParam("id");
                if ("genre".equals(request.pathParam("size"))) {
                    return Response.bytes(200, "image/jpeg", covers.get(backend.browse.genrePicture(id)));
                }
                if ("run".equals(request.pathParam("size"))) {
                    return Response.bytes(200, "image/jpeg", covers.get(backend.screens.runPicture(id)));
                }
                return id.matches("([0-9a-f]{40}){1,4}") ? Response.bytes(200, "image/jpeg", Mosaic.get(covers, id))
                        : Response.status(404);
            }
        };
        ctx.router().get(IMAGE_HOST, "/{size}/{id}", pictures);
        ctx.router().get(BROWSE_IMAGE_HOST, "/{size}/{id}", pictures);
        ctx.router().get(BROWSE_HOST, "/v3/space/{name}", new Handler() {
            public Response handle(Request request) throws Exception {
                return Response.json(200, backend.browse.space(request.pathParam("name"), number(request, "page", 0),
                        number(request, "per_page", 50)).toString());
            }
        });
        if (setup == null) {
            log.info("without root Spotify does not accept this phone as its server");
            return;
        }
        setup.start();
    }

    /** The changes in the installed app. An update of the app undoes them, so they are made again when it hangs up. */
    private static final class Setup implements Runnable {
        private static final long PAUSE = 60000L;
        private final TweakContext ctx;
        private final RootAccess root;
        private final Backend backend;
        private final Log log;
        private final byte[] own;
        private boolean running;
        private boolean repeated;
        private long last;

        Setup(TweakContext ctx, RootAccess root, Backend backend, Log log, byte[] own) {
            this.ctx = ctx;
            this.root = root;
            this.backend = backend;
            this.log = log;
            this.own = own;
        }

        synchronized void start() {
            running = true;
            Thread t = new Thread(this, "spotify-setup");
            t.setDaemon(true);
            t.start();
        }

        synchronized void again() {
            if (!running && System.currentTimeMillis() - last > PAUSE) {
                repeated = true;
                start();
            }
        }

        public void run() {
            try {
                change();
            } finally {
                synchronized (this) {
                    running = false;
                    last = System.currentTimeMillis();
                }
            }
        }

        private void change() {
            try {
                boolean changed = AppLibrary.replace(root, ctx.dataDir(), own, AppLibrary.SPOTIFY_KEY);
                log.info(changed ? "the app now trusts this phone's server" : "the app already trusts this phone's server");
                if (changed && repeated) {
                    log.tell("Spotify was updated", "PLE connected it again. Open Spotify once more.");
                }
            } catch (IOException e) {
                log.info("setup: " + e.getMessage());
            }
            boolean queue = false;
            try {
                queue = AppQueue.set(root, ctx.dataDir(), ctx.installedPackagePath(AppLibrary.PACKAGE), true);
            } catch (IOException e) {
                log.info("queue: " + e.getMessage());
            } catch (RuntimeException e) {
                log.info("queue: " + e);
            }
            backend.ownQueue = queue;
            log.info(queue ? "songs from the search go on with YouTube Music's queue"
                    : "songs from the search go on with the other results");
        }
    }

    private static int number(Request r, String name, int def) {
        String v = r.queryParam(name);
        return v != null && v.matches("[0-9]{1,4}") ? Integer.parseInt(v) : def;
    }

    @Override
    public void onDisable() throws Exception {
        if (running != null) {
            running.close();
            running = null;
        }
        TweakContext ctx = context();
        RootAccess root = ctx == null ? null : ctx.root(FEATURE);
        if (root != null) {
            try {
                AppQueue.set(root, ctx.dataDir(), ctx.installedPackagePath(AppLibrary.PACKAGE), false);
            } catch (IOException e) {
                ctx.log().info("putting the search queue back: " + e.getMessage());
            } catch (RuntimeException e) {
                ctx.log().info("putting the search queue back: " + e);
            }
            try {
                AppLibrary.replace(root, ctx.dataDir(), AppLibrary.SPOTIFY_KEY,
                        AppLibrary.modulus(((RSAPrivateKey) key(ctx)).getModulus()));
            } catch (IOException e) {
                ctx.log().info("putting Spotify's key back: " + e.getMessage());
            }
        }
        super.onDisable();
    }

    /** This phone's own key, made once. */
    private static PrivateKey key(TweakContext ctx) throws Exception {
        String saved = ctx.storage().get(KEY);
        if (saved == null || saved.length() == 0) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair p = g.generateKeyPair();
            saved = Bytes.hex(p.getPrivate().getEncoded());
            ctx.storage().put(KEY, saved);
        }
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Bytes.unhex(saved)));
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
            return Bytes.utf8(body(r));
        }

        public byte[] get(String url, String userAgent, String range) throws IOException {
            UpstreamRequest r = UpstreamRequest.get(url).header("User-Agent", userAgent);
            if (range != null) {
                r.header("Range", range);
            }
            return body(r);
        }

        public Answer send(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            UpstreamRequest q = UpstreamRequest.of(method, url);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                if (!"Content-Type".equals(h.getKey())) {
                    q.header(h.getKey(), h.getValue());
                }
            }
            if (body != null) {
                q.body(headers.get("Content-Type"), body);
            }
            UpstreamResponse r = client.execute(q);
            try {
                return new Answer(r.statusCode(), all(r.body()));
            } finally {
                r.close();
            }
        }

        private byte[] body(UpstreamRequest request) throws IOException {
            UpstreamResponse r = client.execute(request);
            try {
                if (r.statusCode() == 403 || r.statusCode() == 429) {
                    throw new Refused(r.statusCode());
                }
                if (r.statusCode() != 200 && r.statusCode() != 206) {
                    throw new IOException("HTTP " + r.statusCode());
                }
                return all(r.body());
            } finally {
                r.close();
            }
        }

        private static byte[] all(InputStream in) throws IOException {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                o.write(b, 0, n);
            }
            return o.toByteArray();
        }
    }
}
