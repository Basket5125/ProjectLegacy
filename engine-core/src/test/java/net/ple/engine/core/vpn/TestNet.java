package net.ple.engine.core.vpn;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory TUN for tests: the stack reads packets the test injects and writes packets that a demux thread routes
 * to {@link TestTcpClient}s (by port) or to the UDP queue. Optional loss: every N-th packet in each direction.
 */
final class TestNet implements AutoCloseable {

    final LinkedBlockingQueue<byte[]> toStack = new LinkedBlockingQueue<>();
    final LinkedBlockingQueue<byte[]> udp = new LinkedBlockingQueue<>();
    final LinkedBlockingQueue<byte[]> unroutedTcp = new LinkedBlockingQueue<>();
    final Map<Integer, TestTcpClient> clients = new ConcurrentHashMap<>();
    volatile int dropEvery;
    private final AtomicInteger inCount = new AtomicInteger();
    private final AtomicInteger outCount = new AtomicInteger();
    private final Thread demux;
    private volatile boolean closed;
    private final LinkedBlockingQueue<byte[]> fromStack = new LinkedBlockingQueue<>();

    final InputStream stackIn = new InputStream() {
        @Override
        public int read() throws IOException {
            throw new IOException("packet stream");
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            byte[] p;
            try {
                p = toStack.take();
            } catch (InterruptedException e) {
                throw new InterruptedIOException();
            }
            System.arraycopy(p, 0, b, off, p.length);
            return p.length;
        }
    };

    final OutputStream stackOut = new OutputStream() {
        @Override
        public void write(int b) throws IOException {
            throw new IOException("packet stream");
        }

        @Override
        public void write(byte[] b, int off, int len) {
            byte[] p = new byte[len];
            System.arraycopy(b, off, p, 0, len);
            if (!drop(outCount)) {
                fromStack.add(p);
            }
        }
    };

    TestNet() {
        demux = new Thread(() -> {
            while (!closed) {
                byte[] p;
                try {
                    p = fromStack.poll(100, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    return;
                }
                if (p == null) {
                    continue;
                }
                Packets.Ip ip = Packets.Ip.parse(p, p.length);
                if (ip == null || !Packets.transportChecksumOk(ip)) {
                    throw new AssertionError("stack emitted a malformed packet");
                }
                if (ip.protocol == Packets.PROTO_UDP) {
                    udp.add(p);
                } else {
                    int dstPort = Packets.u16(p, ip.payloadOff + 2);
                    TestTcpClient c = clients.get(dstPort);
                    if (c != null) {
                        c.onPacket(ip);
                    } else {
                        unroutedTcp.add(p);
                    }
                }
            }
        }, "test-demux");
        demux.setDaemon(true);
        demux.start();
    }

    /** Sends a packet from the "app" to the stack (subject to loss). */
    void inject(byte[] packet) {
        if (!drop(inCount)) {
            toStack.add(packet);
        }
    }

    /** Loses exactly every {@code dropEvery}-th packet in each direction. */
    private boolean drop(AtomicInteger counter) {
        int d = dropEvery;
        return d > 0 && counter.incrementAndGet() % d == 0;
    }

    @Override
    public void close() {
        closed = true;
        demux.interrupt();
    }
}
