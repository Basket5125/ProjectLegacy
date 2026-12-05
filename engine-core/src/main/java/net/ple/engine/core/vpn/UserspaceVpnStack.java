package net.ple.engine.core.vpn;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.ple.engine.core.spi.EngineLog;

/**
 * Pure-Java {@link VpnStack} (ADR-0014): fake DNS for intercepted hosts, DNS forwarding for everything else, and a
 * userspace TCP endpoint for connections to pool addresses on ports 443/80, relayed to the engine.
 *
 * <p>Host identification for clients without SNI: a pool address {@code 10.112.a.b} is relayed to the loopback
 * mirror {@code 127.80.a.b} on the engine's port, so the engine's existing per-host loopback listeners and its
 * {@code HostAddressMap} identify the host exactly as in root mode (ADR-0014 addendum). The Android side assigns pool
 * addresses with the same last two octets as the engine's loopback addresses. If the mirror is unreachable (or
 * disabled with {@link #setLoopbackMirror}, e.g. on a desktop JVM where only 127.0.0.1 exists), the configured
 * target address is used instead.
 */
public final class UserspaceVpnStack implements VpnStack {

    /** Maximum concurrent TCP flows; further SYNs are reset. */
    static final int MAX_FLOWS = 256;
    static final int DNS_TIMEOUT_MS = 2000;
    private static final int MAX_PACKET = 65535;

    private final InputStream tunIn;
    private final OutputStream tunOut;
    private final SocketProtector protector;
    private final EngineLog log;

    private final Map<String, TcpFlow> flows = new ConcurrentHashMap<String, TcpFlow>();
    private volatile Snapshot snapshot;
    private volatile boolean running;
    private volatile boolean loopbackMirror = true;
    private Thread reader;
    private ScheduledExecutorService timer;
    private ExecutorService dnsPool;
    private ExecutorService flowThreads;

    private final AtomicLong packetsIn = new AtomicLong();
    private final AtomicLong packetsOut = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong dnsAnswered = new AtomicLong();
    private final AtomicLong dnsForwarded = new AtomicLong();
    private final AtomicLong dnsFailed = new AtomicLong();
    private final AtomicLong flowsTotal = new AtomicLong();

    /**
     * @param tunIn  one IPv4 packet per {@code read(byte[], int, int)} call (Android TUN semantics)
     * @param tunOut each packet is written with a single {@code write(byte[], int, int)} call
     */
    public UserspaceVpnStack(InputStream tunIn, OutputStream tunOut, SocketProtector protector, EngineLog log) {
        this.tunIn = tunIn;
        this.tunOut = tunOut;
        this.protector = protector;
        this.log = log;
    }

    /** Enables (default) or disables relaying pool addresses to their 127.80.a.b loopback mirror. */
    public void setLoopbackMirror(boolean enabled) {
        loopbackMirror = enabled;
    }

    @Override
    public synchronized void start(VpnConfig config) {
        if (running) {
            throw new IllegalStateException("already started");
        }
        update(config);
        running = true;
        timer = Executors.newSingleThreadScheduledExecutor(daemon("ple-vpn-timer"));
        timer.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                long now = System.nanoTime() / 1000000L;
                for (TcpFlow f : flows.values()) {
                    f.tick(now);
                }
            }
        }, 100, 100, TimeUnit.MILLISECONDS);
        dnsPool = new ThreadPoolExecutor(1, 4, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(64),
                daemon("ple-vpn-dns"), new ThreadPoolExecutor.DiscardPolicy());
        flowThreads = Executors.newCachedThreadPool(daemon("ple-vpn-tcp"));
        reader = new Thread(new Runnable() {
            @Override
            public void run() {
                readLoop();
            }
        }, "ple-vpn-reader");
        reader.setDaemon(true);
        reader.start();
        log.log(EngineLog.Level.INFO, "vpn", "userspace stack started", null);
    }

    @Override
    public void update(VpnConfig config) {
        snapshot = new Snapshot(config);
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (reader != null) {
            reader.interrupt();
        }
        for (TcpFlow f : flows.values()) {
            synchronized (f) {
                f.abort(false);
            }
        }
        flows.clear();
        timer.shutdownNow();
        dnsPool.shutdownNow();
        flowThreads.shutdownNow();
        log.log(EngineLog.Level.INFO, "vpn", "userspace stack stopped (" + stats() + ")", null);
    }

    @Override
    public String hostFor(InetAddress poolAddress) {
        Snapshot s = snapshot;
        return s == null ? null : s.reverse.get(poolAddress.getHostAddress());
    }

    @Override
    public String stats() {
        int open = 0;
        for (TcpFlow f : flows.values()) {
            if (f.isOpen()) {
                open++;
            }
        }
        return "packets in " + packetsIn.get() + " out " + packetsOut.get() + ", dropped " + dropped.get()
                + "; tcp open " + open + " (total " + flowsTotal.get() + "); dns answered " + dnsAnswered.get()
                + ", forwarded " + dnsForwarded.get() + ", failed " + dnsFailed.get();
    }

    // ---- packet I/O -----------------------------------------------------------------------------------------

    private void readLoop() {
        byte[] buf = new byte[MAX_PACKET];
        while (running) {
            int n;
            try {
                n = tunIn.read(buf, 0, buf.length);
            } catch (InterruptedIOException e) {
                break;
            } catch (IOException e) {
                if (running) {
                    log.log(EngineLog.Level.WARN, "vpn", "TUN read failed; stack stopping", e);
                }
                break;
            }
            if (n < 0) {
                break;
            }
            if (n == 0) {
                continue;
            }
            packetsIn.incrementAndGet();
            try {
                handle(buf, n);
            } catch (RuntimeException e) {
                dropped.incrementAndGet();
                log.log(EngineLog.Level.WARN, "vpn", "packet handling failed", e);
            }
        }
    }

    void send(byte[] packet) {
        try {
            synchronized (tunOut) {
                tunOut.write(packet, 0, packet.length);
            }
            packetsOut.incrementAndGet();
        } catch (IOException e) {
            if (running) {
                log.log(EngineLog.Level.WARN, "vpn", "TUN write failed", e);
            }
        }
    }

    private void handle(byte[] buf, int n) {
        Packets.Ip ip = Packets.Ip.parse(buf, n);
        if (ip == null || !Packets.transportChecksumOk(ip)) {
            dropped.incrementAndGet();
            return;
        }
        Snapshot s = snapshot;
        if (ip.protocol == Packets.PROTO_UDP) {
            if (ip.payloadLen >= Packets.UDP_HEADER && Packets.u16(buf, ip.payloadOff + 2) == 53
                    && java.util.Arrays.equals(ip.dst, s.dns)) {
                handleDns(ip, s);
                return;
            }
        } else if (ip.protocol == Packets.PROTO_TCP && ip.payloadLen >= Packets.TCP_HEADER) {
            handleTcp(ip, s);
            return;
        }
        dropped.incrementAndGet();
    }

    // ---- DNS ------------------------------------------------------------------------------------------------

    private void handleDns(Packets.Ip ip, Snapshot s) {
        final byte[] b = ip.buf;
        int u = ip.payloadOff;
        final int appPort = Packets.u16(b, u);
        int udpLen = Math.min(Packets.u16(b, u + 4), ip.payloadLen);
        final int off = u + Packets.UDP_HEADER;
        final int len = udpLen - Packets.UDP_HEADER;
        if (len <= 0) {
            dropped.incrementAndGet();
            return;
        }
        final byte[] appIp = ip.src.clone();
        DnsResponder.Query q = DnsResponder.parse(b, off, len);
        if (q != null && q.qclass == DnsResponder.CLASS_IN) {
            byte[] pool = s.lookup(q.name);
            if (pool != null) {
                byte[] answer = DnsResponder.answer(b, off, q, q.type == DnsResponder.TYPE_A ? pool : null,
                        DnsResponder.RCODE_OK);
                send(Packets.udp(s.dns, appIp, 53, appPort, answer, 0, answer.length));
                dnsAnswered.incrementAndGet();
                return;
            }
        }
        final byte[] query = new byte[len];
        System.arraycopy(b, off, query, 0, len);
        final DnsResponder.Query parsed = q;
        final Snapshot snap = s;
        try {
            dnsPool.execute(new Runnable() {
                @Override
                public void run() {
                    forwardDns(snap, appIp, appPort, query, parsed);
                }
            });
        } catch (RejectedExecutionException e) {
            dnsFailed.incrementAndGet();
        }
    }

    private void forwardDns(Snapshot s, byte[] appIp, int appPort, byte[] query, DnsResponder.Query q) {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            protector.protect(socket);
            socket.setSoTimeout(DNS_TIMEOUT_MS);
            byte[] rbuf = new byte[4096];
            for (InetSocketAddress server : s.config.upstreamDns) {
                socket.send(new DatagramPacket(query, query.length, server));
                long deadline = System.nanoTime() / 1000000L + DNS_TIMEOUT_MS;
                while (System.nanoTime() / 1000000L < deadline) {
                    DatagramPacket p = new DatagramPacket(rbuf, rbuf.length);
                    try {
                        socket.receive(p);
                    } catch (SocketTimeoutException e) {
                        break;
                    }
                    if (p.getLength() >= 12 && p.getPort() == server.getPort()
                            && p.getAddress().equals(server.getAddress()) && rbuf[0] == query[0]
                            && rbuf[1] == query[1]) {
                        send(Packets.udp(s.dns, appIp, 53, appPort, rbuf, 0, p.getLength()));
                        dnsForwarded.incrementAndGet();
                        return;
                    }
                }
            }
        } catch (IOException e) {
            log.log(EngineLog.Level.WARN, "vpn", "DNS forward failed", e);
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
        dnsFailed.incrementAndGet();
        if (q != null) {
            byte[] fail = DnsResponder.answer(query, 0, q, null, DnsResponder.RCODE_SERVFAIL);
            send(Packets.udp(s.dns, appIp, 53, appPort, fail, 0, fail.length));
        }
    }

    // ---- TCP ------------------------------------------------------------------------------------------------

    private void handleTcp(Packets.Ip ip, Snapshot s) {
        byte[] b = ip.buf;
        int t = ip.payloadOff;
        int srcPort = Packets.u16(b, t);
        int dstPort = Packets.u16(b, t + 2);
        long seq = Packets.u32(b, t + 4);
        long ack = Packets.u32(b, t + 8);
        int hdr = (Packets.u8(b, t + 12) >>> 4) * 4;
        int flags = Packets.u8(b, t + 13);
        int window = Packets.u16(b, t + 14);
        if (hdr < Packets.TCP_HEADER || hdr > ip.payloadLen) {
            dropped.incrementAndGet();
            return;
        }
        int dataOff = t + hdr;
        int len = ip.payloadLen - hdr;
        String key = Packets.ip(ip.src) + ":" + srcPort + ">" + Packets.ip(ip.dst) + ":" + dstPort;
        TcpFlow flow = flows.get(key);
        if (flow != null) {
            flow.onSegment(seq, ack, flags, window, b, dataOff, len);
            return;
        }
        boolean syn = (flags & (Packets.SYN | Packets.ACK | Packets.RST)) == Packets.SYN;
        String dst = Packets.ip(ip.dst);
        if (syn && s.reverse.containsKey(dst) && (dstPort == 443 || dstPort == 80) && flows.size() < MAX_FLOWS) {
            TcpFlow f = new TcpFlow(this, log, key, ip.src.clone(), srcPort, ip.dst.clone(), dstPort);
            flows.put(key, f);
            flowsTotal.incrementAndGet();
            InetSocketAddress target = dstPort == 443 ? s.config.tlsTarget : s.config.httpTarget;
            InetSocketAddress mirror = loopbackMirror ? mirror(ip.dst, target.getPort()) : null;
            f.onSyn(seq, Packets.mssOption(b, t, hdr), window, mirror != null ? mirror : target, target);
            return;
        }
        if ((flags & Packets.RST) != 0) {
            return;
        }
        // No such connection (or not ours): reset it, RFC 793 §3.4.
        if ((flags & Packets.ACK) != 0) {
            send(Packets.tcp(ip.dst, ip.src, dstPort, srcPort, ack, 0, Packets.RST, 0, 0, null, 0, 0));
        } else {
            int segLen = len + ((flags & Packets.SYN) != 0 ? 1 : 0) + ((flags & Packets.FIN) != 0 ? 1 : 0);
            send(Packets.tcp(ip.dst, ip.src, dstPort, srcPort, 0, Packets.seqAdd(seq, segLen),
                    Packets.RST | Packets.ACK, 0, 0, null, 0, 0));
        }
    }

    /** 10.112.a.b → 127.80.a.b:port. */
    private static InetSocketAddress mirror(byte[] pool, int port) {
        try {
            return new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 80, pool[2], pool[3]}), port);
        } catch (UnknownHostException e) {
            return null; // cannot happen for a 4-byte address
        }
    }

    void remove(TcpFlow f) {
        flows.remove(f.key);
    }

    void execute(Runnable r) {
        try {
            flowThreads.execute(r);
        } catch (RejectedExecutionException e) {
            // stopping
        }
    }

    void protect(Socket s) {
        protector.protect(s);
    }

    private static ThreadFactory daemon(final String name) {
        final AtomicInteger n = new AtomicInteger();
        return new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }

    /** Immutable lookup tables derived from one {@link VpnConfig}. */
    private static final class Snapshot {
        final VpnConfig config;
        final byte[] dns;
        final Map<String, byte[]> exact = new HashMap<String, byte[]>();
        final Map<String, byte[]> wildcard = new HashMap<String, byte[]>();
        /** Pool address (dotted) → host; wildcard hosts as {@code *.suffix}. */
        final Map<String, String> reverse = new HashMap<String, String>();

        Snapshot(VpnConfig c) {
            config = c;
            dns = c.dnsAddress.getAddress();
            for (Map.Entry<String, InetAddress> e : c.hosts.entrySet()) {
                String host = e.getKey().toLowerCase(java.util.Locale.US);
                exact.put(host, e.getValue().getAddress());
                reverse.put(e.getValue().getHostAddress(), host);
            }
            for (Map.Entry<String, InetAddress> e : c.wildcardSuffixes.entrySet()) {
                String suffix = e.getKey().toLowerCase(java.util.Locale.US);
                wildcard.put(suffix, e.getValue().getAddress());
                if (!reverse.containsKey(e.getValue().getHostAddress())) {
                    reverse.put(e.getValue().getHostAddress(), "*." + suffix);
                }
            }
        }

        /** Pool address for a queried name: exact match, else the longest matching wildcard suffix. */
        byte[] lookup(String name) {
            String n = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
            byte[] a = exact.get(n);
            if (a != null) {
                return a;
            }
            byte[] best = null;
            int bestLen = -1;
            for (Map.Entry<String, byte[]> e : wildcard.entrySet()) {
                String suffix = e.getKey();
                if (n.endsWith("." + suffix) && suffix.length() > bestLen) {
                    best = e.getValue();
                    bestLen = suffix.length();
                }
            }
            return best;
        }
    }
}
