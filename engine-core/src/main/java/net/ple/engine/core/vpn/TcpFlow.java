package net.ple.engine.core.vpn;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.Iterator;
import java.util.LinkedList;
import net.ple.engine.core.spi.EngineLog;

/**
 * One TCP connection from an app to a pool address, terminated in userspace (ADR-0014). We are the server side:
 * SYN → SYN-ACK, in-order data only (out-of-order segments are dropped and re-ACKed), retransmission of our own
 * segments (RTO with exponential backoff, fast retransmit on three duplicate ACKs, NewReno-style recovery that
 * resends the next hole immediately on each partial ACK), receive-window
 * backpressure towards the app, FIN in both directions (half-close supported), RST on errors, idle timeout.
 *
 * <p>The payload is relayed to the engine's local server over a loopback {@link Socket}: one thread writes app data
 * to it, one thread reads the engine's answer and segments it for the app. All protocol state is guarded by
 * {@code this}.
 */
final class TcpFlow {

    /** Our MSS (fits a 1400-byte path with headers to spare; the TUN MTU is 1500). */
    static final int OUR_MSS = 1360;
    /** Receive buffer towards the engine, advertised as the TCP window (no window scaling). */
    static final int RCV_BUF = 65535;
    /** Cap on our unacknowledged bytes in flight. */
    static final int MAX_INFLIGHT = 65535;

    static final long RTO_INITIAL_MS = 250;
    static final long RTO_MAX_MS = 8000;
    static final int MAX_RETRIES = 10;
    static final long IDLE_TIMEOUT_MS = 5 * 60 * 1000;
    static final long LINGER_MS = 5000;
    static final int CONNECT_TIMEOUT_MS = 10000;

    private static final SecureRandom RANDOM = new SecureRandom();

    enum State { SYN_RCVD, ESTABLISHED, CLOSED }

    /** One segment we sent and may have to retransmit. */
    private static final class Seg {
        final long seq;
        final byte[] data;
        final int flags;
        long sentAt;

        Seg(long seq, byte[] data, int flags) {
            this.seq = seq;
            this.data = data;
            this.flags = flags;
        }

        int seqLen() {
            return data.length + ((flags & Packets.SYN) != 0 ? 1 : 0) + ((flags & Packets.FIN) != 0 ? 1 : 0);
        }
    }

    final String key;
    final byte[] appIp;
    final byte[] poolIp;
    final int appPort;
    final int poolPort;
    private final UserspaceVpnStack stack;
    private final EngineLog log;

    private State state = State.SYN_RCVD;
    private boolean dead;
    private long iss;
    private long sndUna;
    private long sndNxt;
    private long rcvNxt;
    private int sndWnd;
    private int sendMss;
    private final LinkedList<Seg> unacked = new LinkedList<Seg>();
    private long rto = RTO_INITIAL_MS;
    private int retries;
    private int dupAcks;
    private long lastProbe;
    private boolean inRecovery;
    private long recover;

    private final LinkedList<byte[]> inQueue = new LinkedList<byte[]>();
    private int inQueued;
    private boolean appFin;
    private boolean outputShut;
    private int lastAdvertised = RCV_BUF;

    private boolean finQueued;
    private long finSeq;
    private boolean finAcked;

    private Socket socket;
    private long lastActivity;
    private long closedAt;

    TcpFlow(UserspaceVpnStack stack, EngineLog log, String key, byte[] appIp, int appPort, byte[] poolIp,
            int poolPort) {
        this.stack = stack;
        this.log = log;
        this.key = key;
        this.appIp = appIp;
        this.appPort = appPort;
        this.poolIp = poolIp;
        this.poolPort = poolPort;
    }

    /** First SYN from the app: answer SYN-ACK and start connecting to the engine. */
    synchronized void onSyn(long seq, int mss, int window, final InetSocketAddress target,
            final InetSocketAddress fallback) {
        lastActivity = now();
        rcvNxt = Packets.seqAdd(seq, 1);
        iss = RANDOM.nextInt() & 0xffffffffL;
        sndUna = iss;
        sndNxt = Packets.seqAdd(iss, 1);
        sendMss = Math.min(mss > 0 ? mss : 536, OUR_MSS);
        sndWnd = window;
        Seg syn = new Seg(iss, new byte[0], Packets.SYN | Packets.ACK);
        unacked.add(syn);
        transmit(syn);
        stack.execute(new Runnable() {
            @Override
            public void run() {
                writerLoop(target, fallback);
            }
        });
    }

    /** Any later segment of this connection. */
    synchronized void onSegment(long seq, long ack, int flags, int window, byte[] b, int dataOff, int len) {
        lastActivity = now();
        if (dead) {
            return;
        }
        if (state == State.CLOSED) {
            if ((flags & Packets.RST) == 0 && (len > 0 || (flags & Packets.FIN) != 0)) {
                sendAck(); // our ACK of the app's FIN was lost: repeat it while lingering
            }
            return;
        }
        if ((flags & Packets.RST) != 0) {
            abort(false);
            return;
        }
        if ((flags & Packets.SYN) != 0) {
            if (state == State.SYN_RCVD && !unacked.isEmpty()) {
                transmit(unacked.getFirst()); // the app did not get our SYN-ACK
            }
            return;
        }
        if ((flags & Packets.ACK) != 0) {
            onAck(ack, window, len == 0 && (flags & Packets.FIN) == 0);
        }
        boolean fin = (flags & Packets.FIN) != 0;
        if (len > 0 || fin) {
            if (seq == rcvNxt && !appFin) {
                int take = Math.min(len, RCV_BUF - inQueued);
                if (take > 0) {
                    byte[] chunk = new byte[take];
                    System.arraycopy(b, dataOff, chunk, 0, take);
                    inQueue.add(chunk);
                    inQueued += take;
                    rcvNxt = Packets.seqAdd(rcvNxt, take);
                }
                if (fin && take == len) {
                    rcvNxt = Packets.seqAdd(rcvNxt, 1);
                    appFin = true;
                }
                notifyAll();
            }
            sendAck(); // in order: acknowledge; out of order or duplicate: repeat our current ACK
        }
        maybeFinish();
    }

    private void onAck(long a, int window, boolean pureAck) {
        if (Packets.seqLt(sndUna, a) && Packets.seqLe(a, sndNxt)) {
            sndUna = a;
            Iterator<Seg> it = unacked.iterator();
            while (it.hasNext()) {
                Seg s = it.next();
                if (Packets.seqLe(Packets.seqAdd(s.seq, s.seqLen()), a)) {
                    it.remove();
                } else {
                    break;
                }
            }
            retries = 0;
            dupAcks = 0;
            rto = RTO_INITIAL_MS;
            if (state == State.SYN_RCVD && Packets.seqLe(Packets.seqAdd(iss, 1), a)) {
                state = State.ESTABLISHED;
            }
            if (finQueued && Packets.seqLe(Packets.seqAdd(finSeq, 1), a)) {
                finAcked = true;
            }
            if (inRecovery) {
                if (Packets.seqLt(a, recover) && !unacked.isEmpty()) {
                    transmit(unacked.getFirst()); // partial ACK: the next segment was lost too
                } else {
                    inRecovery = false;
                }
            }
            sndWnd = window;
            notifyAll();
        } else if (a == sndUna) {
            sndWnd = window;
            if (pureAck && !unacked.isEmpty() && ++dupAcks == 3) {
                startRecovery(); // fast retransmit
            }
            notifyAll();
        }
    }

    /** Called by the stack's timer about every 100 ms. */
    synchronized void tick(long now) {
        if (dead) {
            return;
        }
        if (state == State.CLOSED) {
            if (now - closedAt >= LINGER_MS) {
                dead = true;
                stack.remove(this);
            }
            return;
        }
        if (now - lastActivity >= IDLE_TIMEOUT_MS) {
            log.log(EngineLog.Level.INFO, "vpn", "tcp " + key + " idle, reset", null);
            abort(true);
            return;
        }
        if (!unacked.isEmpty()) {
            if (now - unacked.getFirst().sentAt >= rto) {
                if (++retries > MAX_RETRIES) {
                    log.log(EngineLog.Level.WARN, "vpn", "tcp " + key + " gave up after " + MAX_RETRIES
                            + " retransmissions", null);
                    abort(true);
                    return;
                }
                startRecovery();
                rto = Math.min(rto * 2, RTO_MAX_MS);
            }
        } else if (state == State.ESTABLISHED && sndWnd == 0 && now - lastProbe >= rto) {
            // Zero-window probe: an old sequence number makes the app answer with its current window.
            lastProbe = now;
            stack.send(Packets.tcp(poolIp, appIp, poolPort, appPort, Packets.seqAdd(sndNxt, -1), rcvNxt,
                    Packets.ACK, advertise(), 0, null, 0, 0));
        }
    }

    /** Resends the first unacknowledged segment and remembers how far recovery must go. */
    private void startRecovery() {
        inRecovery = true;
        recover = sndNxt;
        transmit(unacked.getFirst());
    }

    // ---- engine side ----------------------------------------------------------------------------------------

    /** Connects to the engine, then writes app data to it until the app half-closes. */
    private void writerLoop(InetSocketAddress target, InetSocketAddress fallback) {
        Socket s = connect(target);
        if (s == null && fallback != null && !fallback.equals(target)) {
            s = connect(fallback);
        }
        if (s == null) {
            synchronized (this) {
                log.log(EngineLog.Level.WARN, "vpn", "tcp " + key + ": engine not reachable at " + target, null);
                abort(true);
            }
            return;
        }
        synchronized (this) {
            if (dead) {
                closeQuietly(s);
                return;
            }
            socket = s;
        }
        final Socket sock = s;
        stack.execute(new Runnable() {
            @Override
            public void run() {
                readerLoop(sock);
            }
        });
        try {
            OutputStream out = s.getOutputStream();
            while (true) {
                byte[] chunk;
                synchronized (this) {
                    while (inQueue.isEmpty() && !appFin && !dead) {
                        wait();
                    }
                    if (dead) {
                        return;
                    }
                    if (inQueue.isEmpty()) {
                        break; // the app sent FIN and everything before it is written
                    }
                    chunk = inQueue.removeFirst();
                    inQueued -= chunk.length;
                    if (lastAdvertised < sendMss && advertisedWindow() >= sendMss && state != State.CLOSED) {
                        sendAck(); // window update: the app may be waiting on a closed window
                    }
                }
                out.write(chunk);
            }
            out.flush();
            s.shutdownOutput();
            synchronized (this) {
                outputShut = true;
                maybeFinish();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            synchronized (this) {
                if (!dead) {
                    abort(true);
                }
            }
        }
    }

    private Socket connect(InetSocketAddress target) {
        Socket s = new Socket();
        try {
            stack.protect(s);
            s.connect(target, CONNECT_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            return s;
        } catch (IOException e) {
            closeQuietly(s);
            return null;
        }
    }

    /** Reads the engine's answer and sends it to the app, respecting the app's window. */
    private void readerLoop(Socket s) {
        byte[] buf = new byte[OUR_MSS];
        try {
            InputStream in = s.getInputStream();
            while (true) {
                int allowed;
                synchronized (this) {
                    while (!dead && (allowed = sendAllowance()) <= 0) {
                        wait(200);
                    }
                    if (dead) {
                        return;
                    }
                    allowed = sendAllowance();
                }
                int n = in.read(buf, 0, Math.min(allowed, buf.length));
                synchronized (this) {
                    if (dead) {
                        return;
                    }
                    if (n < 0) {
                        Seg fin = new Seg(sndNxt, new byte[0], Packets.FIN | Packets.ACK);
                        finSeq = sndNxt;
                        finQueued = true;
                        sndNxt = Packets.seqAdd(sndNxt, 1);
                        unacked.add(fin);
                        transmit(fin);
                        maybeFinish();
                        return;
                    }
                    if (n > 0) {
                        byte[] data = new byte[n];
                        System.arraycopy(buf, 0, data, 0, n);
                        Seg seg = new Seg(sndNxt, data, Packets.ACK | Packets.PSH);
                        sndNxt = Packets.seqAdd(sndNxt, n);
                        unacked.add(seg);
                        transmit(seg);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            synchronized (this) {
                if (!dead) {
                    abort(true);
                }
            }
        }
    }

    /** Bytes we may send now (0 before the handshake completes). Caller holds the lock. */
    private int sendAllowance() {
        if (state != State.ESTABLISHED) {
            return 0;
        }
        int inflight = (int) ((sndNxt - sndUna) & 0xffffffffL);
        return Math.min(sendMss, Math.min(sndWnd, MAX_INFLIGHT) - inflight);
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private int advertisedWindow() {
        return Math.max(0, Math.min(0xffff, RCV_BUF - inQueued));
    }

    private int advertise() {
        lastAdvertised = advertisedWindow();
        return lastAdvertised;
    }

    private void transmit(Seg s) {
        s.sentAt = now();
        int mss = (s.flags & Packets.SYN) != 0 ? OUR_MSS : 0;
        stack.send(Packets.tcp(poolIp, appIp, poolPort, appPort, s.seq, rcvNxt, s.flags, advertise(), mss, s.data,
                0, s.data.length));
    }

    private void sendAck() {
        stack.send(Packets.tcp(poolIp, appIp, poolPort, appPort, sndNxt, rcvNxt, Packets.ACK, advertise(), 0, null,
                0, 0));
    }

    /** Both directions closed and our FIN acknowledged: linger briefly to re-ACK a retransmitted FIN. */
    private void maybeFinish() {
        if (state != State.CLOSED && appFin && outputShut && finAcked) {
            state = State.CLOSED;
            closedAt = now();
            closeQuietly(socket);
            notifyAll();
        }
    }

    /** Tears the connection down; optionally tells the app with RST. Caller holds the lock. */
    void abort(boolean sendRst) {
        if (dead) {
            return;
        }
        dead = true;
        state = State.CLOSED;
        if (sendRst) {
            stack.send(Packets.tcp(poolIp, appIp, poolPort, appPort, sndNxt, rcvNxt, Packets.RST | Packets.ACK, 0, 0,
                    null, 0, 0));
        }
        closeQuietly(socket);
        notifyAll();
        stack.remove(this);
    }

    synchronized boolean isOpen() {
        return !dead && state != State.CLOSED;
    }

    private static long now() {
        return System.nanoTime() / 1000000L;
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }
}
