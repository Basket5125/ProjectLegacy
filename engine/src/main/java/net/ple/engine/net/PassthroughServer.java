package net.ple.engine.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import net.ple.engine.log.EngineLogImpl;

/**
 * Byte tunnel for apps outside a host's scope (ADR-0019): iptables sends their connections to an intercepted
 * 127.80.x.y address here instead of to the engine server, and they are piped unchanged to the real server.
 * Nothing is decrypted, read or logged beyond the host name.
 */
public final class PassthroughServer {

    /** Port that receives redirected port-443 connections of unscoped apps. */
    public static final int TLS_PORT = 18445;
    /** Port that receives redirected port-80 connections of unscoped apps. */
    public static final int HTTP_PORT = 18081;

    private static final String SRC = "passthrough";
    private static final int CONNECT_TIMEOUT_MS = 15000;

    /** Maps the local (127.80.x.y) address a connection arrived on to its host name. */
    public interface Hosts {
        String hostFor(InetAddress localAddress);
    }

    private final UpstreamStack upstream;
    private final Hosts hosts;
    private final EngineLogImpl log;
    private final List<ServerSocket> sockets = new ArrayList<ServerSocket>();
    private volatile boolean running;

    public PassthroughServer(UpstreamStack upstream, Hosts hosts, EngineLogImpl log) {
        this.upstream = upstream;
        this.hosts = hosts;
        this.log = log;
    }

    /** Listens on both passthrough ports of every address; an address that cannot be bound is logged and skipped. */
    public synchronized void start(Collection<String> addresses) {
        running = true;
        for (String ip : addresses) {
            listen(ip, TLS_PORT, 443);
            listen(ip, HTTP_PORT, 80);
        }
    }

    public synchronized void stop() {
        running = false;
        for (ServerSocket s : sockets) {
            closeQuietly(s);
        }
        sockets.clear();
    }

    private void listen(String ip, int localPort, final int remotePort) {
        final ServerSocket server;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getByName(ip), localPort), 50);
        } catch (IOException e) {
            log.warn(SRC, "cannot listen on " + ip + ":" + localPort, e);
            return;
        }
        sockets.add(server);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running && !server.isClosed()) {
                    try {
                        handle(server.accept(), remotePort);
                    } catch (IOException e) {
                        if (running && !server.isClosed()) {
                            log.warn(SRC, "accept failed", e);
                        }
                    }
                }
            }
        }, "ple-pass-" + ip + ":" + localPort);
        t.setDaemon(true);
        t.start();
    }

    private void handle(final Socket client, final int remotePort) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                String host = hosts.hostFor(client.getLocalAddress());
                if (host == null) {
                    closeQuietly(client);
                    return;
                }
                Socket remote;
                try {
                    remote = upstream.connectRaw(host, remotePort, CONNECT_TIMEOUT_MS);
                } catch (IOException e) {
                    log.warn(SRC, "cannot reach " + host + ":" + remotePort, null);
                    closeQuietly(client);
                    return;
                }
                pipe(remote, client, "ple-pass-up");
                copy(client, remote);
            }
        }, "ple-pass-down");
        t.setDaemon(true);
        t.start();
    }

    private static void pipe(final Socket from, final Socket to, String name) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                copy(from, to);
            }
        }, name);
        t.setDaemon(true);
        t.start();
    }

    /** Copies until EOF or error, then closes both sockets (TLS and HTTP clients do not rely on half-close). */
    private static void copy(Socket from, Socket to) {
        byte[] buf = new byte[16384];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
            // the connection ended; close both sides below
        } finally {
            closeQuietly(from);
            closeQuietly(to);
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }

    private static void closeQuietly(ServerSocket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
