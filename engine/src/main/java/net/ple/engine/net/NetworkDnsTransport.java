package net.ple.engine.net;

import android.content.Context;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import net.ple.engine.core.dns.DnsTransport;
import net.ple.engine.core.dns.UdpTransport;

/**
 * Plain UDP to the DNS servers of the network the phone is on right now. Read on every exchange, so switching between
 * Wi-Fi and mobile data needs no restart.
 */
public final class NetworkDnsTransport implements DnsTransport {

    private final Context context;

    public NetworkDnsTransport(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public byte[] exchange(byte[] query) throws IOException {
        List<InetSocketAddress> servers = DnsServers.get(context);
        if (servers.isEmpty()) {
            throw new IOException("no DNS servers configured for the current network");
        }
        IOException last = null;
        for (InetSocketAddress s : servers) {
            try {
                return new UdpTransport(s).exchange(query);
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    @Override
    public String describe() {
        return "network-dns";
    }
}
