package net.ple.engine.core.upstream;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import net.ple.engine.core.dns.DnsResolver;
import net.ple.engine.core.spi.EngineLog;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;

/**
 * Per-tweak {@link UpstreamClient} on top of the shared OkHttp client. Logs {@code METHOD host status ms} (never
 * headers or bodies). Retries once — only idempotent methods (GET, HEAD, OPTIONS, PUT, DELETE) with a repeatable
 * body, and only on I/O failure (never on an HTTP status). Wrong-clock TLS failures become
 * {@code system-clock-wrong} errors (ADR-0004 §6).
 *
 * <p>Requests may optionally be restricted to one host (used for remote mode, prompt §6.5).
 */
public final class UpstreamClientImpl implements UpstreamClient {

    private final OkHttpClient client;
    private final String tweakId;
    private final EngineLog log;
    private final DnsResolver.Clock clock;
    private final long buildTimeMillis;
    private final String onlyHost;

    /**
     * @param buildTimeMillis build time of this P:Le version (for the clock plausibility check)
     */
    public UpstreamClientImpl(OkHttpClient client, String tweakId, EngineLog log, DnsResolver.Clock clock,
            long buildTimeMillis) {
        this(client, tweakId, log, clock, buildTimeMillis, null);
    }

    private UpstreamClientImpl(OkHttpClient client, String tweakId, EngineLog log, DnsResolver.Clock clock,
            long buildTimeMillis, String onlyHost) {
        if (client == null || tweakId == null || log == null || clock == null) {
            throw new IllegalArgumentException("client, tweakId, log and clock are required");
        }
        this.client = client;
        this.tweakId = tweakId;
        this.log = log;
        this.clock = clock;
        this.buildTimeMillis = buildTimeMillis;
        this.onlyHost = onlyHost;
    }

    /**
     * Client for a tweak's remote backend (prompt §6.5): requests only to {@code endpoint}'s host, which must
     * present a certificate matching one of {@code pins} in addition to bundle trust.
     */
    public static UpstreamClientImpl remote(OkHttpClient base, String endpoint, java.util.List<String> pins,
            String tweakId, EngineLog log, DnsResolver.Clock clock, long buildTimeMillis) {
        HttpUrl url = HttpUrl.parse(endpoint);
        if (url == null || !url.isHttps()) {
            throw new IllegalArgumentException("remote endpoint must be an https URL: " + endpoint);
        }
        OkHttpClient pinned = UpstreamClientFactory.forRemote(base, url.host(), pins);
        return new UpstreamClientImpl(pinned, tweakId, log, clock, buildTimeMillis, url.host());
    }

    @Override
    public UpstreamResponse execute(UpstreamRequest request) throws IOException {
        HttpUrl url = HttpUrl.parse(request.url());
        if (url == null) {
            throw new IOException("invalid URL: " + request.url());
        }
        if (onlyHost != null && !onlyHost.equals(url.host())) {
            throw new IOException("remote client may only call " + onlyHost + ", not " + url.host());
        }
        boolean retryable = isIdempotent(request.method()) && request.isBodyRepeatable();
        long start = System.currentTimeMillis();
        IOException failure = null;
        for (int attempt = 0; attempt < (retryable ? 2 : 1); attempt++) {
            try {
                Response r = client.newCall(toOkHttp(request, url)).execute();
                log.log(EngineLog.Level.INFO, tweakId, request.method() + " " + url.host() + " " + r.code() + " "
                        + (System.currentTimeMillis() - start) + "ms" + (attempt > 0 ? " (retry)" : ""), null);
                return new UpstreamResponseImpl(r);
            } catch (IOException e) {
                failure = e;
            }
        }
        IOException clockError = ClockCheck.explain(failure, clock.nowMillis(), buildTimeMillis);
        IOException reported = clockError != null ? clockError : failure;
        log.log(EngineLog.Level.WARN, tweakId, request.method() + " " + url.host() + " failed after "
                + (System.currentTimeMillis() - start) + "ms: " + reported.getMessage(), null);
        throw reported;
    }

    static boolean isIdempotent(String method) {
        return method.equals("GET") || method.equals("HEAD") || method.equals("OPTIONS") || method.equals("PUT")
                || method.equals("DELETE");
    }

    private static Request toOkHttp(UpstreamRequest r, HttpUrl url) {
        Request.Builder b = new Request.Builder().url(url);
        for (String[] h : r.headerList()) {
            b.addHeader(h[0], h[1]);
        }
        RequestBody body = null;
        if (r.hasBody()) {
            body = streamBody(r.contentType(), r.bodyStream(), r.contentLength());
        } else if (requiresBody(r.method())) {
            body = RequestBody.create(null, new byte[0]);
        }
        return b.method(r.method(), body).build();
    }

    static boolean requiresBody(String method) {
        String m = method.toUpperCase(Locale.US);
        return m.equals("POST") || m.equals("PUT") || m.equals("PATCH") || m.equals("PROPPATCH")
                || m.equals("REPORT");
    }

    /** One-shot request body over a stream; length {@code -1} means chunked. */
    static RequestBody streamBody(String contentType, final InputStream in, final long length) {
        final MediaType type = contentType == null ? null : MediaType.parse(contentType);
        return new RequestBody() {
            @Override
            public MediaType contentType() {
                return type;
            }

            @Override
            public long contentLength() {
                return length;
            }

            @Override
            public void writeTo(BufferedSink sink) throws IOException {
                Source source = Okio.source(in);
                try {
                    if (length >= 0) {
                        sink.write(source, length);
                    } else {
                        sink.writeAll(source);
                    }
                } finally {
                    source.close();
                }
            }
        };
    }
}
