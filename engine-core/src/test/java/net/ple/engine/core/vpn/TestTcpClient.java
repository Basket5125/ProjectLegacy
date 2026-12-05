package net.ple.engine.core.vpn;

import java.io.ByteArrayOutputStream;

/**
 * Minimal userspace TCP client for driving the stack through {@link TestNet}: handshake, go-back-N sending with
 * timeout and fast retransmit, in-order receiving (out-of-order dropped), FIN and RST. Sequence numbers are kept
 * small enough not to wrap on the client side.
 */
final class TestTcpClient {

    static final byte[] APP_IP = {10, 111, 0, 1};
    private static final int SEG = 1000;
    private static final long RETRANSMIT_MS = 150;

    private final TestNet net;
    private final int myPort;
    private final byte[] serverIp;
    private final int serverPort;
    private final long iss = 1_000_000;

    private long sndUna = iss;
    private long sndNxt = iss;
    private long rcvNxt;
    private int peerWnd = 65535;
    private boolean synAcked;
    boolean finReceived;
    boolean rstReceived;
    private int dupAcks;
    private boolean fastRetransmit;
    final ByteArrayOutputStream received = new ByteArrayOutputStream();

    TestTcpClient(TestNet net, int myPort, byte[] serverIp, int serverPort) {
        this.net = net;
        this.myPort = myPort;
        this.serverIp = serverIp;
        this.serverPort = serverPort;
        net.clients.put(myPort, this);
    }

    synchronized void onPacket(Packets.Ip ip) {
        byte[] b = ip.buf;
        int t = ip.payloadOff;
        long seq = Packets.u32(b, t + 4);
        long ack = Packets.u32(b, t + 8);
        int hdr = (Packets.u8(b, t + 12) >>> 4) * 4;
        int flags = Packets.u8(b, t + 13);
        int window = Packets.u16(b, t + 14);
        int len = ip.payloadLen - hdr;
        if ((flags & Packets.RST) != 0) {
            rstReceived = true;
            notifyAll();
            return;
        }
        if ((flags & Packets.SYN) != 0) {
            if (!synAcked) {
                rcvNxt = Packets.seqAdd(seq, 1);
                synAcked = true;
                sndUna = ack;
                sndNxt = ack;
                peerWnd = window;
            }
            sendFlags(Packets.ACK, sndNxt);
            notifyAll();
            return;
        }
        if ((flags & Packets.ACK) != 0) {
            if (ack > sndUna && ack <= sndNxt + 1) {
                sndUna = ack;
                dupAcks = 0;
            } else if (ack == sndUna && len == 0 && (flags & Packets.FIN) == 0 && sndNxt > sndUna
                    && ++dupAcks == 3) {
                fastRetransmit = true;
            }
            peerWnd = window;
        }
        if (len > 0 || (flags & Packets.FIN) != 0) {
            if (seq == rcvNxt && !finReceived) {
                received.write(b, t + hdr, len);
                rcvNxt = Packets.seqAdd(rcvNxt, len);
                if ((flags & Packets.FIN) != 0) {
                    rcvNxt = Packets.seqAdd(rcvNxt, 1);
                    finReceived = true;
                }
            }
            sendFlags(Packets.ACK, sndNxt);
        }
        notifyAll();
    }

    private void sendFlags(int flags, long seq) {
        net.inject(Packets.tcp(APP_IP, serverIp, myPort, serverPort, seq, rcvNxt, flags, 65535, 0, null, 0, 0));
    }

    void connect(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            while (!synAcked && !rstReceived) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("no SYN-ACK");
                }
                net.inject(Packets.tcp(APP_IP, serverIp, myPort, serverPort, iss, 0, Packets.SYN, 65535, 1360, null,
                        0, 0));
                wait(RETRANSMIT_MS * 2);
            }
        }
    }

    /** Sends all of {@code data} and waits until it is acknowledged. */
    void sendAll(byte[] data, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            long base = sndUna;
            long end = base + data.length;
            long lastProgress = System.currentTimeMillis();
            long lastUna = sndUna;
            while (sndUna < end) {
                if (rstReceived) {
                    throw new AssertionError("connection reset while sending");
                }
                long now = System.currentTimeMillis();
                if (now > deadline) {
                    throw new AssertionError("send timed out at " + (sndUna - base) + "/" + data.length);
                }
                if (sndUna != lastUna) {
                    lastUna = sndUna;
                    lastProgress = now;
                }
                if (fastRetransmit || now - lastProgress > RETRANSMIT_MS) {
                    sndNxt = sndUna; // go back N (the stack drops out-of-order segments)
                    fastRetransmit = false;
                    dupAcks = 0;
                    lastProgress = now;
                }
                while (sndNxt < end && sndNxt - sndUna < Math.min(peerWnd, 32768)) {
                    int n = (int) Math.min(SEG, end - sndNxt);
                    net.inject(Packets.tcp(APP_IP, serverIp, myPort, serverPort, sndNxt, rcvNxt,
                            Packets.ACK | Packets.PSH, 65535, 0, data, (int) (sndNxt - base), n));
                    sndNxt += n;
                }
                wait(20);
            }
        }
    }

    /** Waits until {@code n} bytes have arrived. */
    byte[] awaitReceived(int n, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            while (received.size() < n) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("received only " + received.size() + "/" + n);
                }
                wait(50);
            }
            return received.toByteArray();
        }
    }

    /** Sends FIN and waits for its ACK. */
    void close(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            long finSeq = sndNxt;
            while (sndUna <= finSeq) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("FIN not acknowledged");
                }
                sendFlags(Packets.FIN | Packets.ACK, finSeq);
                sndNxt = finSeq + 1;
                wait(RETRANSMIT_MS * 2);
            }
        }
    }

    void awaitFin(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (this) {
            while (!finReceived) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("no FIN from the stack");
                }
                wait(50);
            }
        }
    }

    synchronized void reset() {
        sendFlags(Packets.RST | Packets.ACK, sndNxt);
    }

    synchronized boolean isReset() {
        return rstReceived;
    }
}
