package net.ple.tweaks.allegro;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Allegro 4.0.1 (2015) revival. The app talks to {@code https://api.natelefon.pl/} (Allegro's old mobile API, gone:
 * the name no longer resolves). The tweak answers that host itself: start-up calls (token, update check) locally,
 * categories, search and offers from today's public REST API on api.allegro.pl, with the app token of the user's
 * own Allegro developer application (client id and secret from the tweak settings). Pictures come through
 * {@code http://api.natelefon.pl/ple-img/...} because a.allegroimg.com speaks TLS 1.2 only. Features the public
 * API does not offer to an app token (sign-in, buying, watching, deals) get empty answers or a clear message.
 * Client secrets and tokens are never logged.
 */
public final class AllegroTweak extends AbstractTweak {
    static final String API = "https://api.allegro.pl";
    static final String OAUTH = "https://allegro.pl/auth/oauth/token?grant_type=client_credentials";
    static final String ACCEPT = "application/vnd.allegro.public.v1+json";
    static final String IMG_BASE = "http://" + Translate.OLD_HOST + Translate.IMG_PREFIX;
    private static final int MAX_DEPTH = 10;
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final String NO_KEYS = "Wpisz Client ID i Client Secret swojej aplikacji z "
            + "apps.developer.allegro.pl w ustawieniach dodatku PLE.";
    private static final String NOT_SUPPORTED = "Ta funkcja nie działa w starej aplikacji (PLE). "
            + "Skorzystaj z allegro.pl.";

    private final Map<String, JSONObject> offers = lru(400);
    private final Map<String, JSONObject> categories = lru(300);
    private String token;
    private long tokenUntil;
    private String tokenFor;

    private static <V> Map<String, V> lru(final int max) {
        return new LinkedHashMap<String, V>(64, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> e) {
                return size() > max;
            }
        };
    }

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        Handler h = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return handleSafely(ctx, request);
            }
        };
        String[] methods = {"GET", "POST", "PUT", "DELETE"};
        StringBuilder p = new StringBuilder();
        for (int depth = 1; depth <= MAX_DEPTH; depth++) {
            p.append("/{s").append(depth).append('}');
            for (String m : methods) {
                ctx.router().route(m, Translate.OLD_HOST, p.toString(), h);
            }
        }
        ctx.log().info("allegro routes registered");
    }

    private Response handleSafely(TweakContext ctx, Request request) {
        String path = request.path();
        try {
            return handle(ctx, request, path);
        } catch (Exception e) {
            ctx.log().warn(request.method() + " " + path + " failed; answering empty", e);
            return Response.json(200, Translate.empty(strip(path)));
        }
    }

    private static String strip(String path) {
        if (path.startsWith("/v1/") || path.startsWith("/v2/")) {
            return path.substring(4);
        }
        return path.startsWith("/") ? path.substring(1) : path;
    }

    private Response handle(TweakContext ctx, Request request, String path) throws Exception {
        String method = request.method();
        if (path.startsWith(Translate.IMG_PREFIX)) {
            return image(ctx, path.substring(Translate.IMG_PREFIX.length()));
        }
        String p = strip(path);
        ctx.log().info("app: " + method + " " + path);
        if (p.startsWith("oauth/token")) {
            return Response.json(200, Translate.token());
        }
        if (p.startsWith("updates/status")) {
            return Response.json(200, Translate.updatesLatest());
        }
        if (p.equals("allegro/login")) {
            return Response.json(400, Translate.error("not_supported", 9000, "Logowanie nie działa w starej "
                    + "aplikacji: dzisiejsze Allegro nie przyjmuje haseł ze starych aplikacji. Przeglądanie i "
                    + "wyszukiwanie działa bez logowania."));
        }
        if (p.equals("allegro/logout")) {
            return Response.json(200, "{\"userId\":\"\"}");
        }
        boolean write = !"GET".equals(method) && !p.equals("allegro/offers");
        if (write && !p.startsWith("push/")) {
            return Response.json(400, Translate.error("not_supported", 9000, NOT_SUPPORTED));
        }
        if (p.equals("allegro/categories")) {
            String parent = request.queryParam("parentCategory");
            String q = parent != null && parent.length() > 0 && !"0".equals(parent)
                    ? "?parent.id=" + Translate.enc(parent) : "";
            Up r = api(ctx, "/sale/categories" + q);
            return r.ok() ? Response.json(200, Translate.categories(r.text)) : refusal(r, p);
        }
        if (p.equals("allegro/offers")) {
            JSONObject in = new JSONObject(new String(readBody(request), "UTF-8"));
            String phrase = in.has("searchString") ? in.optString("searchString") : null;
            Up r = api(ctx, "/offers/listing?" + Translate.listingQuery(in));
            if (!r.ok()) {
                return refusal(r, p);
            }
            return Response.json(200, Translate.listing(r.text, phrase, now(), IMG_BASE, new Translate.Seen() {
                @Override
                public void offer(JSONObject item) {
                    remember(item);
                }
            }));
        }
        if (p.startsWith("allegro/offers/")) {
            String[] seg = p.split("/");
            if (seg.length == 3 && Translate.isOfferId(seg[2])) {
                return details(ctx, seg[2]);
            }
            return Response.json(200, Translate.empty(p));
        }
        if (p.startsWith("allegro/users/") && p.split("/").length == 3) {
            return user(ctx, p.split("/")[2]);
        }
        return Response.json(200, Translate.empty(p));
    }

    private Response details(TweakContext ctx, String id) throws Exception {
        JSONObject item;
        synchronized (offers) {
            item = offers.get(id);
        }
        if (item == null) {
            // Not seen in a listing (link, history): today's search finds an offer by its number.
            Up r = api(ctx, "/offers/listing?phrase=" + id + "&limit=10");
            if (!r.ok()) {
                return refusal(r, "allegro/offers/" + id);
            }
            Translate.listing(r.text, null, now(), IMG_BASE, new Translate.Seen() {
                @Override
                public void offer(JSONObject it) {
                    remember(it);
                }
            });
            synchronized (offers) {
                item = offers.get(id);
            }
        }
        if (item == null) {
            return Response.json(404, Translate.error("offer_not_found", 404,
                    "Tej oferty nie ma już na Allegro."));
        }
        JSONObject cat = item.optJSONObject("category");
        JSONArray crumbs = breadcrumbs(ctx, cat != null ? cat.optString("id", null) : null);
        return Response.json(200, Translate.details(item, now(), IMG_BASE, crumbs));
    }

    private JSONArray breadcrumbs(TweakContext ctx, String id) {
        List<JSONObject> chain = new ArrayList<JSONObject>();
        try {
            for (int i = 0; id != null && id.length() > 0 && i < 8; i++) {
                JSONObject c;
                synchronized (categories) {
                    c = categories.get(id);
                }
                if (c == null) {
                    Up r = api(ctx, "/sale/categories/" + Translate.enc(id));
                    if (!r.ok()) {
                        break;
                    }
                    c = new JSONObject(r.text);
                    synchronized (categories) {
                        categories.put(id, c);
                    }
                }
                chain.add(c);
                JSONObject parent = c.optJSONObject("parent");
                id = parent != null ? parent.optString("id", null) : null;
            }
            return Translate.breadcrumbs(chain);
        } catch (Exception e) {
            ctx.log().warn("category path failed", e);
            return new JSONArray();
        }
    }

    private Response user(TweakContext ctx, String id) throws Exception {
        String login = null;
        boolean superSeller = false;
        synchronized (offers) {
            for (JSONObject it : offers.values()) {
                JSONObject s = it.optJSONObject("seller");
                if (s != null && id.equals(s.optString("id"))) {
                    login = s.optString("login", null);
                    superSeller = s.optBoolean("superSeller");
                    break;
                }
            }
        }
        Up r = api(ctx, "/users/" + Translate.enc(id) + "/ratings-summary");
        return Response.json(200, Translate.user(id, login, superSeller, r.ok() ? r.text : null));
    }

    private void remember(JSONObject item) {
        String id = item.optString("id", "");
        if (id.length() > 0) {
            synchronized (offers) {
                offers.put(id, item);
            }
        }
    }

    /** Refusals from today's API as an old-style error with a readable message; other failures answer empty. */
    private static Response refusal(Up r, String p) {
        if (r.status == -1) {
            return Response.json(400, Translate.error("not_configured", 9000, NO_KEYS));
        }
        if (r.status == 401 || r.status == 403) {
            return Response.json(400, Translate.error("access_denied", 9001, "Allegro odmówiło dostępu ("
                    + r.status + "). Sprawdź Client ID i Client Secret w ustawieniach dodatku PLE."));
        }
        return Response.json(200, Translate.empty(p));
    }

    // ---------------------------------------------------------------- upstream

    private Response image(TweakContext ctx, String rest) throws IOException {
        String url = Translate.imageSource(rest);
        if (url == null) {
            return Response.status(404);
        }
        UpstreamResponse res = ctx.upstream().execute(UpstreamRequest.get(url));
        try {
            if (res.statusCode() != 200) {
                return Response.status(res.statusCode() == 404 ? 404 : 502);
            }
            String type = res.header("Content-Type");
            return Response.bytes(200, type != null ? type : "image/jpeg", read(res.body()))
                    .header("Cache-Control", "max-age=86400");
        } finally {
            res.close();
        }
    }

    /** GET on api.allegro.pl with the app token; status -1 when no client id/secret is set. */
    private Up api(TweakContext ctx, String pathAndQuery) throws IOException {
        String t = token(ctx, false);
        if (t == null) {
            return new Up(-1, null);
        }
        Up r = get(ctx, pathAndQuery, t);
        if (r.status == 401) {
            t = token(ctx, true);
            if (t != null) {
                r = get(ctx, pathAndQuery, t);
            }
        }
        return r;
    }

    private Up get(TweakContext ctx, String pathAndQuery, String t) throws IOException {
        UpstreamRequest up = UpstreamRequest.get(API + pathAndQuery);
        up.header("Accept", ACCEPT);
        up.header("Accept-Language", "pl-PL");
        up.header("Authorization", "Bearer " + t);
        UpstreamResponse res = ctx.upstream().execute(up);
        try {
            Up r = new Up(res.statusCode(), res.bodyAsString());
            int q = pathAndQuery.indexOf('?');
            ctx.log().info("GET " + (q >= 0 ? pathAndQuery.substring(0, q) : pathAndQuery) + " -> " + r.status);
            return r;
        } finally {
            res.close();
        }
    }

    /** Client-credentials token of the user's own Allegro application, kept in memory until it expires. */
    private synchronized String token(TweakContext ctx, boolean fresh) throws IOException {
        String id = setting(ctx, "client_id");
        String secret = setting(ctx, "client_secret");
        if (id == null || secret == null) {
            return null;
        }
        String key = id + ":" + secret;
        if (!fresh && token != null && key.equals(tokenFor) && System.currentTimeMillis() < tokenUntil) {
            return token;
        }
        UpstreamRequest up = UpstreamRequest.post(OAUTH, "application/x-www-form-urlencoded",
                "grant_type=client_credentials".getBytes("UTF-8"));
        up.header("Accept", "application/json");
        up.header("Authorization", "Basic " + B64.encode(key.getBytes("UTF-8")));
        UpstreamResponse res = ctx.upstream().execute(up);
        try {
            int status = res.statusCode();
            String text = res.bodyAsString();
            ctx.log().info("POST /auth/oauth/token -> " + status);
            if (status != 200) {
                return null;
            }
            JSONObject j = new JSONObject(text);
            token = j.getString("access_token");
            tokenFor = key;
            tokenUntil = System.currentTimeMillis() + Math.max(60, j.optLong("expires_in", 3600) - 60) * 1000L;
            return token;
        } catch (org.json.JSONException e) {
            return null;
        } finally {
            res.close();
        }
    }

    private static String setting(TweakContext ctx, String key) {
        if (!ctx.settings().isSet(key)) {
            return null;
        }
        String v = ctx.settings().getString(key);
        return v == null || v.trim().length() == 0 ? null : v.trim();
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private static byte[] readBody(Request request) throws IOException {
        return read(request.body());
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) {
                throw new IOException("body too large");
            }
        }
        return out.toByteArray();
    }

    /** An answer of api.allegro.pl. */
    static final class Up {
        final int status;
        final String text;

        Up(int status, String text) {
            this.status = status;
            this.text = text;
        }

        boolean ok() {
            return status == 200 && text != null && text.trim().startsWith("{");
        }
    }
}
