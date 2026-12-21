package net.ple.engine.net;

import android.content.Context;
import android.os.Build;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import okhttp3.internal.tls.OkHostnameVerifier;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.core.dns.DnsResolver;
import net.ple.engine.core.dns.DnsTransport;
import net.ple.engine.core.dns.DohTransport;
import net.ple.engine.core.dns.UdpTransport;
import net.ple.engine.core.upstream.CaBundle;
import net.ple.engine.core.upstream.UpstreamClientFactory;
import net.ple.engine.log.EngineLogImpl;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import org.conscrypt.Conscrypt;

/**
 * Upstream HTTP stack (prompt §5.4, ADR-0004): OkHttp 3.12 with the bundled Mozilla CA set and the engine's own DNS
 * resolver (never the system resolver — it answers 127.80.x.y for intercepted hosts). Built lazily: parsing the
 * bundle and, on first run, the Conscrypt probe take a while on old phones.
 *
 * <p>TLS provider choice (ADR-0004):
 * <ol>
 *   <li>Conscrypt, if {@link ConscryptProbe} passed — TLS 1.2/1.3 even on Android 2.3/4.x. The provider is passed
 *       explicitly to {@code SSLContext.getInstance}; it is never installed process-wide.</li>
 *   <li>Otherwise the platform provider on API 20+ (TLS 1.2 enabled by default).</li>
 *   <li>Otherwise no upstream: the platform offers only TLS 1.0 there, which current servers refuse.</li>
 * </ol>
 * Trust always comes from the bundled CA set: Conscrypt on Android has no TrustManagerFactory, and old system
 * stores lack current roots.
 */
public final class UpstreamStack {

    /** Platform TLS 1.2 is on by default from API 20 (ADR-0004 §5). */
    private static final int PLATFORM_TLS12_SDK = 20;

    private final Context context;
    private final EngineLogImpl log;
    private OkHttpClient client;
    private javax.net.ssl.SSLSocketFactory tlsContext;
    private DnsResolver dnsResolver;
    private String provider = "not initialised";
    private String unavailableReason;

    public UpstreamStack(Context context, EngineLogImpl log) {
        this.context = context;
        this.log = log;
    }

    /**
     * @throws IOException with a readable reason if this device cannot do modern TLS (no Conscrypt, API &lt; 20)
     */
    public synchronized OkHttpClient client() throws Exception {
        if (client != null) {
            return client;
        }
        if (unavailableReason != null) {
            throw new IOException(unavailableReason);
        }
        CaBundle bundle = CaBundle.loadBundled();
        X509TrustManager trust = new BundledChainTrust(bundle.trustManager(), bundle.encoded(), log);
        javax.net.ssl.SSLSocketFactory tls = chooseTls(trust);
        if (tls == null) {
            throw new IOException(unavailableReason);
        }
        OkHttpClient bootstrap = UpstreamClientFactory.create(tls, trust, Dns.SYSTEM);
        List<DnsTransport> transports = new ArrayList<DnsTransport>();
        transports.add(new DohTransport(DohTransport.cloudflare(), bootstrap));
        transports.add(new DohTransport(DohTransport.google(), bootstrap));
        // The network's own resolvers: for networks that block public DNS (issue #7).
        transports.add(new NetworkDnsTransport(context));
        transports.add(new UdpTransport(new InetSocketAddress("1.1.1.1", 53)));
        transports.add(new UdpTransport(new InetSocketAddress("8.8.8.8", 53)));
        DnsResolver dns = new DnsResolver(transports, false, log, DnsResolver.systemClock());
        client = UpstreamClientFactory.create(tls, trust, dns);
        tlsContext = tls;
        dnsResolver = dns;
        log.info("engine", "upstream stack ready (TLS: " + provider + ", bundled CA set, own DNS)");
        return client;
    }

    /**
     * Plain TCP connection to {@code host:port} through the engine's own DNS (never the hosts file), for apps
     * outside a host's scope whose traffic is tunnelled unchanged (ADR-0019).
     */
    public Socket connectRaw(String host, int port, int timeoutMs) throws IOException {
        DnsResolver dns;
        try {
            client();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("upstream unavailable: " + e);
        }
        synchronized (this) {
            dns = dnsResolver;
        }
        IOException last = null;
        for (InetAddress a : dns.lookup(host)) {
            Socket raw = new Socket();
            try {
                raw.connect(new InetSocketAddress(a, port), timeoutMs);
                raw.setTcpNoDelay(true);
                return raw;
            } catch (IOException e) {
                closeQuietly(raw);
                last = e;
            }
        }
        throw last != null ? last : new IOException("no address for " + host);
    }

    /**
     * TLSFix upstream (ADR-0016): a raw TLS 1.2/1.3 connection to {@code host:port} through the engine's own DNS,
     * chain verified against the bundled CA set during the handshake and the host name checked afterwards.
     * Nothing is ever relaxed: any failure throws.
     */
    public Socket connectVerified(String host, int port, int timeoutMs) throws IOException {
        javax.net.ssl.SSLSocketFactory tls;
        DnsResolver dns;
        try {
            client();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("upstream unavailable: " + e);
        }
        synchronized (this) {
            tls = tlsContext;
            dns = dnsResolver;
        }
        IOException last = null;
        for (InetAddress a : dns.lookup(host)) {
            Socket raw = new Socket();
            try {
                raw.connect(new InetSocketAddress(a, port), timeoutMs);
                raw.setSoTimeout(timeoutMs);
                raw.setTcpNoDelay(true);
            } catch (IOException e) {
                closeQuietly(raw);
                last = e;
                continue;
            }
            SSLSocket s = null;
            try {
                s = (SSLSocket) tls.createSocket(raw, host, port, true);
                List<String> modern = new ArrayList<String>();
                for (String p : s.getSupportedProtocols()) {
                    if (p.equals("TLSv1.3") || p.equals("TLSv1.2")) {
                        modern.add(p);
                    }
                }
                if (modern.isEmpty()) {
                    throw new SSLException("no TLS 1.2/1.3 available");
                }
                s.setEnabledProtocols(modern.toArray(new String[0]));
                if (Conscrypt.isConscrypt(s)) {
                    Conscrypt.setHostname(s, host);
                }
                s.startHandshake();
                if (!OkHostnameVerifier.INSTANCE.verify(host, s.getSession())) {
                    throw new SSLPeerUnverifiedException("certificate does not match " + host);
                }
                s.setSoTimeout(0);
                return s;
            } catch (IOException e) {
                if (s != null) {
                    closeQuietly(s);
                }
                closeQuietly(raw);
                // A verification failure is final; only connection errors try the next address.
                throw e;
            }
        }
        throw last != null ? last : new IOException("no address for " + host);
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Best effort.
        }
    }

    /** Which TLS provider the upstream uses, or why upstream is unavailable (for status/UI). */
    public synchronized String describe() {
        return unavailableReason != null ? "unavailable: " + unavailableReason : provider;
    }

    private javax.net.ssl.SSLSocketFactory chooseTls(X509TrustManager trust) throws Exception {
        // A native crash of the previous engine run inside Conscrypt marks it failed here, before it is used again.
        java.io.File report = net.ple.engine.crash.CrashReports.scanAndNotify(context, null);
        if (report != null) {
            log.warn("engine", "previous crash found, report saved: " + report.getName(), null);
        }
        ConscryptProbe probe = ConscryptProbe.decide(context, log);
        if (probe.verdict() == ConscryptProbe.Verdict.OK) {
            try {
                SSLContext ctx = SSLContext.getInstance("TLS", Conscrypt.newProvider());
                ctx.init(null, new TrustManager[] {trust}, null);
                provider = "conscrypt " + probe.detail();
                if (Build.VERSION.SDK_INT < PLATFORM_TLS12_SDK) {
                    // The platform SSLEngine is TLS 1.0 only before API 20; apps with a modern TLS stack
                    // (Cronet in Google Play services) refuse it, so the local side uses Conscrypt too.
                    net.ple.engine.core.tls.TlsContexts.setServerProvider(Conscrypt.newProvider());
                }
                return ctx.getSocketFactory();
            } catch (Exception e) {
                log.warn("engine", "Conscrypt passed the probe but failed to initialise", e);
            }
        } else {
            log.info("engine", "Conscrypt not used: " + probe.verdict() + " (" + probe.detail() + ")");
        }
        if (Build.VERSION.SDK_INT >= PLATFORM_TLS12_SDK) {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[] {trust}, null);
            provider = "platform";
            return ctx.getSocketFactory();
        }
        // No Conscrypt (ARMv5/ARMv6, or it crashed) and a TLS 1.0-only platform: Bouncy Castle's pure-Java TLS.
        provider = "bouncycastle (Conscrypt " + probe.verdict() + ")";
        return new BcTlsSocketFactory(trust);
    }
}
