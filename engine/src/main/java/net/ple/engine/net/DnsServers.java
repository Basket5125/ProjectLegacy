package net.ple.engine.net;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * DNS servers configured for the device's active network (Wi-Fi / mobile), used as a fallback when the public
 * resolvers are unreachable, e.g. on networks that block 1.1.1.1 and 8.8.8.8 (issue #7). Based on the approach in
 * PR #8 by SpareEnderboy.
 *
 * <p>Never returns PLE's own VPN DNS (10.111.0.53) or loopback addresses: querying those would loop back into the
 * engine, which answers pool addresses for intercepted hosts.
 */
public final class DnsServers {

    private static final String PLE_VPN_DNS = "10.111.0.53";

    private DnsServers() {
    }

    /** @return the current network's DNS servers on port 53; empty if none can be read (never throws) */
    public static List<InetSocketAddress> get(Context context) {
        List<InetSocketAddress> servers = new ArrayList<InetSocketAddress>();
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                Api21.collect(context, servers);
            }
            if (servers.isEmpty()) {
                legacySystemProperties(servers);
            }
        } catch (RuntimeException e) {
            // Vendor ROM quirks (SecurityException, hidden-API changes): no network DNS, public resolvers remain.
        }
        return servers;
    }

    @TargetApi(21)
    private static final class Api21 {
        static void collect(Context context, List<InetSocketAddress> out) {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                Network active = cm.getActiveNetwork();
                if (active != null && usable(cm, active)) {
                    add(out, cm.getLinkProperties(active));
                }
            }
            if (out.isEmpty()) {
                for (Network n : cm.getAllNetworks()) {
                    if (usable(cm, n)) {
                        add(out, cm.getLinkProperties(n));
                        if (!out.isEmpty()) {
                            break;
                        }
                    }
                }
            }
        }

        private static boolean usable(ConnectivityManager cm, Network n) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        }

        private static void add(List<InetSocketAddress> out, LinkProperties lp) {
            if (lp == null) {
                return;
            }
            for (InetAddress a : lp.getDnsServers()) {
                addAddress(out, a);
            }
        }
    }

    /** Android &lt; 5: {@code net.dns1..4} system properties (numeric values only, no lookups). */
    private static void legacySystemProperties(List<InetSocketAddress> out) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class);
            for (int i = 1; i <= 4; i++) {
                String v = (String) get.invoke(null, "net.dns" + i);
                if (v != null && v.matches("[0-9a-fA-F:.]+")) {
                    try {
                        addAddress(out, InetAddress.getByName(v));
                    } catch (java.net.UnknownHostException ignored) {
                        // not a valid literal
                    }
                }
            }
        } catch (Exception e) {
            // hidden API unavailable on this ROM
        }
    }

    private static void addAddress(List<InetSocketAddress> out, InetAddress a) {
        if (a == null || a.isLoopbackAddress() || a.isAnyLocalAddress()
                || PLE_VPN_DNS.equals(a.getHostAddress())) {
            return;
        }
        InetSocketAddress s = new InetSocketAddress(a, 53);
        if (!out.contains(s)) {
            out.add(s);
        }
    }
}
