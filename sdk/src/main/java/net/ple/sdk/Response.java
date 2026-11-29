package net.ple.sdk;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Response sent back to the old app. Build with the static factories and the fluent {@code header} method.
 * The engine adds {@code Date}, {@code Connection} and transfer framing ({@code Content-Length} or chunked);
 * for large or streamed bodies pass an {@link InputStream} — the engine closes it after sending.
 */
public final class Response {

    private static final String UTF8 = "UTF-8";

    private final int status;
    private final List<String[]> headers = new ArrayList<String[]>();
    private final InputStream body;
    private final long contentLength;

    private Response(int status, InputStream body, long contentLength) {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("HTTP status out of range: " + status);
        }
        if (body == null && contentLength != 0) {
            throw new IllegalArgumentException("No body but contentLength=" + contentLength);
        }
        this.status = status;
        this.body = body;
        this.contentLength = contentLength;
    }

    /** Status with an empty body. */
    public static Response status(int status) {
        return new Response(status, null, 0);
    }

    /** {@code 200} with a UTF-8 {@code text/plain} body. */
    public static Response text(String text) {
        return bytes(200, "text/plain; charset=utf-8", utf8(text));
    }

    /** {@code 200} with a UTF-8 {@code application/json} body. */
    public static Response json(String json) {
        return json(200, json);
    }

    /** Given status with a UTF-8 {@code application/json} body. */
    public static Response json(int status, String json) {
        return bytes(status, "application/json; charset=utf-8", utf8(json));
    }

    /** Given status and content type with an in-memory body. */
    public static Response bytes(int status, String contentType, byte[] body) {
        Response r = new Response(status, new ByteArrayInputStream(body), body.length);
        return r.header("Content-Type", contentType);
    }

    /**
     * Streamed body.
     *
     * @param contentLength exact length, or {@code -1} to send chunked
     */
    public static Response stream(int status, String contentType, InputStream body, long contentLength) {
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        if (contentLength < -1) {
            throw new IllegalArgumentException("contentLength must be >= -1");
        }
        return new Response(status, body, contentLength).header("Content-Type", contentType);
    }

    /**
     * Adds a header (repeatable). Hop-by-hop and framing headers ({@code Connection}, {@code Transfer-Encoding},
     * {@code Content-Length}) are rejected — the engine owns them.
     */
    public Response header(String name, String value) {
        if (name == null || value == null || name.length() == 0) {
            throw new IllegalArgumentException("Header name and value must be non-empty");
        }
        String lower = name.toLowerCase(Locale.US);
        if (lower.equals("connection") || lower.equals("transfer-encoding") || lower.equals("content-length")
                || lower.equals("keep-alive")) {
            throw new IllegalArgumentException("Header is managed by the engine: " + name);
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= ' ' || c >= 127 || c == ':') {
                throw new IllegalArgumentException("Invalid header name: " + name);
            }
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Header value must not contain CR/LF");
        }
        headers.add(new String[] {name, value});
        return this;
    }

    public int statusCode() {
        return status;
    }

    /** Headers as {@code [name, value]} pairs in insertion order. */
    public List<String[]> headerList() {
        List<String[]> copy = new ArrayList<String[]>(headers.size());
        for (String[] h : headers) {
            copy.add(new String[] {h[0], h[1]});
        }
        return Collections.unmodifiableList(copy);
    }

    /** Body stream, or {@code null} if there is no body. */
    public InputStream body() {
        return body;
    }

    /** Exact body length, {@code -1} for chunked, {@code 0} for no body. */
    public long contentLength() {
        return contentLength;
    }

    private static byte[] utf8(String s) {
        if (s == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        try {
            return s.getBytes(UTF8);
        } catch (UnsupportedEncodingException e) {
            // AssertionError(String, Throwable) is API 19; use the API 1 constructor (ADR-0003).
            throw new IllegalStateException("UTF-8 is always supported: " + e);
        }
    }
}
