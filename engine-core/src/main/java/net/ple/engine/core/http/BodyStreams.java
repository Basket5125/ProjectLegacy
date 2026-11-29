package net.ple.engine.core.http;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/** Request body framing and decoding streams. */
public final class BodyStreams {

    private BodyStreams() {
    }

    /** Body framing chosen from the request headers (RFC 7230 §3.3.3). */
    public static InputStream framed(RequestHead head, InputStream in, HttpLimits limits) throws HttpException {
        Headers h = head.headers();
        String te = h.get("Transfer-Encoding");
        java.util.List<String> cls = h.getAll("Content-Length");
        if (te != null) {
            if (!cls.isEmpty()) {
                throw new HttpException(400, "Both Transfer-Encoding and Content-Length (request smuggling guard)");
            }
            if (!lastToken(te).equalsIgnoreCase("chunked") || te.split(",").length != 1) {
                throw new HttpException(501, "Unsupported Transfer-Encoding: " + te);
            }
            return new Limited(new Chunked(in, limits), limits.maxBody());
        }
        if (!cls.isEmpty()) {
            long len = -1;
            for (String v : cls) {
                for (String part : v.split(",")) {
                    long l = parseLength(part.trim());
                    if (len >= 0 && l != len) {
                        throw new HttpException(400, "Conflicting Content-Length values");
                    }
                    len = l;
                }
            }
            if (len > limits.maxBody()) {
                throw new HttpException(413, "Request body larger than " + limits.maxBody() + " bytes");
            }
            return new FixedLength(in, len);
        }
        return new FixedLength(in, 0);
    }

    /** Content-Length of the request, or -1 when chunked / absent with body. 0 when no body. */
    public static long declaredLength(RequestHead head) {
        if (head.headers().get("Transfer-Encoding") != null) {
            return -1;
        }
        String cl = head.headers().get("Content-Length");
        if (cl == null) {
            return 0;
        }
        try {
            return parseLength(cl.split(",")[0].trim());
        } catch (HttpException e) {
            return -1;
        }
    }

    /** Wraps a body according to {@code Content-Encoding} (gzip, deflate, identity). */
    public static InputStream decoded(String contentEncoding, InputStream body, long maxBody) throws IOException {
        if (contentEncoding == null || contentEncoding.trim().isEmpty()
                || contentEncoding.trim().equalsIgnoreCase("identity")) {
            return body;
        }
        String enc = contentEncoding.trim().toLowerCase(java.util.Locale.US);
        if (enc.equals("gzip") || enc.equals("x-gzip")) {
            return new Limited(new GZIPInputStream(body), maxBody);
        }
        if (enc.equals("deflate")) {
            return new Limited(new InflaterInputStream(body, new Inflater()), maxBody);
        }
        throw new HttpException(415, "Unsupported Content-Encoding: " + contentEncoding);
    }

    private static String lastToken(String v) {
        String[] parts = v.split(",");
        return parts[parts.length - 1].trim();
    }

    private static long parseLength(String s) throws HttpException {
        if (s.isEmpty() || s.length() > 18) {
            throw new HttpException(400, "Invalid Content-Length");
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                throw new HttpException(400, "Invalid Content-Length");
            }
        }
        return Long.parseLong(s);
    }

    /** Exactly {@code length} bytes; premature EOF is an error. */
    static final class FixedLength extends FilterInputStream {
        private long remaining;

        FixedLength(InputStream in, long length) {
            super(in);
            this.remaining = length;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int n = in.read(b, off, (int) Math.min(len, remaining));
            if (n < 0) {
                throw new EOFException("Request body ended early (" + remaining + " bytes missing)");
            }
            remaining -= n;
            return n;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(in.available(), remaining);
        }

        @Override
        public void close() {
            // The connection stream stays open; draining happens in the connection loop.
        }
    }

    /** Chunked transfer coding decoder; trailers are read and discarded within header limits. */
    static final class Chunked extends InputStream {
        private final InputStream in;
        private final HttpLimits limits;
        private long chunkRemaining;
        private boolean done;

        Chunked(InputStream in, HttpLimits limits) {
            this.in = in;
            this.limits = limits;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (done) {
                return -1;
            }
            if (chunkRemaining == 0) {
                String line = HttpParser.readLine(in, limits.maxLine(), 400, false);
                int semi = line.indexOf(';');
                String hex = (semi >= 0 ? line.substring(0, semi) : line).trim();
                if (hex.isEmpty() || hex.length() > 15) {
                    throw new HttpException(400, "Invalid chunk size");
                }
                long size;
                try {
                    size = Long.parseLong(hex, 16);
                } catch (NumberFormatException e) {
                    throw new HttpException(400, "Invalid chunk size");
                }
                if (size < 0) {
                    throw new HttpException(400, "Invalid chunk size");
                }
                if (size == 0) {
                    int trailerBytes = 0;
                    while (true) {
                        String t = HttpParser.readLine(in, limits.maxLine(), 431, false);
                        if (t.isEmpty()) {
                            break;
                        }
                        trailerBytes += t.length();
                        if (trailerBytes > limits.maxHeaderBytes()) {
                            throw new HttpException(431, "Trailers too large");
                        }
                    }
                    done = true;
                    return -1;
                }
                chunkRemaining = size;
            }
            int n = in.read(b, off, (int) Math.min(len, chunkRemaining));
            if (n < 0) {
                throw new EOFException("Connection closed inside a chunk");
            }
            chunkRemaining -= n;
            if (chunkRemaining == 0) {
                String crlf = HttpParser.readLine(in, 2, 400, false);
                if (!crlf.isEmpty()) {
                    throw new HttpException(400, "Missing CRLF after chunk");
                }
            }
            return n;
        }
    }

    /** Fails once more than {@code max} bytes were read. */
    static final class Limited extends FilterInputStream {
        private final long max;
        private long count;

        Limited(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) {
                count += n;
                if (count > max) {
                    throw new HttpException(413, "Request body larger than " + max + " bytes");
                }
            }
            return n;
        }

        @Override
        public void close() {
            // Never closes the connection stream.
        }
    }

    /** Wraps {@code body} so that {@code 100 Continue} is written to {@code out} on the first body read. */
    public static ContinueTracker continueOnRead(InputStream body, OutputStream out) {
        return new ContinueTracker(new ContinueOnRead(body, out));
    }

    /** Handle telling whether {@code 100 Continue} was sent. */
    public static final class ContinueTracker {
        private final ContinueOnRead stream;

        ContinueTracker(ContinueOnRead stream) {
            this.stream = stream;
        }

        public InputStream stream() {
            return stream;
        }

        public boolean sent() {
            return stream.continueSent();
        }
    }

    /**
     * Sends {@code 100 Continue} on the first read of the body (RFC 7231 §5.1.1): a client waiting for it only
     * sends the body if the handler actually wants it.
     */
    static final class ContinueOnRead extends FilterInputStream {
        private final OutputStream out;
        private boolean sent;

        ContinueOnRead(InputStream in, OutputStream out) {
            super(in);
            this.out = out;
        }

        boolean continueSent() {
            return sent;
        }

        private void trigger() throws IOException {
            if (!sent) {
                sent = true;
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("ISO-8859-1"));
                out.flush();
            }
        }

        @Override
        public int read() throws IOException {
            trigger();
            return in.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            trigger();
            return in.read(b, off, len);
        }

        @Override
        public void close() {
            // Never closes the connection stream.
        }
    }
}
