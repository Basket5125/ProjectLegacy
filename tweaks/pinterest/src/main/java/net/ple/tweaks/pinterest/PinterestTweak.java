package net.ple.tweaks.pinterest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Pinterest 3.x (2014) revival. The app talks to {@code https://api.pinterest.com/v3/}, which still serves the same
 * API and JSON shapes (the app asks for its fields with {@code fields=}). What broke: the old phone's TLS, the
 * signature today's server wants on token-less calls, and https image links. The tweak forwards every /v3/ call to
 * api.pinterest.com (and nowhere else) with a fresh signature, rewrites image links to http, and adds guest mode
 * ({@link Guest}). Credentials pass through to Pinterest and are never logged: the log shows method and path only.
 */
public final class PinterestTweak extends AbstractTweak {
    static final String HOST = "api.pinterest.com";
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 8;

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        Handler proxy = new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return forward(ctx, request);
            }
        };
        // Catch-all for /v3/a/, /v3/a/b/, ... (with and without the trailing slash) on every method.
        String[] methods = {"GET", "POST", "PUT", "DELETE"};
        StringBuilder p = new StringBuilder("/v3");
        for (int depth = 1; depth <= MAX_DEPTH; depth++) {
            p.append("/{s").append(depth).append('}');
            for (String m : methods) {
                ctx.router().route(m, HOST, p.toString(), proxy);
                ctx.router().route(m, HOST, p + "/", proxy);
            }
        }
        ctx.router().post(HOST, "/v3/login/", new Handler() {
            @Override
            public Response handle(Request request) throws Exception {
                return login(ctx, request);
            }
        });
        ctx.log().info("pinterest routes registered");
    }

    private Response login(TweakContext ctx, Request request) throws IOException {
        byte[] body = readBody(request);
        List<String[]> form = isForm(request.header("Content-Type")) ? Signer.parseForm(new String(body, "UTF-8"))
                : new ArrayList<String[]>();
        if (Guest.isGuestLogin(Signer.param(form, "username_or_email"))) {
            ctx.log().info("login: guest mode");
            return json(200, Guest.loginResponse());
        }
        String token = ctx.settings().isSet("access_token") ? ctx.settings().getString("access_token") : null;
        if (token != null && token.trim().length() > 0) {
            ctx.log().info("login: using the access token from the tweak settings");
            return json(200, ApiJson.success(ApiJson.object("access_token", token.trim())));
        }
        ctx.log().info("login: forwarding to Pinterest");
        return send(ctx, request, "login/", body, false);
    }

    private Response forward(TweakContext ctx, Request request) throws IOException {
        String path = request.path().substring("/v3/".length());
        String method = request.method();
        boolean guest = Guest.isGuest(request.header("Authorization"));
        if (guest) {
            if (!"GET".equals(method)) {
                readBody(request);
                if (Guest.isUserAction(method, path)) {
                    ctx.log().info("guest: refused " + method + " /v3/" + path);
                    return json(400, Guest.actionRefused());
                }
                return json(200, ApiJson.success(null));
            }
            String answer = Guest.answerGet(path);
            if (answer != null) {
                return json(200, answer);
            }
            String mapped = Guest.mapGet(path, ctx.settings().getString("guest_feed"));
            if (mapped != null) {
                path = mapped;
            }
        }
        return send(ctx, request, path, "GET".equals(method) || "DELETE".equals(method) ? null : readBody(request),
                guest);
    }

    /** Forwards to https://api.pinterest.com/v3/{path} with the app's query, re-signed, and adapts the answer. */
    private Response send(TweakContext ctx, Request request, String path, byte[] body, boolean guest)
            throws IOException {
        String method = request.method();
        String contentType = request.header("Content-Type");
        List<String[]> query = new ArrayList<String[]>();
        for (String[] q : Signer.parseForm(request.rawQuery())) {
            if (!Signer.isSignatureParam(q[0])) {
                query.add(q);
            }
        }
        List<String[]> form = body != null && isForm(contentType) ? Signer.parseForm(new String(body, "UTF-8"))
                : new ArrayList<String[]>();
        for (int i = form.size() - 1; i >= 0; i--) {
            if (Signer.isSignatureParam(form.get(i)[0])) {
                form.remove(i);
            }
        }
        String url = Signer.signedUrl(method, "https://" + HOST + "/v3/" + path, query, form,
                System.currentTimeMillis() / 1000);
        UpstreamRequest up = UpstreamRequest.of(method, url);
        copy(request, up, "User-Agent");
        copy(request, up, "Accept-Language");
        copy(request, up, "X-Pinterest-InstallId");
        if (!guest) {
            copy(request, up, "Authorization");
        }
        if (body != null) {
            up.body(contentType != null ? contentType : "application/x-www-form-urlencoded", body);
        }
        UpstreamResponse res = ctx.upstream().execute(up);
        try {
            int status = res.statusCode();
            String text = res.bodyAsString();
            int code = ApiJson.code(text);
            ctx.log().info(method + " /v3/" + path + (guest ? " (guest)" : "") + " -> " + status + " code " + code);
            if (guest && Guest.isAuthFailure(code)) {
                // Never hand a guest the codes that sign the app out: an empty list reads as "nothing here".
                return json(200, ApiJson.emptyList());
            }
            if (path.equals("login/") && status >= 400) {
                text = ApiJson.withLoginHint(text);
            }
            if (ctx.settings().getBoolean("images_http")) {
                text = ApiJson.imagesToHttp(text);
            }
            String type = res.header("Content-Type");
            return Response.bytes(status, type != null ? type : "application/json; charset=utf-8",
                    text.getBytes("UTF-8"));
        } finally {
            res.close();
        }
    }

    private static void copy(Request from, UpstreamRequest to, String header) {
        String v = from.header(header);
        if (v != null && v.length() > 0) {
            to.header(header, v);
        }
    }

    private static boolean isForm(String contentType) {
        return contentType != null && contentType.toLowerCase(Locale.US).startsWith("application/x-www-form-urlencoded");
    }

    private static Response json(int status, String body) {
        return Response.json(status, body);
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
}
