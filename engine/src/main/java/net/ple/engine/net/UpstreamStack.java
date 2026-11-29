package net.ple.engine.net;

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

/**
 * Upstream HTTP stack (prompt §5.4, ADR-0004): OkHttp with the bundled Mozilla CA set and the engine's own DNS
 * resolver (never the system resolver — it answers 127.80.x.y for intercepted hosts). Built lazily: parsing the
 * bundle takes ~0.5 s on old phones.
 *
 * <p>TLS provider: platform {@code SSLContext} for now. Conscrypt with the out-of-process probe (ADR-0004 §4) is a
 * follow-up; until then API 9–19 devices only reach servers that still accept their platform TLS.
 */
public final class UpstreamStack {

    private final EngineLogImpl log;
    private OkHttpClient client;

    public UpstreamStack(EngineLogImpl log) {
        this.log = log;
    }

    public synchronized OkHttpClient client() throws Exception {
        if (client != null) {
            return client;
        }
        X509TrustManager trust = CaBundle.loadBundled().trustManager();
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[] {trust}, null);
        OkHttpClient bootstrap = UpstreamClientFactory.create(tls.getSocketFactory(), trust, Dns.SYSTEM);
        List<DnsTransport> transports = new ArrayList<DnsTransport>();
        transports.add(new DohTransport(DohTransport.cloudflare(), bootstrap));
        transports.add(new DohTransport(DohTransport.google(), bootstrap));
        transports.add(new UdpTransport(new InetSocketAddress("1.1.1.1", 53)));
        transports.add(new UdpTransport(new InetSocketAddress("8.8.8.8", 53)));
        DnsResolver dns = new DnsResolver(transports, false, log, DnsResolver.systemClock());
        client = UpstreamClientFactory.create(tls.getSocketFactory(), trust, dns);
        log.info("engine", "upstream stack ready (platform TLS, bundled CA set, own DNS)");
        return client;
    }
}
