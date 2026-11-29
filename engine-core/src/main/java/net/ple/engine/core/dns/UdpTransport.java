package net.ple.engine.core.dns;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;

/**
 * Plain DNS over UDP (RFC 1035) to one server. Each attempt uses a fresh socket (random source port); responses
 * from other addresses are ignored. Truncated responses are returned as-is — the resolver treats TC as a failure
 * of this transport (no TCP fallback: A/AAAA answers for single hosts fit in 512 bytes).
 */
public final class UdpTransport implements DnsTransport {

    private static final int MAX_RESPONSE = 4096;

    private final InetSocketAddress server;
    private final int timeoutMillis;
    private final int attempts;

    /** Defaults: 2 s timeout, 2 attempts. */
    public UdpTransport(InetSocketAddress server) {
        this(server, 2000, 2);
    }

    public UdpTransport(InetSocketAddress server, int timeoutMillis, int attempts) {
        if (server == null || server.isUnresolved() || timeoutMillis <= 0 || attempts < 1) {
            throw new IllegalArgumentException("Invalid UDP transport configuration");
        }
        this.server = server;
        this.timeoutMillis = timeoutMillis;
        this.attempts = attempts;
    }

    @Override
    public byte[] exchange(byte[] query) throws IOException {
        IOException last = null;
        for (int i = 0; i < attempts; i++) {
            DatagramSocket socket = new DatagramSocket();
            try {
                socket.setSoTimeout(timeoutMillis);
                socket.send(new DatagramPacket(query, query.length, server));
                byte[] buf = new byte[MAX_RESPONSE];
                long deadline = System.currentTimeMillis() + timeoutMillis;
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    if (!server.getAddress().equals(p.getAddress()) || server.getPort() != p.getPort()) {
                        // Spoofed or stray packet: keep waiting for the real server until the deadline.
                        int left = (int) (deadline - System.currentTimeMillis());
                        if (left <= 0) {
                            throw new SocketTimeoutException("no response from " + describe());
                        }
                        socket.setSoTimeout(left);
                        continue;
                    }
                    byte[] out = new byte[p.getLength()];
                    System.arraycopy(buf, 0, out, 0, out.length);
                    return out;
                }
            } catch (IOException e) {
                last = e;
            } finally {
                socket.close();
            }
        }
        throw last != null ? last : new IOException("no response from " + describe());
    }

    @Override
    public String describe() {
        return "udp:" + server.getAddress().getHostAddress() + ":" + server.getPort();
    }
}
