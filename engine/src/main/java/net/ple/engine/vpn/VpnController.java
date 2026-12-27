package net.ple.engine.vpn;

import android.content.Context;
import android.net.VpnService;
import android.os.Build;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.engine.core.vpn.VpnConfig;

/**
 * Engine-side handle of the VPN mode (ADR-0014). The pool mirrors the loopback allocation: {@code 127.80.a.b} in
 * the engine state is {@code 10.112.a.b} inside the VPN, so one allocation serves both modes.
 */
public final class VpnController {

    /** Same ports as {@code Engine.TLS_PORT} / {@code HTTP_PORT}. */
    private static final int TLS_PORT = 18443;
    private static final int HTTP_PORT = 18080;
    private static final long START_TIMEOUT_MS = 15000;

    private static volatile Map<String, String> hosts = Collections.emptyMap();
    /** The network's DNS servers, captured before the VPN replaces them (issue #7). */
    private static volatile List<InetSocketAddress> networkDns = Collections.emptyList();
    private static volatile VpnConfig config = buildConfig(hosts, networkDns);

    private VpnController() {
    }

    /** True if the system lets PLE run a VPN without asking (consent given, no other VPN app prepared). */
    public static boolean hasConsent(Context context) {
        if (Build.VERSION.SDK_INT < 14) {
            return false;
        }
        try {
            return VpnService.prepare(context) == null;
        } catch (RuntimeException e) {
            // Some 4.4 ROMs throw NullPointerException from IConnectivityManager.prepareVpn: no VPN there.
            return false;
        }
    }

    public static boolean isRunning() {
        return PleVpnService.running() != null;
    }

    /** Last start failure or revocation reason, or {@code null}. */
    public static String lastError() {
        return PleVpnService.lastError();
    }

    /** Starts the VPN with the current host map; waits up to 15 s. */
    public static synchronized void start(Context context) throws Exception {
        if (isRunning()) {
            return;
        }
        networkDns = net.ple.engine.net.DnsServers.get(context);
        config = buildConfig(hosts, networkDns);
        if (!PleVpnService.startAndWait(context, START_TIMEOUT_MS)) {
            String why = PleVpnService.lastError();
            throw new IllegalStateException(why != null ? why : "VPN did not come up within 15 s");
        }
    }

    public static void stop(Context context) {
        PleVpnService.stop(context);
    }

    /** @param hosts host (or {@code *.suffix}) to its {@code 127.80.a.b} address, as allocated by the engine */
    public static void sync(Map<String, String> updated) {
        hosts = Collections.unmodifiableMap(new LinkedHashMap<String, String>(updated));
        config = buildConfig(hosts, networkDns);
        PleVpnService s = PleVpnService.running();
        if (s != null) {
            s.update(config);
        }
    }

    static VpnConfig currentConfig() {
        return config;
    }

    public static String stats() {
        PleVpnService s = PleVpnService.running();
        return s != null ? s.stats() : "not running";
    }

    /** {@code 127.80.a.b} → {@code 10.112.a.b}. */
    static String poolAddress(String loopback) {
        String[] p = loopback.split("\\.");
        if (p.length != 4 || !p[0].equals("127") || !p[1].equals("80")) {
            throw new IllegalArgumentException("not a PLE loopback address: " + loopback);
        }
        return "10.112." + p[2] + "." + p[3];
    }

    static VpnConfig buildConfig(Map<String, String> hosts, List<InetSocketAddress> network) {
        Map<String, InetAddress> exact = new LinkedHashMap<String, InetAddress>();
        Map<String, InetAddress> wild = new LinkedHashMap<String, InetAddress>();
        try {
            for (Map.Entry<String, String> e : hosts.entrySet()) {
                InetAddress a = InetAddress.getByName(poolAddress(e.getValue()));
                if (e.getKey().startsWith("*.")) {
                    wild.put(e.getKey().substring(2), a);
                } else {
                    exact.put(e.getKey(), a);
                }
            }
            // Non-intercepted queries go where they went without PLE (the network's resolvers) first, then to the
            // public resolvers.
            List<InetSocketAddress> dns = new ArrayList<InetSocketAddress>(network);
            dns.add(new InetSocketAddress(InetAddress.getByName("1.1.1.1"), 53));
            dns.add(new InetSocketAddress(InetAddress.getByName("8.8.8.8"), 53));
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            return new VpnConfig(InetAddress.getByName(PleVpnService.ADDRESS), InetAddress.getByName(PleVpnService.DNS),
                    Collections.unmodifiableMap(exact), Collections.unmodifiableMap(wild),
                    Collections.unmodifiableList(dns), new InetSocketAddress(loopback, TLS_PORT),
                    new InetSocketAddress(loopback, HTTP_PORT));
        } catch (UnknownHostException e) {
            // Only numeric literals are parsed here; this cannot happen.
            throw new IllegalStateException(e);
        }
    }
}
