package net.ple.tweaks.instagram;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.Random;
import java.util.TimeZone;
import java.util.UUID;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONObject;

/**
 * Instagram 6.11.1 (2014) revival. The app calls {@code i.instagram.com/api/v1/} (http for most calls, https for
 * sign-in). Today's server still answers most of those paths, but wants today's app headers, a password sealed
 * with its public key, a bearer token instead of cookies, and answers with media types the old app cannot parse.
 * The tweak forwards every call to i.instagram.com (and nowhere else) with today's headers, keeps the session in
 * the app's own cookies, maps the few renamed calls (timeline, explore, tag feed), and turns failures into empty
 * answers. Reading calls go through {@link Cache}, and {@link Pause} stops all calls for a while when Instagram asks
 * to slow down. Passwords, cookies and tokens are never logged: the log shows method, path and status only.
 */
public final class InstagramTweak extends AbstractTweak {
    static final String HOST = "i.instagram.com";
    static final String API = "https://" + HOST + "/api/v1/";
    static final String APP_ID = "567067343352427";
    static final String UA = "Instagram 457.0.0.55.73 Android (28/9; 320dpi; 1080x1920; samsung; GT-I9505; jflte; "
            + "qcom; en_US; 386314346)";
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 8;
    private final SecureRandom rnd = new SecureRandom();
    private final Cache cache = new Cache((int) Math.min(3 * 1024 * 1024, Runtime.getRuntime().maxMemory() / 24));
    /** One lock per group of calls, so two equal calls at once become one. */
    private final Object[] locks = new Object[16];

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }
        Handler h = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return handleSafely(ctx, request);
            }
        };
        String[] methods = {"GET", "POST"};
        StringBuilder p = new StringBuilder("/api/v1");
        for (int depth = 1; depth <= MAX_DEPTH; depth++) {
            p.append("/{s").append(depth).append('}');
            for (String m : methods) {
                ctx.router().route(m, HOST, p.toString(), h);
                ctx.router().route(m, HOST, p + "/", h);
            }
        }
        ctx.log().info("instagram routes registered");
    }

    private Response handleSafely(TweakContext ctx, Request request) {
        String path = request.path().substring("/api/v1/".length());
        try {
            return handle(ctx, request, path);
        } catch (Exception e) {
            ctx.log().warn(request.method() + " /api/v1/" + path + " failed; answering empty", e);
            return Response.json(200, path.startsWith("accounts/login")
                    ? Translate.fail("Could not reach Instagram. Check the connection and try again.")
                    : Translate.SAFE_EMPTY);
        }
    }

    private Response handle(TweakContext ctx, Request request, String path) throws Exception {
        String method = request.method();
        Form query = Form.parse(request.rawQuery());
        Form form = "POST".equals(method) ? Form.parse(new String(readBody(request), "UTF-8")) : new Form();
        Session session = session(ctx, request);
        // Local answers: start-up housekeeping and features this tweak does not carry (direct, news, uploads).
        if (path.equals("accounts/login/")) {
            return login(ctx, form);
        }
        if (path.equals("accounts/logout/")) {
            return Response.json(200, "{\"status\":\"ok\"}");
        }
        if (path.startsWith("qe/") || path.startsWith("si/") || path.startsWith("megaphone/")
                || path.startsWith("push/") || path.startsWith("filters/")) {
            return Response.json(200, "{\"status\":\"ok\",\"experiments\":[]}");
        }
        if (path.startsWith("direct_share/") || path.startsWith("news") || path.startsWith("upload/")
                || path.startsWith("media/configure") || path.startsWith("discover/ayml")
                || path.startsWith("friendships/suggested")) {
            return Response.json(200, Translate.SAFE_EMPTY);
        }
        if (session == null) {
            return Response.json(403, "{\"status\":\"fail\",\"message\":\"login_required\"}");
        }
        boolean vap = ctx.settings().getBoolean("videos_as_photos");
        String maxId = query.get("max_id") != null ? query.get("max_id") : form.get("max_id");
        if (!Cache.isRead(method, path)) {
            long left = Pause.left(ctx.storage(), System.currentTimeMillis());
            if (left > 0) {
                return Response.json(400, Pause.message(left));
            }
            Response done = remote(ctx, request, path, method, form, session, vap, maxId).response();
            if ("POST".equals(method)) {
                cache.changed(path);
            }
            return done;
        }
        String key = key(session, vap, path, query, form);
        synchronized (locks[(key.hashCode() & 0x7fffffff) % locks.length]) {
            long now = System.currentTimeMillis();
            byte[] kept = cache.get(key, now, Cache.maxAge(path, maxId != null));
            if (kept != null) {
                ctx.log().info(method + " /api/v1/" + path + " from memory");
                return json(kept);
            }
            byte[] old = cache.get(key, now, Cache.STALE);
            long left = Pause.left(ctx.storage(), now);
            if (left > 0) {
                return old != null ? json(old) : Response.json(400, Pause.message(left));
            }
            Answer a;
            try {
                a = remote(ctx, request, path, method, form, session, vap, maxId);
            } catch (IOException e) {
                if (old == null) {
                    throw e;
                }
                ctx.log().info("/api/v1/" + path + ": no connection, older answer shown");
                return json(old);
            }
            if (a.good || a.upstream == 404) {
                cache.put(key, PasswordCrypto.utf8(a.text), now);
            } else if (old != null && (a.upstream >= 500 || Pause.asked(a.upstream, a.text))) {
                return json(old);
            }
            return a.response();
        }
    }

    /** What makes two reading calls the same: user, address and the fields that change the answer. */
    static String key(Session session, boolean vap, String path, Form query, Form form) {
        JSONObject signed = form.signedJson();
        String ids = signed != null ? signed.optString("user_ids") : form.get("user_ids");
        return session.userId + " " + vap + " " + path + "?" + query.without("rank_token").without("ig_sig")
                .without("ig_sig_key_version").encode() + " " + (form.get("max_id") == null ? "" : form.get("max_id"))
                + " " + (ids == null ? "" : ids);
    }

    private static Response json(byte[] body) {
        return Response.bytes(200, "application/json; charset=utf-8", body);
    }

    /** The call itself, answered by Instagram. */
    private Answer remote(TweakContext ctx, Request request, String path, String method, Form form, Session session,
            boolean vap, String maxId) throws Exception {
        if (path.equals("feed/timeline/") || path.equals("feed/timeline")) {
            Form f = new Form().add("reason", maxId == null ? "cold_start_fetch" : "pagination")
                    .add("is_pull_to_refresh", "0").add("phone_id", id(ctx, "phone_id"))
                    .add("device_id", id(ctx, "uuid")).add("_uuid", id(ctx, "uuid"))
                    .add("timezone_offset", tz()).add("battery_level", "100").add("is_charging", "1")
                    .add("will_sound_on", "0").add("is_dark_mode", "0").add("feed_view_info", "[]")
                    .add("session_id", id(ctx, "uuid"));
            if (maxId != null) {
                f.add("max_id", maxId);
            }
            Up r = call(ctx, session, "POST", "feed/timeline/", f);
            return r.translated(ctx, path, vap, Kind.FEED, null);
        }
        if (path.equals("feed/popular/")) {
            Form q = new Form().add("is_prefetch", "false").add("omit_cover_media", "true")
                    .add("module", "explore_popular").add("use_sectional_payload", "true")
                    .add("timezone_offset", tz()).add("session_id", id(ctx, "uuid"))
                    .add("include_fixed_destinations", "true");
            if (maxId != null) {
                q.add("max_id", maxId);
            }
            Up r = call(ctx, session, "GET", "discover/topical_explore/?" + q.encode(), null);
            return r.translated(ctx, path, vap, Kind.SECTIONS, null);
        }
        if (path.startsWith("feed/tag/")) {
            String tag = path.substring("feed/tag/".length()).replace("/", "");
            String[] mp = Translate.splitMaxId(maxId);
            Form f = new Form().add("supported_tabs", "[\"top\",\"recent\"]").add("tab", "recent")
                    .add("include_persistent", "false").add("_uuid", id(ctx, "uuid"))
                    .add("session_id", id(ctx, "uuid"));
            if (mp[0] != null) {
                f.add("max_id", mp[0]);
            }
            if (mp[1] != null) {
                f.add("page", mp[1]);
            }
            Up r = call(ctx, session, "POST", "tags/" + Form.enc(tag) + "/sections/", f);
            return r.translated(ctx, path, vap, Kind.SECTIONS, "next_page");
        }
        // Everything else goes to the same path today.
        Form body = null;
        if ("POST".equals(method)) {
            JSONObject json = form.signedJson();
            if (json != null) {
                json.remove("_csrftoken");
                json.put("_uuid", id(ctx, "uuid"));
                json.put("device_id", id(ctx, "android_id"));
                json.put("_uid", session.userId);
                json.put("radio_type", "wifi-none");
                body = Form.signed(json);
            } else {
                body = form.without("ig_sig").without("ig_sig_key_version").without("_csrftoken");
            }
        }
        String q = request.rawQuery();
        Up r = call(ctx, session, method, path + (q != null && q.length() > 0 ? "?" + q : ""), body);
        boolean feedLike = path.startsWith("feed/") || path.startsWith("usertags/")
                || (path.startsWith("media/") && path.endsWith("/info/"));
        return r.translated(ctx, path, vap, feedLike ? Kind.FEED : Kind.PASS, null);
    }

    private Response login(TweakContext ctx, Form form) throws Exception {
        String pasted = ctx.settings().isSet("session_cookie") ? ctx.settings().getString("session_cookie") : null;
        if (pasted != null && pasted.trim().length() > 0) {
            Session s = Session.fromPasted(pasted);
            if (s == null) {
                return Response.json(400, Translate.fail("The session cookie in the PLE tweak settings is not a "
                        + "valid Instagram sessionid. Copy the 'sessionid' cookie of instagram.com again."));
            }
            Up r = call(ctx, s, "GET", "accounts/current_user/?edit=true", null);
            JSONObject u = r.json() != null ? r.json().optJSONObject("user") : null;
            ctx.log().info("login: session cookie from settings -> " + r.status);
            if (u == null) {
                return Response.json(400, Translate.fail("Instagram refused the session cookie from the PLE tweak "
                        + "settings (signed out or expired). Sign in on instagram.com again and copy a fresh one."));
            }
            JSONObject out = new JSONObject().put("status", "ok").put("logged_in_user", Translate.user(u));
            return withCookies(Response.json(200, out.toString()), r.session != null ? r.session : s);
        }
        JSONObject in = form.signedJson();
        String username = in != null ? in.optString("username", "") : form.get("username");
        String password = in != null ? in.optString("password", "") : form.get("password");
        if (username == null || password == null || username.length() == 0) {
            return Response.json(400, Translate.fail("Enter your user name and password."));
        }
        // Fetch the current password key (any answer carries it in its headers).
        Up keyCall = call(ctx, null, "POST", "launcher/mobileconfig/", Form.signed(new JSONObject()
                .put("id", id(ctx, "uuid")).put("server_config_retrieval", "1")));
        String keyId = ctx.storage().get("pw_key_id");
        String pub = ctx.storage().get("pw_key");
        if (keyId == null || pub == null) {
            ctx.log().warn("login: no password key (" + keyCall.status + ")", null);
            return Response.json(400, Translate.fail("Instagram did not send its sign-in key. Try again later."));
        }
        long now = System.currentTimeMillis() / 1000;
        String enc = PasswordCrypto.encrypt(password, Integer.parseInt(keyId.trim()), pub, now, rnd);
        String phone = id(ctx, "phone_id");
        int sum = 0;
        for (int i = 0; i < phone.length(); i++) {
            sum += phone.charAt(i);
        }
        JSONObject j = new JSONObject().put("jazoest", "2" + sum)
                .put("country_codes", "[{\"country_code\":\"1\",\"source\":[\"default\"]}]")
                .put("phone_id", phone).put("enc_password", enc).put("username", username)
                .put("adid", id(ctx, "adid")).put("guid", id(ctx, "uuid")).put("device_id", id(ctx, "android_id"))
                .put("google_tokens", "[]").put("login_attempt_count", "0");
        Up r = call(ctx, null, "POST", "accounts/login/", Form.signed(j));
        String answer = Translate.login(r.text, r.status);
        boolean ok = answer.startsWith("{\"status\":\"ok\"") || answer.contains("\"status\":\"ok\"");
        JSONObject err = ok ? null : r.json();
        ctx.log().info("login: forwarded -> " + r.status + (ok ? " ok" : " refused, error_type "
                + (err != null ? err.optString("error_type", "-") : "-")));
        Response res = Response.json(ok ? 200 : 400, answer);
        return ok && r.session != null ? withCookies(res, r.session) : res;
    }

    private Session session(TweakContext ctx, Request request) {
        if (ctx.settings().isSet("session_cookie")) {
            Session s = Session.fromPasted(ctx.settings().getString("session_cookie"));
            if (s != null) {
                return s;
            }
        }
        return Session.fromCookies(request.header("Cookie"));
    }

    /** Sends {@code pathAndQuery} to i.instagram.com with today's app headers and the session as a bearer. */
    private Up call(TweakContext ctx, Session s, String method, String pathAndQuery, Form body) throws IOException {
        UpstreamRequest up = UpstreamRequest.of(method, API + pathAndQuery);
        up.header("User-Agent", UA);
        up.header("X-IG-App-ID", APP_ID);
        up.header("X-IG-Capabilities", "3brTv10=");
        up.header("X-IG-Connection-Type", "WIFI");
        up.header("X-IG-Device-ID", id(ctx, "uuid"));
        up.header("X-IG-Android-ID", id(ctx, "android_id"));
        up.header("X-IG-App-Locale", "en_US");
        up.header("X-IG-Device-Locale", "en_US");
        up.header("X-IG-Mapped-Locale", "en_US");
        up.header("X-IG-Timezone-Offset", tz());
        up.header("X-Bloks-Is-Layout-RTL", "false");
        up.header("X-FB-HTTP-Engine", "Liger");
        up.header("Accept-Language", "en-US");
        String mid = ctx.storage().get("mid");
        if (mid != null) {
            up.header("X-MID", mid);
        }
        if (s != null) {
            up.header("Authorization", s.bearer());
            up.header("IG-U-DS-USER-ID", s.userId);
            up.header("IG-INTENDED-USER-ID", s.userId);
        }
        if (body != null) {
            up.body("application/x-www-form-urlencoded; charset=UTF-8", PasswordCrypto.utf8(body.encode()));
        }
        UpstreamResponse res = ctx.upstream().execute(up);
        try {
            Up r = new Up(res.statusCode(), res.bodyAsString());
            String v = res.header("ig-set-x-mid");
            if (v != null && v.length() > 0) {
                ctx.storage().put("mid", v);
            }
            String kid = res.header("ig-set-password-encryption-key-id");
            String key = res.header("ig-set-password-encryption-pub-key");
            if (kid != null && key != null && kid.length() > 0 && key.length() > 0) {
                ctx.storage().put("pw_key_id", kid);
                ctx.storage().put("pw_key", key);
            }
            r.session = Session.fromBearer(res.header("ig-set-authorization"));
            String shown = pathAndQuery.indexOf('?') >= 0 ? pathAndQuery.substring(0, pathAndQuery.indexOf('?'))
                    : pathAndQuery;
            ctx.log().info(method + " /api/v1/" + shown + " -> " + r.status);
            if (Pause.asked(r.status, r.text)) {
                long pause = Pause.start(ctx.storage(), System.currentTimeMillis());
                ctx.log().warn("Instagram asks to slow down; nothing is sent for " + pause / Cache.MINUTE + " min", null);
            }
            return r;
        } finally {
            res.close();
        }
    }

    private static Response withCookies(Response r, Session s) {
        for (String c : s.cookies()) {
            r.header("Set-Cookie", c);
        }
        return r;
    }

    /** Device ids, made once and kept in the tweak's storage. */
    private String id(TweakContext ctx, String key) {
        String v = ctx.storage().get(key);
        if (v == null) {
            if (key.equals("android_id")) {
                v = "android-" + Long.toHexString(new Random(rnd.nextLong()).nextLong() | 0x1000000000000000L);
            } else {
                v = UUID.randomUUID().toString();
            }
            ctx.storage().put(key, v);
        }
        return v;
    }

    private static String tz() {
        return String.valueOf(TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000);
    }

    private static byte[] readBody(Request request) throws IOException {
        InputStream in = request.body();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BODY) {
                throw new IOException("request body too large");
            }
        }
        return out.toByteArray();
    }

    enum Kind { PASS, FEED, SECTIONS }

    /** An upstream answer. */
    static final class Up {
        final int status;
        final String text;
        Session session;

        Up(int status, String text) {
            this.status = status;
            this.text = text;
        }

        JSONObject json() {
            try {
                return Translate.isJsonObject(text) ? new JSONObject(text) : null;
            } catch (Exception e) {
                return null;
            }
        }

        /**
         * The answer for the old app: translated on success; {@code login_required} and other JSON refusals pass
         * (the app has screens for them); HTML, 404 and 5xx become an empty answer. A refreshed session from
         * {@code ig-set-authorization} goes back into the app's cookies.
         */
        Answer translated(TweakContext ctx, String path, boolean vap, Kind kind, String pageKey) {
            if (!Translate.isJsonObject(text) || status == 404 || status >= 500) {
                return Pause.asked(status, text)
                        ? new Answer(400, Pause.message(Pause.left(ctx.storage(), System.currentTimeMillis())), this, false)
                        : new Answer(200, Translate.SAFE_EMPTY, this, false);
            }
            if (status >= 400) {
                return new Answer(status, text, this, false);
            }
            try {
                return new Answer(200, kind == Kind.FEED ? Translate.feed(text, vap)
                        : kind == Kind.SECTIONS ? Translate.collect(text, vap, pageKey) : text, this, true);
            } catch (Exception e) {
                ctx.log().warn("translating /api/v1/" + path + " failed", e);
                return new Answer(200, Translate.SAFE_EMPTY, this, false);
            }
        }
    }

    /** What the app gets for one upstream answer. {@code good} answers may be shown again. */
    static final class Answer {
        final int status;
        final String text;
        final int upstream;
        final Session session;
        final boolean good;

        Answer(int status, String text, Up from, boolean good) {
            this.status = status;
            this.text = text;
            this.upstream = from.status;
            this.session = from.session;
            this.good = good;
        }

        Response response() {
            Response res = Response.json(status, text);
            return session != null ? withCookies(res, session) : res;
        }
    }
}
