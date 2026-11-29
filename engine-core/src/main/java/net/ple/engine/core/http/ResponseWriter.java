package net.ple.engine.core.http;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.GZIPOutputStream;
import net.ple.sdk.Response;

/**
 * Serializes a {@link Response} for the old app.
 *
 * <p>Framing: known length → {@code Content-Length}; unknown length → chunked on HTTP/1.1, close-delimited on
 * HTTP/1.0. {@code HEAD} gets headers only.
 *
 * <p>Compression policy: gzip only when the client accepts it, the response is {@code 200} without its own
 * {@code Content-Encoding}, the type is textual (text/*, JSON, JavaScript, XML), and the body has a known length
 * between 1 KiB and 1 MiB. It is compressed in memory so {@code Content-Length} stays exact — old clients show
 * progress from it. Streamed bodies (unknown length, usually media) and large bodies are never compressed.
 *
 * <p>Ranges: a single {@code bytes=} range on a {@code 200} GET with known length (and no {@code If-Range})
 * becomes {@code 206}; unsatisfiable → {@code 416}; multiple or malformed ranges are ignored (full {@code 200}).
 */
public final class ResponseWriter {

    static final int GZIP_MIN = 1024;
    static final int GZIP_MAX = 1024 * 1024;

    private ResponseWriter() {
    }

    /**
     * Writes the response and closes its body stream.
     *
     * @param head the request, or {@code null} when answering a request that could not be parsed
     * @param keepAlive whether the connection may stay open after this response
     * @return true if the connection may be reused
     */
    public static boolean write(Response response, RequestHead head, OutputStream out, boolean keepAlive)
            throws IOException {
        InputStream body = response.body();
        try {
            return doWrite(response, head, out, keepAlive);
        } finally {
            if (body != null) {
                try {
                    body.close();
                } catch (IOException ignored) {
                    // Closing a handler's stream must not break the connection.
                }
            }
        }
    }

    private static boolean doWrite(Response response, RequestHead head, OutputStream out, boolean keepAlive)
            throws IOException {
        int status = response.statusCode();
        InputStream body = response.body();
        long length = body == null ? 0 : response.contentLength();
        boolean http11 = head == null || head.isHttp11();
        boolean isHead = head != null && head.method().equalsIgnoreCase("HEAD");
        boolean isGet = head != null && (head.method().equalsIgnoreCase("GET") || isHead);
        List<String[]> headers = response.headerList();
        boolean hasEncoding = find(headers, "Content-Encoding") != null;
        String contentType = find(headers, "Content-Type");

        StringBuilder extra = new StringBuilder();
        boolean noBody = status < 200 || status == 204 || status == 304;

        if (!noBody && isGet && status == 200 && length >= 0 && !hasEncoding) {
            extra.append("Accept-Ranges: bytes\r\n");
            String range = head.headers().get("Range");
            if (range != null && head.headers().get("If-Range") == null) {
                long[] r = parseRange(range, length);
                if (r != null && r[0] < 0) {
                    status = 416;
                    extra.append("Content-Range: bytes */").append(length).append("\r\n");
                    body = null;
                    length = 0;
                } else if (r != null) {
                    skipFully(body, r[0]);
                    status = 206;
                    extra.append("Content-Range: bytes ").append(r[0]).append('-').append(r[1]).append('/')
                            .append(length).append("\r\n");
                    length = r[1] - r[0] + 1;
                }
            }
        }

        if (!noBody && status == 200 && !hasEncoding && length > GZIP_MIN && length <= GZIP_MAX && body != null
                && head != null && acceptsGzip(head) && isCompressible(contentType)) {
            byte[] raw = readExactly(body, (int) length);
            ByteArrayOutputStream gz = new ByteArrayOutputStream(raw.length / 3 + 64);
            GZIPOutputStream g = new GZIPOutputStream(gz);
            g.write(raw);
            g.close();
            body = new java.io.ByteArrayInputStream(gz.toByteArray());
            length = gz.size();
            extra.append("Content-Encoding: gzip\r\nVary: Accept-Encoding\r\n");
        }

        boolean chunked = false;
        if (noBody) {
            length = 0;
        } else if (length < 0) {
            if (http11) {
                chunked = true;
            } else {
                keepAlive = false; // HTTP/1.0: body delimited by closing the connection
            }
        }

        StringBuilder sb = new StringBuilder(256);
        sb.append(http11 ? "HTTP/1.1 " : "HTTP/1.0 ").append(status).append(' ').append(reason(status)).append("\r\n");
        boolean hasDate = false;
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase("Date")) {
                hasDate = true;
            }
            sb.append(h[0]).append(": ").append(h[1]).append("\r\n");
        }
        if (!hasDate) {
            sb.append("Date: ").append(httpDate(new Date())).append("\r\n");
        }
        sb.append(extra);
        if (chunked) {
            sb.append("Transfer-Encoding: chunked\r\n");
        } else if (length >= 0 && !noBody) {
            // RFC 7230 §3.3.2: no Content-Length on 1xx/204; 304 omits it too (no entity sent).
            sb.append("Content-Length: ").append(length).append("\r\n");
        }
        if (!keepAlive) {
            sb.append("Connection: close\r\n");
        } else if (!http11) {
            sb.append("Connection: keep-alive\r\n");
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes("ISO-8859-1"));

        if (!isHead && !noBody && body != null) {
            byte[] buf = new byte[8192];
            if (chunked) {
                int n;
                while ((n = body.read(buf)) > 0) {
                    out.write((Integer.toHexString(n) + "\r\n").getBytes("ISO-8859-1"));
                    out.write(buf, 0, n);
                    out.write(CRLF);
                }
                out.write("0\r\n\r\n".getBytes("ISO-8859-1"));
            } else if (length >= 0) {
                long remaining = length;
                while (remaining > 0) {
                    int n = body.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n < 0) {
                        throw new EOFException("Response body shorter than its declared length");
                    }
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            } else {
                int n;
                while ((n = body.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
        out.flush();
        return keepAlive;
    }

    private static final byte[] CRLF = {'\r', '\n'};

    /**
     * @return {start, end} inclusive; {-1, -1} if unsatisfiable; {@code null} to ignore the header
     */
    static long[] parseRange(String header, long length) {
        String h = header.trim();
        if (!h.regionMatches(true, 0, "bytes=", 0, 6)) {
            return null;
        }
        String spec = h.substring(6).trim();
        if (spec.indexOf(',') >= 0) {
            return null; // multiple ranges: serve the full entity
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return null;
        }
        String a = spec.substring(0, dash).trim();
        String b = spec.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (a.isEmpty()) {
                if (b.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(b);
                if (suffix <= 0) {
                    return new long[] {-1, -1};
                }
                start = Math.max(0, length - suffix);
                end = length - 1;
            } else {
                start = Long.parseLong(a);
                end = b.isEmpty() ? length - 1 : Math.min(Long.parseLong(b), length - 1);
                if (start < 0 || (!b.isEmpty() && Long.parseLong(b) < start)) {
                    return null;
                }
            }
            if (start >= length || length == 0) {
                return new long[] {-1, -1};
            }
            return new long[] {start, end};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static boolean acceptsGzip(RequestHead head) {
        for (String v : head.headers().getAll("Accept-Encoding")) {
            for (String part : v.split(",")) {
                String[] p = part.trim().split(";");
                if (!p[0].trim().equalsIgnoreCase("gzip")) {
                    continue;
                }
                for (int i = 1; i < p.length; i++) {
                    String param = p[i].trim();
                    if (param.regionMatches(true, 0, "q=", 0, 2)) {
                        try {
                            return Double.parseDouble(param.substring(2)) > 0;
                        } catch (NumberFormatException e) {
                            return false;
                        }
                    }
                }
                return true;
            }
        }
        return false;
    }

    static boolean isCompressible(String contentType) {
        if (contentType == null) {
            return false;
        }
        String t = contentType.toLowerCase(Locale.US).split(";")[0].trim();
        return t.startsWith("text/") || t.equals("application/json") || t.endsWith("+json")
                || t.equals("application/javascript") || t.equals("application/xml") || t.endsWith("+xml")
                || t.equals("application/x-www-form-urlencoded");
    }

    private static String find(List<String[]> headers, String name) {
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase(name)) {
                return h[1];
            }
        }
        return null;
    }

    private static byte[] readExactly(InputStream in, int len) throws IOException {
        byte[] b = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(b, off, len - off);
            if (n < 0) {
                throw new EOFException("Response body shorter than its declared length");
            }
            off += n;
        }
        return b;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        byte[] buf = new byte[8192];
        while (n > 0) {
            long skipped = in.skip(n);
            if (skipped > 0) {
                n -= skipped;
                continue;
            }
            int r = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (r < 0) {
                throw new EOFException("Response body shorter than range start");
            }
            n -= r;
        }
    }

    static String httpDate(Date d) {
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        return f.format(d);
    }

    static String reason(int status) {
        switch (status) {
            case 100: return "Continue";
            case 200: return "OK";
            case 201: return "Created";
            case 202: return "Accepted";
            case 204: return "No Content";
            case 206: return "Partial Content";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 303: return "See Other";
            case 304: return "Not Modified";
            case 307: return "Temporary Redirect";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 408: return "Request Timeout";
            case 409: return "Conflict";
            case 410: return "Gone";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 414: return "URI Too Long";
            case 415: return "Unsupported Media Type";
            case 416: return "Range Not Satisfiable";
            case 429: return "Too Many Requests";
            case 431: return "Request Header Fields Too Large";
            case 500: return "Internal Server Error";
            case 501: return "Not Implemented";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            case 505: return "HTTP Version Not Supported";
            default: return "Status";
        }
    }
}
