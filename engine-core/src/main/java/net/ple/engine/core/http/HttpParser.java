package net.ple.engine.core.http;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads an HTTP/1.x request line and headers (RFC 7230). Accepts CRLF and bare LF line endings, rejects obsolete
 * line folding, enforces {@link HttpLimits}. Status codes: 400 malformed, 414 request line too long, 431 headers
 * too large, 505 unsupported version.
 */
public final class HttpParser {

    private HttpParser() {
    }

    /**
     * @return the request head, or {@code null} if the stream ended cleanly before the first byte (idle
     *         keep-alive connection closed by the client)
     */
    public static RequestHead readHead(InputStream in, HttpLimits limits) throws IOException {
        String requestLine;
        // RFC 7230 §3.5: ignore at least one empty line before the request line.
        int skipped = 0;
        while (true) {
            requestLine = readLine(in, limits.maxLine(), 414, skipped == 0);
            if (requestLine == null) {
                return null;
            }
            if (!requestLine.isEmpty()) {
                break;
            }
            if (++skipped > 4) {
                throw new HttpException(400, "Too many empty lines before request");
            }
        }
        int sp1 = requestLine.indexOf(' ');
        int sp2 = requestLine.lastIndexOf(' ');
        if (sp1 <= 0 || sp2 <= sp1 + 1) {
            throw new HttpException(400, "Malformed request line");
        }
        String method = requestLine.substring(0, sp1);
        String target = requestLine.substring(sp1 + 1, sp2);
        String version = requestLine.substring(sp2 + 1);
        if (!isToken(method)) {
            throw new HttpException(400, "Invalid method");
        }
        int minor;
        if (version.equals("HTTP/1.1")) {
            minor = 1;
        } else if (version.equals("HTTP/1.0")) {
            minor = 0;
        } else if (version.startsWith("HTTP/")) {
            throw new HttpException(505, "Unsupported version " + version);
        } else {
            throw new HttpException(400, "Malformed request line");
        }
        if (target.indexOf(' ') >= 0 || target.isEmpty()) {
            throw new HttpException(400, "Malformed request target");
        }
        String pathAndQuery = target;
        if (!target.startsWith("/")) {
            // absolute-form (proxy style): http://host[:port]/path?query
            String lower = target.toLowerCase(java.util.Locale.US);
            int schemeEnd = lower.startsWith("http://") ? 7 : lower.startsWith("https://") ? 8 : -1;
            if (schemeEnd < 0) {
                if (target.equals("*") && method.equals("OPTIONS")) {
                    pathAndQuery = "*";
                } else {
                    throw new HttpException(400, "Unsupported request target");
                }
            } else {
                int slash = target.indexOf('/', schemeEnd);
                int q = target.indexOf('?', schemeEnd);
                if (slash < 0 || (q >= 0 && q < slash)) {
                    pathAndQuery = "/" + (q >= 0 ? target.substring(q) : "");
                } else {
                    pathAndQuery = target.substring(slash);
                }
            }
        }
        int q = pathAndQuery.indexOf('?');
        String rawPath = q >= 0 ? pathAndQuery.substring(0, q) : pathAndQuery;
        String rawQuery = q >= 0 ? pathAndQuery.substring(q + 1) : "";
        int fragment = rawQuery.indexOf('#');
        if (fragment >= 0) {
            rawQuery = rawQuery.substring(0, fragment);
        }

        Headers headers = new Headers();
        int total = 0;
        while (true) {
            String line = readLine(in, limits.maxLine(), 431, false);
            if (line == null) {
                throw new EOFException("Connection closed inside request headers");
            }
            if (line.isEmpty()) {
                break;
            }
            total += line.length() + 2;
            if (total > limits.maxHeaderBytes() || headers.size() >= limits.maxHeaders()) {
                throw new HttpException(431, "Request headers too large");
            }
            char first = line.charAt(0);
            if (first == ' ' || first == '\t') {
                throw new HttpException(400, "Obsolete header line folding is not supported");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new HttpException(400, "Malformed header line");
            }
            String name = line.substring(0, colon);
            if (!isToken(name)) {
                throw new HttpException(400, "Invalid header name");
            }
            headers.add(name, line.substring(colon + 1).trim());
        }
        return new RequestHead(method, rawPath, rawQuery, minor, headers);
    }

    /**
     * Reads one line as ISO-8859-1 without its terminator.
     *
     * @param tooLongStatus status for an over-long line
     * @param eofAllowed return {@code null} if EOF arrives before any byte
     */
    static String readLine(InputStream in, int max, int tooLongStatus, boolean eofAllowed) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        while (true) {
            int b = in.read();
            if (b < 0) {
                if (eofAllowed && buf.size() == 0) {
                    return null;
                }
                throw new EOFException("Connection closed inside a line");
            }
            if (b == '\n') {
                break;
            }
            if (buf.size() >= max) {
                throw new HttpException(tooLongStatus, "Line longer than " + max + " bytes");
            }
            buf.write(b);
        }
        byte[] bytes = buf.toByteArray();
        int len = bytes.length;
        if (len > 0 && bytes[len - 1] == '\r') {
            len--;
        }
        char[] chars = new char[len];
        for (int i = 0; i < len; i++) {
            char c = (char) (bytes[i] & 0xff);
            if (c == '\r' || c == 0) {
                throw new HttpException(400, "Invalid control character in line");
            }
            chars[i] = c;
        }
        return new String(chars);
    }

    static boolean isToken(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
