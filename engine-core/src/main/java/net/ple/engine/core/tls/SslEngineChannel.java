package net.ple.engine.core.tls;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;

/**
 * Blocking stream adapter over an {@link SSLEngine} (prompt §5.3: own I/O loop instead of {@code SSLServerSocket},
 * so the ClientHello can be inspected first). Network bytes come from {@code netIn} (which may start with bytes
 * already peeked by the caller); application data is exposed through {@link #input()} and {@link #output()}.
 *
 * <p>One reader thread and any number of writer threads may use it concurrently (all wrapping is serialized on
 * a lock; TLSFix relays each direction on its own thread, ADR-0016). Renegotiation requests during reads are
 * serviced.
 */
public final class SslEngineChannel {

    private final SSLEngine engine;
    private final InputStream netIn;
    private final OutputStream netOut;
    private ByteBuffer netInBuf;
    private ByteBuffer appInBuf;
    private ByteBuffer netOutBuf;
    private final byte[] readChunk;
    private boolean inboundClosed;
    private volatile boolean closed;
    private final Object writeLock = new Object();

    private final InputStream input = new AppInput();
    private final OutputStream output = new AppOutput();

    public SslEngineChannel(SSLEngine engine, InputStream netIn, OutputStream netOut) {
        this.engine = engine;
        this.netIn = netIn;
        this.netOut = netOut;
        int packet = engine.getSession().getPacketBufferSize();
        int app = engine.getSession().getApplicationBufferSize();
        this.netInBuf = ByteBuffer.allocate(packet);
        this.netInBuf.flip(); // empty, in read mode
        this.appInBuf = ByteBuffer.allocate(app);
        this.appInBuf.flip();
        this.netOutBuf = ByteBuffer.allocate(packet);
        this.readChunk = new byte[packet];
    }

    /** Runs the handshake to completion. */
    public void handshake() throws IOException {
        engine.beginHandshake();
        runHandshake();
    }

    public InputStream input() {
        return input;
    }

    public OutputStream output() {
        return output;
    }

    public SSLEngine engine() {
        return engine;
    }

    /** Sends close_notify (best effort). The caller closes the socket. */
    public void close() {
        synchronized (writeLock) {
            closeLocked();
        }
    }

    private void closeLocked() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            engine.closeOutbound();
            while (!engine.isOutboundDone()) {
                netOutBuf.clear();
                SSLEngineResult r = engine.wrap(ByteBuffer.allocate(0), netOutBuf);
                flushNetOut();
                if (r.getStatus() == SSLEngineResult.Status.CLOSED && r.bytesProduced() == 0) {
                    break;
                }
            }
        } catch (IOException ignored) {
            // Peer may already be gone; nothing to report.
        }
    }

    private void runHandshake() throws IOException {
        while (true) {
            SSLEngineResult.HandshakeStatus hs = engine.getHandshakeStatus();
            switch (hs) {
                case NEED_TASK:
                    Runnable task;
                    while ((task = engine.getDelegatedTask()) != null) {
                        task.run();
                    }
                    break;
                case NEED_WRAP:
                    wrap(ByteBuffer.allocate(0));
                    break;
                case NEED_UNWRAP:
                    if (unwrapOnce() < 0) {
                        throw new EOFException("connection closed during TLS handshake");
                    }
                    break;
                default:
                    // FINISHED / NOT_HANDSHAKING (and NEED_UNWRAP_AGAIN on newer JDKs, handled by unwrapOnce)
                    if (hs.name().equals("NEED_UNWRAP_AGAIN")) {
                        unwrapOnce();
                        break;
                    }
                    return;
            }
        }
    }

    private void wrap(ByteBuffer src) throws IOException {
        synchronized (writeLock) {
            wrapLocked(src);
        }
    }

    private void wrapLocked(ByteBuffer src) throws IOException {
        while (true) {
            netOutBuf.clear();
            SSLEngineResult r = engine.wrap(src, netOutBuf);
            switch (r.getStatus()) {
                case BUFFER_OVERFLOW:
                    netOutBuf = ByteBuffer.allocate(netOutBuf.capacity() * 2);
                    continue;
                case CLOSED:
                    flushNetOut();
                    throw new SSLException("TLS connection closed while writing");
                default:
                    flushNetOut();
                    if (r.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                        Runnable task;
                        while ((task = engine.getDelegatedTask()) != null) {
                            task.run();
                        }
                    }
                    if (!src.hasRemaining()) {
                        return;
                    }
            }
        }
    }

    private void flushNetOut() throws IOException {
        netOutBuf.flip();
        if (netOutBuf.hasRemaining()) {
            netOut.write(netOutBuf.array(), netOutBuf.arrayOffset() + netOutBuf.position(), netOutBuf.remaining());
            netOut.flush();
        }
        netOutBuf.clear();
    }

    /**
     * One unwrap step: decrypts available network bytes (reading more if needed) into {@link #appInBuf}.
     *
     * @return bytes of application data produced, or -1 on end of stream / close_notify
     */
    private int unwrapOnce() throws IOException {
        while (true) {
            if (!netInBuf.hasRemaining()) {
                if (!fillNetIn()) {
                    return -1;
                }
            }
            appInBuf.compact();
            SSLEngineResult r;
            try {
                r = engine.unwrap(netInBuf, appInBuf);
            } finally {
                appInBuf.flip();
            }
            switch (r.getStatus()) {
                case BUFFER_UNDERFLOW:
                    if (netInBuf.limit() == netInBuf.capacity() && netInBuf.position() == 0) {
                        ByteBuffer bigger = ByteBuffer.allocate(netInBuf.capacity() * 2);
                        bigger.put(netInBuf);
                        bigger.flip();
                        netInBuf = bigger;
                    }
                    if (!fillNetIn()) {
                        return -1;
                    }
                    continue;
                case BUFFER_OVERFLOW:
                    ByteBuffer bigger = ByteBuffer.allocate(appInBuf.capacity() * 2);
                    bigger.put(appInBuf);
                    bigger.flip();
                    appInBuf = bigger;
                    continue;
                case CLOSED:
                    inboundClosed = true;
                    return -1;
                default:
                    if (r.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                        Runnable task;
                        while ((task = engine.getDelegatedTask()) != null) {
                            task.run();
                        }
                    }
                    if (r.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.NEED_WRAP) {
                        // Renegotiation or post-handshake message: answer it before continuing.
                        runHandshake();
                    }
                    return r.bytesProduced();
            }
        }
    }

    /** Reads more network bytes, appending to {@link #netInBuf}. */
    private boolean fillNetIn() throws IOException {
        netInBuf.compact();
        try {
            int want = Math.min(netInBuf.remaining(), readChunk.length);
            if (want == 0) {
                return true;
            }
            int n = netIn.read(readChunk, 0, want);
            if (n < 0) {
                return false;
            }
            netInBuf.put(readChunk, 0, n);
            return true;
        } finally {
            netInBuf.flip();
        }
    }

    private final class AppInput extends InputStream {
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            while (!appInBuf.hasRemaining()) {
                if (inboundClosed || unwrapOnce() < 0) {
                    return -1;
                }
            }
            int n = Math.min(len, appInBuf.remaining());
            appInBuf.get(b, off, n);
            return n;
        }

        @Override
        public int available() {
            return appInBuf.remaining();
        }
    }

    private final class AppOutput extends OutputStream {
        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (closed) {
                throw new IOException("TLS channel closed");
            }
            wrap(ByteBuffer.wrap(b, off, len));
        }

        @Override
        public void flush() throws IOException {
            netOut.flush();
        }
    }
}
