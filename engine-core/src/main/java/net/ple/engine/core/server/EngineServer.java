package net.ple.engine.core.server;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.http.HttpLimits;
import net.ple.engine.core.spi.CertificateSource;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.spi.HostAddressMap;
import net.ple.engine.core.tls.ClientHello;
import net.ple.engine.core.tls.ClientHelloParser;
import net.ple.engine.core.tls.SslEngineChannel;
import net.ple.engine.core.tls.TlsContexts;

/**
 * The local interception server (prompt §5.2–§5.3, ADR-0011). Listens only on loopback addresses — binding
 * anything else throws. Each accepted connection runs on a bounded pool (default 8 threads, queue 32; beyond that
 * the connection is closed and logged). TLS connections: the ClientHello is peeked to read SNI; without SNI the
 * host comes from the {@link HostAddressMap} by local address; then the per-host certificate is used for the
 * handshake and HTTP/1.1 is served over the decrypted stream.
 */
public final class EngineServer {

    /** Configuration builder. */
    public static final class Builder {
        private final List<InetSocketAddress> tls = new ArrayList<InetSocketAddress>();
        private final List<InetSocketAddress> http = new ArrayList<InetSocketAddress>();
        private CertificateSource certificates;
        private HostAddressMap hostMap;
        private RequestDispatcher dispatcher;
        private RawStreamDispatcher rawStreams;
        private EngineLog log;
        private HttpLimits limits = HttpLimits.DEFAULT;
        private int workers = 8;
        private int queue = 32;
        private int handshakeTimeoutMs = 15000;
        private int idleTimeoutMs = 30000;

        public Builder tlsEndpoint(InetSocketAddress address) {
            tls.add(address);
            return this;
        }

        public Builder httpEndpoint(InetSocketAddress address) {
            http.add(address);
            return this;
        }

        public Builder certificates(CertificateSource c) {
            this.certificates = c;
            return this;
        }

        public Builder hostMap(HostAddressMap m) {
            this.hostMap = m;
            return this;
        }

        public Builder dispatcher(RequestDispatcher d) {
            this.dispatcher = d;
            return this;
        }

        /** Optional: where non-TLS connections on the TLS port go (ADR-0018). */
        public Builder rawStreams(RawStreamDispatcher d) {
            this.rawStreams = d;
            return this;
        }

        public Builder log(EngineLog l) {
            this.log = l;
            return this;
        }

        public Builder limits(HttpLimits l) {
            this.limits = l;
            return this;
        }

        public Builder workers(int threads, int queueSize) {
            this.workers = threads;
            this.queue = queueSize;
            return this;
        }

        public Builder timeouts(int handshakeMs, int idleMs) {
            this.handshakeTimeoutMs = handshakeMs;
            this.idleTimeoutMs = idleMs;
            return this;
        }

        /** @throws IllegalArgumentException for missing parts or a non-loopback endpoint */
        public EngineServer build() {
            if (dispatcher == null || log == null || (tls.isEmpty() && http.isEmpty())) {
                throw new IllegalArgumentException("dispatcher, log and at least one endpoint are required");
            }
            if (!tls.isEmpty() && certificates == null) {
                throw new IllegalArgumentException("TLS endpoints need a CertificateSource");
            }
            if (workers < 1 || queue < 0 || handshakeTimeoutMs < 1 || idleTimeoutMs < 1) {
                throw new IllegalArgumentException("Invalid pool or timeout configuration");
            }
            for (InetSocketAddress a : tls) {
                requireLoopback(a);
            }
            for (InetSocketAddress a : http) {
                requireLoopback(a);
            }
            return new EngineServer(this);
        }
    }

    private static final long BIND_WAIT_MS = 3000;

    private final Builder cfg;
    private final TlsContexts contexts;
    private final List<ServerSocket> listeners = new ArrayList<ServerSocket>();
    private final Set<Socket> active = Collections.synchronizedSet(new HashSet<Socket>());
    private ThreadPoolExecutor pool;
    private volatile boolean running;

    private EngineServer(Builder cfg) {
        this.cfg = cfg;
        this.contexts = cfg.certificates != null ? new TlsContexts(cfg.certificates) : null;
    }

    /** Prompt §5.2: never bind to anything but 127.0.0.0/8 (or ::1). */
    static void requireLoopback(InetSocketAddress a) {
        InetAddress addr = a.getAddress();
        if (addr == null || !addr.isLoopbackAddress()) {
            throw new IllegalArgumentException("Engine endpoints must be loopback addresses, got " + a);
        }
    }

    /** Binds all endpoints and starts accepting. */
    public synchronized void start() throws IOException {
        if (running) {
            throw new IllegalStateException("Already running");
        }
        final AtomicInteger n = new AtomicInteger();
        pool = new ThreadPoolExecutor(cfg.workers, cfg.workers, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(Math.max(1, cfg.queue)), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ple-conn-" + n.incrementAndGet());
                        t.setDaemon(true);
                        return t;
                    }
                });
        pool.allowCoreThreadTimeOut(true);
        running = true;
        try {
            for (InetSocketAddress a : cfg.tls) {
                listen(a, true);
            }
            for (InetSocketAddress a : cfg.http) {
                listen(a, false);
            }
        } catch (IOException e) {
            stop();
            throw e;
        }
    }

    /**
     * A server that was stopped just before may hold its port a moment longer, until its thread leaves accept(). Without
     * waiting, updating a tweak could leave PLE with no server at all.
     */
    static ServerSocket bind(InetSocketAddress address) throws IOException {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BIND_WAIT_MS);
        while (true) {
            ServerSocket ss = new ServerSocket();
            try {
                ss.setReuseAddress(true);
                ss.bind(address, 50);
                return ss;
            } catch (BindException e) {
                closeQuietly(ss);
                if (System.nanoTime() - end > 0) {
                    throw e;
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("interrupted while waiting for " + address);
            }
        }
    }

    private void listen(InetSocketAddress address, final boolean tls) throws IOException {
        final ServerSocket ss = bind(address);
        requireLoopback((InetSocketAddress) ss.getLocalSocketAddress());
        listeners.add(ss);
        Thread acceptor = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop(ss, tls);
            }
        }, "ple-accept-" + ss.getLocalPort());
        acceptor.setDaemon(true);
        acceptor.start();
        cfg.log.log(EngineLog.Level.INFO, "engine", "Listening on " + ss.getLocalSocketAddress()
                + (tls ? " (TLS)" : " (HTTP)"), null);
    }

    private void acceptLoop(ServerSocket ss, final boolean tls) {
        while (running) {
            final Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                if (running) {
                    cfg.log.log(EngineLog.Level.ERROR, "engine", "accept failed on " + ss.getLocalSocketAddress(), e);
                }
                return;
            }
            try {
                pool.execute(new Runnable() {
                    @Override
                    public void run() {
                        handleConnection(s, tls);
                    }
                });
            } catch (RejectedExecutionException e) {
                cfg.log.log(EngineLog.Level.WARN, "engine", "Connection limit reached; closing "
                        + s.getRemoteSocketAddress(), null);
                closeQuietly(s);
            }
        }
    }

    /** Local ports actually bound, TLS endpoints first, in configuration order. */
    public synchronized List<Integer> boundPorts() {
        List<Integer> ports = new ArrayList<Integer>();
        for (ServerSocket ss : listeners) {
            ports.add(ss.getLocalPort());
        }
        return ports;
    }

    public boolean isRunning() {
        return running;
    }

    /** Drops cached per-host TLS contexts (call after the CA was regenerated). */
    public void clearTlsCache() {
        if (contexts != null) {
            contexts.clear();
        }
    }

    /** Stops listening and closes active connections. Idempotent. */
    public synchronized void stop() {
        running = false;
        for (ServerSocket ss : listeners) {
            closeQuietly(ss);
        }
        listeners.clear();
        synchronized (active) {
            for (Socket s : active) {
                closeQuietly(s);
            }
            active.clear();
        }
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    private void handleConnection(Socket socket, boolean tls) {
        active.add(socket);
        try {
            socket.setTcpNoDelay(true);
            if (tls) {
                serveTls(socket);
            } else {
                socket.setSoTimeout(cfg.idleTimeoutMs);
                new HttpConnection(null, "http", socket.getLocalAddress(), cfg.hostMap, cfg.dispatcher, cfg.limits,
                        cfg.log, this).serve(socket.getInputStream(), socket.getOutputStream());
            }
        } catch (SocketTimeoutException e) {
            cfg.log.log(EngineLog.Level.DEBUG, "engine", "Connection timed out: " + socket.getRemoteSocketAddress(),
                    null);
        } catch (SocketException e) {
            // Peer reset or server stopping: normal end of a connection.
        } catch (IOException e) {
            cfg.log.log(EngineLog.Level.DEBUG, "engine", "Connection ended: " + e, null);
        } catch (RuntimeException e) {
            cfg.log.log(EngineLog.Level.ERROR, "engine", "Unexpected connection failure", e);
        } finally {
            active.remove(socket);
            closeQuietly(socket);
        }
    }

    private void serveTls(Socket socket) throws IOException {
        socket.setSoTimeout(cfg.handshakeTimeoutMs);
        InputStream raw = socket.getInputStream();
        OutputStream rawOut = socket.getOutputStream();
        int max = ClientHelloParser.maxRawBytes();
        byte[] buf = new byte[4096];
        int len = 0;
        ClientHello hello;
        while (true) {
            hello = ClientHelloParser.parse(buf, 0, len);
            if (hello.status() != ClientHello.Status.NEED_MORE) {
                break;
            }
            if (len == buf.length) {
                if (buf.length >= max) {
                    cfg.log.log(EngineLog.Level.WARN, "engine", "ClientHello too large; closing", null);
                    return;
                }
                byte[] bigger = new byte[Math.min(max, buf.length * 2)];
                System.arraycopy(buf, 0, bigger, 0, len);
                buf = bigger;
            }
            int n = raw.read(buf, len, buf.length - len);
            if (n < 0) {
                return;
            }
            len += n;
        }
        InetAddress local = socket.getLocalAddress();
        String host;
        switch (hello.status()) {
            case CLIENT_HELLO:
                host = hello.serverName();
                if (host == null && cfg.hostMap != null) {
                    host = cfg.hostMap.hostFor(local);
                }
                break;
            case SSLV2_HELLO:
                host = cfg.hostMap != null ? cfg.hostMap.hostFor(local) : null;
                break;
            default:
                String rawHost = cfg.hostMap != null ? cfg.hostMap.hostFor(local) : null;
                if (cfg.rawStreams != null && rawHost != null) {
                    socket.setSoTimeout(0);
                    InputStream rawIn = new SequenceInputStream(new ByteArrayInputStream(buf, 0, len), raw);
                    if (cfg.rawStreams.serve(rawHost, rawIn, rawOut)) {
                        return;
                    }
                }
                cfg.log.log(EngineLog.Level.WARN, "engine", "Not a TLS ClientHello on TLS port from "
                        + socket.getRemoteSocketAddress() + ": " + hello.problem(), null);
                return;
        }
        if (host == null) {
            cfg.log.log(EngineLog.Level.WARN, "engine", "No SNI and no host mapped to " + local.getHostAddress()
                    + "; closing", null);
            return;
        }
        SSLEngine engine;
        try {
            engine = contexts.newServerEngine(host);
        } catch (Exception e) {
            cfg.log.log(EngineLog.Level.ERROR, "engine", "No certificate for " + host, e);
            return;
        }
        InputStream netIn = new SequenceInputStream(new ByteArrayInputStream(buf, 0, len), raw);
        SslEngineChannel channel = new SslEngineChannel(engine, netIn, rawOut);
        try {
            channel.handshake();
        } catch (SSLException e) {
            cfg.log.log(EngineLog.Level.WARN, "engine", "TLS handshake for " + host + " failed (does the app trust "
                    + "the PLE CA?): " + e.getMessage(), null);
            return;
        }
        socket.setSoTimeout(cfg.idleTimeoutMs);
        try {
            new HttpConnection(host, "https", local, cfg.hostMap, cfg.dispatcher, cfg.limits, cfg.log, this)
                    .serve(channel.input(), channel.output());
        } finally {
            channel.close();
        }
    }

    // Separate overloads: Socket/ServerSocket only implement Closeable since API 19 (ADR-0003).
    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Best-effort close.
        }
    }

    private static void closeQuietly(ServerSocket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // Best-effort close.
        }
    }
}
