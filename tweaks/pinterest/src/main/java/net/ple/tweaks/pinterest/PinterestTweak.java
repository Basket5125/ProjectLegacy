package net.ple.tweaks.pinterest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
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
 * signature today's server wants on token-less calls, the {@code batch/} answer keys, and https image links. The
 * tweak forwards every /v3/ call to api.pinterest.com (and nowhere else) with a fresh signature, runs batches
 * itself, rewrites image links to http, and adds guest mode ({@link Guest}). Credentials pass through to Pinterest
 * and are never logged: the log shows method and path only.
 */
public final class PinterestTweak extends AbstractTweak {
    static final String HOST = "api.pinterest.com";
    static final String STATUS_HOST = "passets-cdn.pinterest.com";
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
        // The app's update check: today's file sets min_version far above 3.x, which shows an "update now" banner
        // leading to a Play Store build that no longer runs on these phones. Answer "no update".
        ctx.router().get(STATUS_HOST, "/status/android_status.json", new Handler() {
            @Override
            public Response handle(Request request) {
                return Response.json(200, "{\"latest_version\":{},\"min_version\":{},\"bad_version\":[]}");
            }
        });
        ctx.log().info("pinterest routes registered");
    }

    private Response login(TweakContext ctx, Request request) throws IOException {
        byte[] body = readBody(request);
        List<String[]> form = Call.isForm(request.header("Content-Type"))
                ? Signer.parseForm(new String(body, "UTF-8")) : new ArrayList<String[]>();
        if (Guest.isGuestLogin(Signer.param(form, "username_or_email"))) {
            ctx.log().info("login: guest mode");
            return Response.json(200, Guest.loginResponse());
        }
        String token = ctx.settings().isSet("access_token") ? ctx.settings().getString("access_token") : null;
        if (token != null && token.trim().length() > 0) {
            ctx.log().info("login: using the access token from the tweak settings");
            return Response.json(200, ApiJson.success(ApiJson.object("access_token", token.trim())));
        }
        ctx.log().info("login: forwarding to Pinterest");
        return toResponse(send(ctx, Call.from(request, "login/", body)));
    }

    private Response forward(TweakContext ctx, Request request) throws IOException {
        String method = request.method();
        Call call = Call.from(request, request.path().substring("/v3/".length()),
                "GET".equals(method) || "DELETE".equals(method) ? null : readBody(request));
        if (call.path.equals("batch/") && "POST".equals(method)) {
            return batch(ctx, call);
        }
        return toResponse(dispatch(ctx, call));
    }

    /**
     * {@code batch/}: today's server keys the answers {@code GET:/v3/x/} where the 2014 app reads {@code GET:v3/x/},
     * and a batch would bypass guest handling, so the tweak runs the sub-requests itself (in parallel) and answers
     * under both keys.
     */
    private Response batch(final TweakContext ctx, Call call) {
        final List<Batch.Item> items = Batch.parse(Signer.param(call.form, "requests"));
        final String[] answers = new String[items.size()];
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < items.size(); i++) {
            final int n = i;
            final Call sub = call.sub(items.get(i));
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        answers[n] = dispatch(ctx, sub).text;
                    } catch (Exception e) {
                        ctx.log().warn("batch item " + sub.method + " /v3/" + sub.path + " failed", e);
                    }
                }
            }, "ple-pinterest-batch");
            threads.add(t);
            t.start();
        }
        long deadline = System.currentTimeMillis() + 60000;
        for (Thread t : threads) {
            try {
                t.join(Math.max(1, deadline - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (items.isEmpty()) {
            ctx.log().debug("batch without readable requests (" + call.contentType + ", "
                    + (call.body == null ? 0 : call.body.length) + " bytes)");
        }
        return Response.json(200, Batch.answer(items, answers));
    }

    /** Guest handling, then forwarding. */
    Call.Result dispatch(TweakContext ctx, Call call) throws IOException {
        if (call.guest) {
            if (!"GET".equals(call.method)) {
                if (Guest.isUserAction(call.method, call.path)) {
                    ctx.log().info("guest: refused " + call.method + " /v3/" + call.path);
                    return Call.Result.json(400, Guest.actionRefused());
                }
                return Call.Result.json(200, ApiJson.success(null));
            }
            String answer = Guest.answerGet(call.path);
            if (answer != null) {
                return Call.Result.json(200, answer);
            }
            String mapped = Guest.mapGet(call.path, ctx.settings().getString("guest_feed"));
            if (mapped != null) {
                call = call.withPath(mapped);
            }
            call = call.withQuery(Guest.filterQuery(call.query));
        }
        return send(ctx, call);
    }

    /** Forwards to https://api.pinterest.com/v3/{path} with the app's query, re-signed, and adapts the answer. */
    private Call.Result send(TweakContext ctx, Call call) throws IOException {
        String url = Signer.signedUrl(call.method, "https://" + HOST + "/v3/" + call.path, call.query, call.form,
                System.currentTimeMillis() / 1000);
        UpstreamRequest up = UpstreamRequest.of(call.method, url);
        for (String[] h : call.headers) {
            if (!(call.guest && h[0].equals("Authorization"))) {
                up.header(h[0], h[1]);
            }
        }
        if (call.body != null) {
            up.body(call.contentType != null ? call.contentType : "application/x-www-form-urlencoded", call.body);
        }
        UpstreamResponse res = ctx.upstream().execute(up);
        try {
            int status = res.statusCode();
            String text = res.bodyAsString();
            int code = ApiJson.code(text);
            ctx.log().info(call.method + " /v3/" + call.path + (call.guest ? " (guest)" : "") + " -> " + status
                    + " code " + code);
            if (status >= 400) {
                StringBuilder names = new StringBuilder();
                for (String[] q : call.query) {
                    names.append(q[0]).append(q[0].endsWith("fields") ? "=" + q[1] : "").append(' ');
                }
                ctx.log().debug("failed call parameters: " + names);
            }
            if (call.guest && Guest.isAuthFailure(code)) {
                // Never hand a guest the codes that sign the app out: an empty list reads as "nothing here".
                return Call.Result.json(200, ApiJson.emptyList());
            }
            if (call.path.equals("login/") && status >= 400) {
                text = ApiJson.withLoginHint(text);
            }
            if (ctx.settings().getBoolean("images_http")) {
                text = ApiJson.imagesToHttp(text);
            }
            String type = res.header("Content-Type");
            return new Call.Result(status, type != null ? type : "application/json; charset=utf-8", text);
        } finally {
            res.close();
        }
    }

    private static Response toResponse(Call.Result r) throws IOException {
        return Response.bytes(r.status, r.contentType, r.text.getBytes("UTF-8"));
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
