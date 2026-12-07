package net.ple.engine.core.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.tls.ClientHello;
import net.ple.engine.core.tls.ClientHelloParser;
import net.ple.engine.core.tls.SslEngineChannel;
import net.ple.engine.core.tls.TlsContexts;

/**
 * System-wide TLS upgrade (ADR-0016, "TLSFix"). Every outgoing port-443 connection no tweak handles lands here.
 * For a ClientHello with SNI the server first opens a fresh, strictly verified modern TLS connection to the real
 * host ({@link Upstream}); only if that succeeds does it complete the client's handshake with a PLE leaf for the
 * host and relay the decrypted bytes both ways. A failed upstream verification is never downgraded: the client
 * connection is closed and the host + reason logged. Hosts that an enabled tweak intercepts go, byte for byte, to
 * that tweak's listener. Clients without SNI and non-TLS traffic are passed through unchanged to their original
 * destination, if it can be found ({@link OriginalDestination}), else closed. Only host names and results are
 * logged — never bodies.
 */
public final class TlsFixServer {

    /** Opens verified modern TLS connections upstream. */
    public interface Upstream {
        /**
         * @return a connected socket whose TLS 1.2+ handshake succeeded and whose certificate chain and host name
         *     were verified against the bundled CA set
         * @throws IOException on any failure, verification included
         */
        Socket connectVerified(String host, int port) throws IOException;
    }

    /** Finds where a redirected connection was originally going (e.g. from conntrack). */
    public interface OriginalDestination {
        /** @return the original address, or null if unknown */
        InetSocketAddress lookup(Socket accepted);
    }

    /** Hosts claimed by enabled tweaks: host to the engine's TLS endpoint for it. */
    public interface TweakHosts {
        /** @return the local endpoint serving {@code host}, or null if no tweak intercepts it */
        InetSocketAddress endpointFor(String host);
    }

    private static final int HANDSHAKE_TIMEOUT_MS = 15000;
    private static final int IDLE_MS = 5 * 60 * 1000;
    private static final int POLL_MS = 30000;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final long STACK = 128 * 1024;

    private final InetSocketAddress address;
    private final TlsContexts contexts;
    private final Upstream upstream;
    private final OriginalDestination originalDestination;
    private final TweakHosts tweakHosts;
    private final EngineLog log;
    private final Semaphore slots;
    private final Set<Socket> active = Collections.synchronizedSet(new HashSet<Socket>());
    private final AtomicInteger names = new AtomicInteger();
    private ServerSocket listener;
    private volatile boolean running;

    /**
     * @param maxConnections concurrent client connections (each uses two threads); beyond that new ones are closed
     */
    public TlsFixServer(InetSocketAddress address, CertificateSource certificates, Upstream upstream,
            OriginalDestination originalDestination, TweakHosts tweakHosts, EngineLog log, int maxConnections) {
        EngineServer.requireLoopback(address);
        this.address = address;
        this.contexts = new TlsContexts(certificates);
        this.upstream = upstream;
        this.originalDestination = originalDestination;
        this.tweakHosts = tweakHosts;
        this.log = log;
        this.slots = new Semaphore(maxConnections);
    }

    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        final ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(address, 50);
        listener = ss;
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop(ss);
            }
        }, "ple-tlsfix-accept");
        t.setDaemon(true);
        t.start();
        log.log(EngineLog.Level.INFO, "tlsfix", "Listening on " + ss.getLocalSocketAddress(), null);
    }

    public boolean isRunning() {
        return running;
    }

    public synchronized void stop() {
        running = false;
        if (listener != null) {
            close(listener);
            listener = null;
        }
        synchronized (active) {
            for (Socket s : active) {
                close(s);
            }
            active.clear();
        }
    }

    /** Drops cached leaf contexts (after the CA changed). */
    public void clearTlsCache() {
        contexts.clear();
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            final Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                if (running) {
                    log.log(EngineLog.Level.ERROR, "tlsfix", "accept failed", e);
                }
                return;
            }
            if (!slots.tryAcquire()) {
                log.log(EngineLog.Level.WARN, "tlsfix", "Connection limit reached; closing a new connection", null);
                close(s);
                continue;
            }
            spawn("ple-tlsfix-" + names.incrementAndGet(), new Runnable() {
                @Override
                public void run() {
                    active.add(s);
                    try {
                        handle(s);
                    } catch (IOException e) {
                        // Peer reset, timeout or server stopping: normal end of a connection.
                    } catch (RuntimeException e) {
                        log.log(EngineLog.Level.ERROR, "tlsfix", "Unexpected connection failure", e);
                    } finally {
                        active.remove(s);
                        close(s);
                        slots.release();
                    }
                }
            });
        }
    }

    private void handle(Socket client) throws IOException {
        client.setTcpNoDelay(true);
        client.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
        InputStream in = client.getInputStream();
        byte[] buf = new byte[4096];
        int len = 0;
        int max = ClientHelloParser.maxRawBytes();
        ClientHello hello;
        while (true) {
            hello = ClientHelloParser.parse(buf, 0, len);
            if (hello.status() != ClientHello.Status.NEED_MORE) {
                break;
            }
            if (len == buf.length) {
                if (buf.length >= max) {
                    break;
                }
                byte[] bigger = new byte[Math.min(max, buf.length * 2)];
                System.arraycopy(buf, 0, bigger, 0, len);
                buf = bigger;
            }
            int n = in.read(buf, len, buf.length - len);
            if (n < 0) {
                return;
            }
            len += n;
        }
        String host = hello.status() == ClientHello.Status.CLIENT_HELLO ? hello.serverName() : null;
        if (host == null) {
            passThrough(client, buf, len, hello.status() == ClientHello.Status.CLIENT_HELLO ? "no SNI" : "not TLS");
            return;
        }
        InetSocketAddress tweak = tweakHosts.endpointFor(host);
        if (tweak != null) {
            relayRaw(client, buf, len, new InetSocketAddress(tweak.getAddress(), tweak.getPort()), host + " (tweak)");
            return;
        }
        upgrade(client, host, buf, len);
    }

    private void upgrade(Socket client, String host, byte[] hello, int len) throws IOException {
        Socket up;
        try {
            up = upstream.connectVerified(host, 443);
        } catch (IOException e) {
            log.log(EngineLog.Level.WARN, "tlsfix", host + ": upstream refused, client closed (" + e.getMessage()
                    + ")", null);
            return;
        }
        try {
            SSLEngine engine;
            try {
                engine = contexts.newServerEngine(host);
            } catch (Exception e) {
                log.log(EngineLog.Level.ERROR, "tlsfix", host + ": no certificate", e);
                return;
            }
            InputStream netIn = new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(hello, 0, len),
                    client.getInputStream());
            final SslEngineChannel channel = new SslEngineChannel(engine, netIn, client.getOutputStream());
            try {
                channel.handshake();
            } catch (SSLException e) {
                log.log(EngineLog.Level.WARN, "tlsfix", host + ": app refused the PLE certificate (own trust store "
                        + "or pinning?): " + e.getMessage(), null);
                return;
            }
            log.log(EngineLog.Level.DEBUG, "tlsfix", host + ": upgraded (" + protocolOf(up) + ")", null);
            pump(client, up, channel.input(), up.getOutputStream(), up.getInputStream(), channel.output());
            channel.close();
        } finally {
            close(up);
        }
    }

    private void passThrough(Socket client, byte[] head, int len, String why) throws IOException {
        InetSocketAddress dst = originalDestination != null ? originalDestination.lookup(client) : null;
        if (dst == null || dst.getAddress() == null || dst.getAddress().isLoopbackAddress()) {
            log.log(EngineLog.Level.WARN, "tlsfix", "Connection with " + why + " and unknown destination; closed",
                    null);
            return;
        }
        relayRaw(client, head, len, dst, dst.getAddress().getHostAddress() + " (" + why + ", passed through)");
    }

    private void relayRaw(Socket client, byte[] head, int len, InetSocketAddress dst, String what)
            throws IOException {
        Socket up = new Socket();
        try {
            up.connect(dst, CONNECT_TIMEOUT_MS);
            up.setTcpNoDelay(true);
            OutputStream upOut = up.getOutputStream();
            upOut.write(head, 0, len);
            upOut.flush();
            log.log(EngineLog.Level.DEBUG, "tlsfix", what, null);
            pump(client, up, client.getInputStream(), upOut, up.getInputStream(), client.getOutputStream());
        } finally {
            close(up);
        }
    }

    /**
     * Copies a→b on this thread and c→d on a second one until either side ends. Read timeouts only end the
     * connection after {@link #IDLE_MS} without traffic in either direction.
     */
    private void pump(final Socket client, final Socket up, InputStream a, OutputStream b, final InputStream c,
            final OutputStream d) throws IOException {
        client.setSoTimeout(POLL_MS);
        up.setSoTimeout(POLL_MS);
        final long[] last = {System.currentTimeMillis()};
        Thread back = spawn(Thread.currentThread().getName() + "-down", new Runnable() {
            @Override
            public void run() {
                try {
                    copy(c, d, last);
                } catch (IOException ignored) {
                    // Ends the connection below.
                } finally {
                    close(client);
                    close(up);
                }
            }
        });
        try {
            copy(a, b, last);
        } finally {
            if (up instanceof javax.net.ssl.SSLSocket) {
                // The app closed its TLS session: nothing more will be read from upstream.
                close(client);
                close(up);
            } else {
                shutdownOutput(up); // raw pass-through: keep TCP half-close semantics
            }
            try {
                back.join(IDLE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void copy(InputStream in, OutputStream out, long[] last) throws IOException {
        byte[] buf = new byte[8192];
        while (running) {
            int n;
            try {
                n = in.read(buf);
            } catch (SocketTimeoutException e) {
                synchronized (last) {
                    if (System.currentTimeMillis() - last[0] < IDLE_MS) {
                        continue;
                    }
                }
                return;
            }
            if (n < 0) {
                return;
            }
            out.write(buf, 0, n);
            out.flush();
            synchronized (last) {
                last[0] = System.currentTimeMillis();
            }
        }
    }

    private static String protocolOf(Socket s) {
        return s instanceof javax.net.ssl.SSLSocket ? ((javax.net.ssl.SSLSocket) s).getSession().getProtocol()
                : "?";
    }

    private static Thread spawn(String name, Runnable r) {
        Thread t = new Thread(null, r, name, STACK);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void shutdownOutput(Socket s) {
        try {
            s.shutdownOutput();
        } catch (IOException ignored) {
            // Best effort.
        }
    }

    private static void close(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Best-effort close.
        }
    }

    private static void close(ServerSocket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Best-effort close.
        }
    }

    /** For tests: the bound port. */
    public synchronized int port() {
        return listener != null ? listener.getLocalPort() : -1;
    }
}
