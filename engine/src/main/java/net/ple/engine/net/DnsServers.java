package net.ple.engine.net;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Reads the DNS servers configured for the device's active network. */
public final class DnsServers {

    private DnsServers() {
    }

    public static List<InetSocketAddress> get(Context context) throws IOException {
        List<InetSocketAddress> servers = Build.VERSION.SDK_INT >= 21
                ? Api21.get(context) : legacySystemProperties();
        if (servers.isEmpty()) {
            throw new IOException("no DNS servers are configured for the active network");
        }
        return Collections.unmodifiableList(servers);
    }

    @TargetApi(21)
    private static final class Api21 {
        static List<InetSocketAddress> get(Context context) {
            List<InetSocketAddress> servers = new ArrayList<InetSocketAddress>();
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                return servers;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                Network active = Api23.activeNetwork(manager);
                if (active != null && isUsableNetwork(manager, active)) {
                    add(servers, manager.getLinkProperties(active));
                }
            }
            if (servers.isEmpty()) {
                for (Network network : manager.getAllNetworks()) {
                    if (isUsableNetwork(manager, network)) {
                        add(servers, manager.getLinkProperties(network));
                        if (!servers.isEmpty()) {
                            break;
                        }
                    }
                }
            }
            return servers;
        }

        private static boolean isUsableNetwork(ConnectivityManager manager, Network network) {
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        }

        private static void add(List<InetSocketAddress> servers, LinkProperties properties) {
            if (properties == null) {
                return;
            }
            for (InetAddress address : properties.getDnsServers()) {
                InetSocketAddress server = new InetSocketAddress(address, 53);
                if (!servers.contains(server)) {
                    servers.add(server);
                }
            }
        }
    }

    @TargetApi(23)
    private static final class Api23 {
        static Network activeNetwork(ConnectivityManager manager) {
            return manager.getActiveNetwork();
        }
    }

    private static List<InetSocketAddress> legacySystemProperties() throws IOException {
        List<InetSocketAddress> servers = new ArrayList<InetSocketAddress>();
        try {
            Class<?> systemProperties = Class.forName("android.os.SystemProperties");
            Method get = systemProperties.getMethod("get", String.class);
            for (int i = 1; i <= 4; i++) {
                addNumeric(servers, (String) get.invoke(null, "net.dns" + i));
            }
        } catch (ClassNotFoundException e) {
            throw propertiesReadFailure(e);
        } catch (NoSuchMethodException e) {
            throw propertiesReadFailure(e);
        } catch (IllegalAccessException e) {
            throw propertiesReadFailure(e);
        } catch (InvocationTargetException e) {
            throw propertiesReadFailure(e);
        } catch (SecurityException e) {
            throw propertiesReadFailure(e);
        }
        return servers;
    }

    private static IOException propertiesReadFailure(Exception cause) {
        return new IOException("cannot read configured DNS servers on this Android version", cause);
    }

    private static void addNumeric(List<InetSocketAddress> servers, String value) {
        if (value == null || !value.matches("[0-9a-fA-F:.]+")) {
            return;
        }
        try {
            InetAddress address = InetAddress.getByName(value);
            InetSocketAddress server = new InetSocketAddress(address, 53);
            if (!servers.contains(server)) {
                servers.add(server);
            }
        } catch (UnknownHostException e) {
            // Invalid numeric property values are ignored; no hostname lookup is performed.
        }
    }
}
