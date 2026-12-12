package net.ple.engine.caps;

import android.content.Context;
import android.content.pm.PackageManager;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.ple.engine.core.server.TlsFixServer;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.root.RootAccess;
import net.ple.root.CommandResult;
import net.ple.root.TlsFixIptables;

/**
 * {@code intercept_all_tls} (ADR-0016, "TLSFix"): system-wide TLS upgrade in root mode. Runs a
 * {@link TlsFixServer} on {@code 127.0.0.1:18444} and the {@code PLE_TLSFIX} nat chain that sends every other
 * port-443 connection of the apps the user selected there (never PLE's own uid or root).
 */
public final class TlsFixCapability implements Capability {

    public static final String ID = "intercept_all_tls";
    public static final int PORT = 18444;
    /** Engine TLS port of tweak hosts (same as {@code Engine.TLS_PORT}). */
    private static final int TWEAK_TLS_PORT = 18443;
    private static final int MAX_CONNECTIONS = 48;
    private static final int UPSTREAM_TIMEOUT_MS = 15000;

    /** Reports whether the engine runs in VPN mode (TLSFix is root-only). */
    public interface Mode {
        boolean vpn();
    }

    private final Context context;
    private final RootAccess root;
    private final CertificateSource certificates;
    private final UpstreamStack upstream;
    private final EngineLogImpl log;
    private final Mode mode;
    private volatile Map<String, String> tweakHosts = Collections.emptyMap();
    private Set<String> includedPackages = Collections.emptySet();
    private TlsFixServer server;

    public TlsFixCapability(Context context, RootAccess root, CertificateSource certificates, UpstreamStack upstream,
            EngineLogImpl log, Mode mode) {
        this.context = context;
        this.root = root;
        this.certificates = certificates;
        this.upstream = upstream;
        this.log = log;
        this.mode = mode;
    }

    @Override
    public String id() {
        return ID;
    }

    /**
     * Pseudo package of the selection list for Android's media server (uid 1013): it, not the app, opens the HTTPS
     * links of streamed video and audio, so it needs TLSFix for those to play.
     */
    public static final String MEDIA_SERVER = "@mediaserver";
    private static final int MEDIA_UID = 1013;

    /** Package names whose port-443 traffic goes through TLSFix (tweak setting {@code includedApps}). */
    public void setIncludedPackages(Set<String> packages) {
        this.includedPackages = new LinkedHashSet<String>(packages);
    }

    @Override
    public Status check() {
        if (mode.vpn()) {
            return new Status(Availability.UNSUPPORTED, "root mode only (not available in VPN mode)");
        }
        return root.detect().found ? new Status(Availability.NEEDS_SETUP, null)
                : new Status(Availability.UNSUPPORTED, "needs root");
    }

    @Override
    public void setup() throws Exception {
        if (mode.vpn()) {
            throw new IllegalStateException("TLSFix works in root mode only");
        }
        TlsFixIptables ipt = new TlsFixIptables(root.shell(), "iptables");
        if (!ipt.probe()) {
            throw new IllegalStateException("TLSFix needs the iptables nat table");
        }
        if (server == null) {
            server = new TlsFixServer(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), certificates,
                    new TlsFixServer.Upstream() {
                        @Override
                        public Socket connectVerified(String host, int port) throws IOException {
                            return upstream.connectVerified(host, port, UPSTREAM_TIMEOUT_MS);
                        }
                    }, new TlsFixServer.OriginalDestination() {
                        @Override
                        public InetSocketAddress lookup(Socket accepted) {
                            return conntrack(accepted);
                        }
                    }, new TlsFixServer.TweakHosts() {
                        @Override
                        public InetSocketAddress endpointFor(String host) {
                            String ip = tweakHosts.get(host.toLowerCase(java.util.Locale.US));
                            return ip != null ? new InetSocketAddress(ip, TWEAK_TLS_PORT) : null;
                        }
                    }, log, MAX_CONNECTIONS);
            server.start();
        }
        ipt.apply(PORT, includedUids(), neverUids());
        log.info(ID, includedPackages.isEmpty() ? "TLSFix active, but no app is selected"
                : "TLSFix active for " + includedPackages);
    }

    @Override
    public void teardown() throws Exception {
        try {
            new TlsFixIptables(root.shell(), "iptables").teardown();
        } finally {
            if (server != null) {
                server.stop();
                server = null;
            }
        }
    }

    @Override
    public boolean isInPlace() throws Exception {
        return server != null && server.isRunning() && new TlsFixIptables(root.shell(), "iptables").isActive(PORT);
    }

    @Override
    public void sync(Map<String, String> hosts) throws Exception {
        Map<String, String> copy = new HashMap<String, String>();
        for (Map.Entry<String, String> e : hosts.entrySet()) {
            copy.put(e.getKey().toLowerCase(java.util.Locale.US), e.getValue());
        }
        tweakHosts = copy;
        if (server != null) {
            new TlsFixIptables(root.shell(), "iptables").apply(PORT, includedUids(), neverUids());
        }
    }

    /** Never redirected, even if selected: PLE itself, so the engine's upstream sockets don't loop back. */
    private static Set<Integer> neverUids() {
        return Collections.singleton(android.os.Process.myUid());
    }

    /** The uids of the selected packages that are installed (and of the media server, if selected). */
    private Set<Integer> includedUids() {
        Set<Integer> uids = new java.util.TreeSet<Integer>();
        PackageManager pm = context.getPackageManager();
        for (String pkg : includedPackages) {
            if (MEDIA_SERVER.equals(pkg)) {
                uids.add(MEDIA_UID);
                continue;
            }
            try {
                uids.add(pm.getApplicationInfo(pkg, 0).uid);
            } catch (PackageManager.NameNotFoundException e) {
                log.warn(ID, "selected app not installed: " + pkg, null);
            }
        }
        return uids;
    }

    /**
     * Original destination of a redirected connection from the kernel's conntrack table (root only; Java has no
     * {@code SO_ORIGINAL_DST}). The reply tuple of the entry is {@code src=127.0.0.1 sport=PORT dport=<client port>}.
     */
    private InetSocketAddress conntrack(Socket accepted) {
        int clientPort = accepted.getPort();
        try {
            CommandResult r = root.shell().run("grep -h -F 'sport=" + PORT + " dport=" + clientPort + " ' "
                    + "/proc/net/nf_conntrack /proc/net/ip_conntrack 2>/dev/null", 5000);
            for (String line : r.stdout()) {
                InetSocketAddress a = parseConntrack(line, clientPort);
                if (a != null) {
                    return a;
                }
            }
        } catch (Exception e) {
            log.warn(ID, "conntrack lookup failed", e);
        }
        return null;
    }

    /** First tuple of a conntrack line whose source port is {@code clientPort}: its {@code dst} and {@code dport}. */
    static InetSocketAddress parseConntrack(String line, int clientPort) {
        String dst = null;
        String sport = null;
        String dport = null;
        for (String tok : line.trim().split("\\s+")) {
            if (dst == null && tok.startsWith("dst=")) {
                dst = tok.substring(4);
            } else if (sport == null && tok.startsWith("sport=")) {
                sport = tok.substring(6);
            } else if (dport == null && tok.startsWith("dport=")) {
                dport = tok.substring(6);
                break;
            }
        }
        if (dst == null || dport == null || !String.valueOf(clientPort).equals(sport)
                || !dst.matches("[0-9.]+")) {
            return null;
        }
        try {
            return new InetSocketAddress(InetAddress.getByName(dst), Integer.parseInt(dport));
        } catch (Exception e) {
            return null;
        }
    }
}
