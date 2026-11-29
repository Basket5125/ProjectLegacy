package net.ple.engine.core.upstream;

import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.CertificatePinner;
import okhttp3.ConnectionPool;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;

/**
 * Builds the engine's OkHttp 3.12 client (ADR-0004). The caller supplies the TLS stack — on Android a Conscrypt
 * {@code SSLContext} when the probe succeeded, otherwise the platform one — and the bundle trust manager; this
 * class never installs a global security provider.
 *
 * <p>Policy: connect 15 s, read/write 30 s; at most 5 idle connections kept 5 min; no cookies; no HTTP cache;
 * OkHttp's automatic retry is OFF ({@code retryOnConnectionFailure(false)}) because it would also replay
 * non-idempotent requests after a dropped connection — {@link UpstreamClientImpl} retries idempotent requests
 * with repeatable bodies once instead. HTTPS→HTTP redirects are not followed. HTTP/2 is allowed upstream.
 */
public final class UpstreamClientFactory {

    static final int CONNECT_TIMEOUT_SECONDS = 15;
    static final int READ_TIMEOUT_SECONDS = 30;

    private UpstreamClientFactory() {
    }

    /** Shared base client for all tweaks (connection pool is shared). */
    public static OkHttpClient create(SSLSocketFactory sslSocketFactory, X509TrustManager trustManager, Dns dns) {
        if (sslSocketFactory == null || trustManager == null || dns == null) {
            throw new IllegalArgumentException("sslSocketFactory, trustManager and dns are required");
        }
        return new OkHttpClient.Builder()
                .sslSocketFactory(sslSocketFactory, trustManager)
                .dns(dns)
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .connectionPool(new ConnectionPool(5, 5, TimeUnit.MINUTES))
                .retryOnConnectionFailure(false)
                .followRedirects(true)
                .followSslRedirects(false)
                .protocols(java.util.Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .build();
    }

    /** Client for passthrough: same stack, but redirects are handed back to the old app untouched. */
    public static OkHttpClient forPassthrough(OkHttpClient base) {
        return base.newBuilder().followRedirects(false).followSslRedirects(false).build();
    }

    /**
     * Client for a tweak's remote backend (prompt §6.5): bundle trust AND the manifest's SPKI pins for that host.
     *
     * @param pins {@code sha256/<base64>} entries from {@code remote.pins}; at least one
     */
    public static OkHttpClient forRemote(OkHttpClient base, String host, List<String> pins) {
        if (pins == null || pins.isEmpty()) {
            throw new IllegalArgumentException("remote endpoint requires at least one pin");
        }
        CertificatePinner.Builder b = new CertificatePinner.Builder();
        for (String pin : pins) {
            b.add(host, pin);
        }
        return base.newBuilder().certificatePinner(b.build()).followRedirects(false).followSslRedirects(false)
                .build();
    }
}
