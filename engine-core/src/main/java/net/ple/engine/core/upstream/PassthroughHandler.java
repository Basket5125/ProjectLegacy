package net.ple.engine.core.upstream;

import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.ple.engine.core.dispatch.ErrorResponses;
import net.ple.engine.core.dispatch.UnmatchedHandler;
import net.ple.engine.core.http.RequestHead;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.spi.EngineLog;
import net.ple.sdk.Response;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;

/**
 * Forwards an intercepted request unchanged to the real server (prompt §5.5 "passthrough") and streams the answer
 * back. Names are resolved by the engine's resolver inside {@code client} — never by the system, whose hosts file
 * points intercepted hosts back at the engine.
 *
 * <p>The original port is not known after the iptables redirect, so the scheme's default port is used. Hop-by-hop
 * headers are dropped; {@code Accept-Encoding}/{@code Content-Encoding} pass through untouched, so compressed bodies
 * are relayed byte-for-byte. Redirects are returned to the old app, not followed. A missing {@code Content-Type}
 * is sent as {@code application/octet-stream}.
 */
public final class PassthroughHandler implements UnmatchedHandler {

    private static final Set<String> HOP_BY_HOP = new HashSet<String>();

    static {
        for (String h : new String[] {"connection", "keep-alive", "proxy-connection", "proxy-authenticate",
            "proxy-authorization", "te", "trailer", "trailers", "transfer-encoding", "upgrade", "host",
            "content-length"}) {
            HOP_BY_HOP.add(h);
        }
    }

    private final OkHttpClient client;
    private final EngineLog log;
    private final int portOverride;

    /** @param base shared upstream client; a no-redirect variant is derived from it */
    public PassthroughHandler(OkHttpClient base, EngineLog log) {
        this(base, log, -1);
    }

    /** Tests only: forward to {@code portOverride} instead of the scheme's default port. */
    PassthroughHandler(OkHttpClient base, EngineLog log, int portOverride) {
        this.client = UpstreamClientFactory.forPassthrough(base);
        this.log = log;
        this.portOverride = portOverride;
    }

    @Override
    public Response handle(RequestImpl request) throws Exception {
        RequestHead head = request.head();
        String target = request.scheme() + "://" + request.host() + head.rawPath()
                + (head.rawQuery() == null || head.rawQuery().length() == 0 ? "" : "?" + head.rawQuery());
        HttpUrl url = HttpUrl.parse(target);
        if (url == null) {
            return ErrorResponses.of(400, "cannot build upstream URL for passthrough");
        }
        if (portOverride > 0) {
            url = url.newBuilder().port(portOverride).build();
        }
        Request.Builder b = new Request.Builder().url(url);
        for (String name : request.headerNames()) {
            if (HOP_BY_HOP.contains(name.toLowerCase(Locale.US))) {
                continue;
            }
            for (String v : request.headers(name)) {
                b.addHeader(name, v);
            }
        }
        String method = request.method();
        RequestBody body = null;
        boolean hasBody = request.contentLength() > 0 || request.contentLength() < 0
                && request.header("Transfer-Encoding") != null;
        if (hasBody) {
            body = UpstreamClientImpl.streamBody(request.header("Content-Type"), request.body(),
                    request.contentLength());
        } else if (UpstreamClientImpl.requiresBody(method)) {
            body = RequestBody.create(null, new byte[0]);
        }
        long start = System.currentTimeMillis();
        okhttp3.Response r;
        try {
            r = client.newCall(b.method(method, body).build()).execute();
        } catch (IOException e) {
            log.log(EngineLog.Level.WARN, "engine", "passthrough " + method + " " + url.host() + " failed: "
                    + e.getMessage(), null);
            return ErrorResponses.of(502, "upstream unreachable: " + e.getMessage());
        }
        log.log(EngineLog.Level.INFO, "engine", "passthrough " + method + " " + url.host() + " " + r.code() + " "
                + (System.currentTimeMillis() - start) + "ms", null);
        ResponseBody rb = r.body();
        Response out;
        if (rb == null || method.equals("HEAD") || r.code() == 204 || r.code() == 304) {
            r.close();
            out = Response.status(r.code());
        } else {
            String type = r.header("Content-Type");
            out = Response.stream(r.code(), type != null ? type : "application/octet-stream", rb.byteStream(),
                    rb.contentLength());
        }
        for (String name : r.headers().names()) {
            String lower = name.toLowerCase(Locale.US);
            if (HOP_BY_HOP.contains(lower) || lower.equals("content-type")) {
                continue;
            }
            for (String v : r.headers(name)) {
                out.header(name, v);
            }
        }
        return out;
    }
}
