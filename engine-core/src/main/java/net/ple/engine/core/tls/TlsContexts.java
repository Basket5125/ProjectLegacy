package net.ple.engine.core.tls;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.core.spi.ServerCredentials;

/**
 * Per-host server {@link SSLContext} cache and {@link SSLEngine} factory with the local-side TLS policy
 * (ADR-0011 §4): TLS 1.0–1.2, legacy-friendly cipher suites, no ALPN (HTTP/1.1 only).
 */
public final class TlsContexts {

    private static final String[] WANTED_PROTOCOLS = {"TLSv1", "TLSv1.1", "TLSv1.2"};

    /** Provider for server contexts (null: the platform default), set once the engine knows a better one. */
    private static volatile java.security.Provider serverProvider;

    private final CertificateSource certificates;
    private final ConcurrentHashMap<String, SSLContext> contexts = new ConcurrentHashMap<String, SSLContext>();

    public TlsContexts(CertificateSource certificates) {
        if (certificates == null) {
            throw new IllegalArgumentException("certificates must not be null");
        }
        this.certificates = certificates;
    }

    /** Server-mode engine for {@code host}. */
    public SSLEngine newServerEngine(String host) throws Exception {
        SSLContext ctx = contextFor(host);
        SSLEngine engine = ctx.createSSLEngine();
        engine.setUseClientMode(false);
        engine.setNeedClientAuth(false);
        engine.setWantClientAuth(false);
        String[] protocols = pick(engine.getSupportedProtocols(), WANTED_PROTOCOLS);
        if (protocols.length > 0) {
            engine.setEnabledProtocols(protocols);
        }
        engine.setEnabledCipherSuites(selectCipherSuites(engine.getSupportedCipherSuites()));
        // No ALPN: never call setApplicationProtocols / setHandshakeApplicationProtocolSelector.
        return engine;
    }

    /** Server contexts created from now on use {@code provider} (e.g. Conscrypt for TLS 1.2 on Android 4.x). */
    public static void setServerProvider(java.security.Provider provider) {
        serverProvider = provider;
    }

    /** Drops cached contexts, e.g. after the CA was regenerated. */
    public void clear() {
        contexts.clear();
    }

    SSLContext contextFor(String host) throws Exception {
        java.security.Provider provider = serverProvider;
        String key = provider == null ? host : host + "|" + provider.getName();
        SSLContext ctx = contexts.get(key);
        if (ctx != null) {
            return ctx;
        }
        ServerCredentials creds = certificates.credentialsFor(host);
        ctx = provider == null ? SSLContext.getInstance("TLS") : SSLContext.getInstance("TLS", provider);
        ctx.init(new KeyManager[] {new FixedKeyManager(creds)}, null, null);
        SSLContext prev = contexts.putIfAbsent(key, ctx);
        return prev != null ? prev : ctx;
    }

    private static String[] pick(String[] supported, String[] wanted) {
        List<String> out = new ArrayList<String>();
        for (String w : wanted) {
            for (String s : supported) {
                if (s.equals(w)) {
                    out.add(w);
                }
            }
        }
        return out.toArray(new String[out.size()]);
    }

    /**
     * Every supported suite except anonymous, NULL, export, single DES, RC4, MD5-based, Kerberos and PSK ones.
     * Keeps AES-CBC-SHA suites old Android clients need and modern ECDHE/GCM suites for newer ones; the
     * signalling suite {@code TLS_EMPTY_RENEGOTIATION_INFO_SCSV} is kept.
     */
    static String[] selectCipherSuites(String[] supported) {
        List<String> out = new ArrayList<String>();
        for (String s : supported) {
            String u = s.toUpperCase(Locale.US);
            if (u.contains("_ANON_") || u.contains("_NULL_") || u.endsWith("_NULL") || u.contains("EXPORT")
                    || u.contains("_DES_CBC_") || u.contains("_DES40_") || u.contains("RC4") || u.endsWith("_MD5")
                    || u.contains("KRB5") || u.contains("PSK")) {
                continue;
            }
            out.add(s);
        }
        return out.toArray(new String[out.size()]);
    }
}
