package net.ple.sdk;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Request for {@link UpstreamClient}. Build with a static factory and chain {@link #header} / {@code body} calls.
 * Only {@code http} and {@code https} URLs are allowed. Hop-by-hop and framing headers are managed by the client.
 */
public final class UpstreamRequest {

    private final String method;
    private final String url;
    private final List<String[]> headers = new ArrayList<String[]>();
    private String contentType;
    private byte[] bodyBytes;
    private InputStream bodyStream;
    private long contentLength = -1;

    private UpstreamRequest(String method, String url) {
        if (method == null || method.length() == 0) {
            throw new IllegalArgumentException("method must not be empty");
        }
        for (int i = 0; i < method.length(); i++) {
            char c = method.charAt(i);
            if (c < 'A' || c > 'Z') {
                throw new IllegalArgumentException("method must be upper-case letters: " + method);
            }
        }
        if (url == null) {
            throw new IllegalArgumentException("url must not be null");
        }
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new IllegalArgumentException("only http/https URLs are allowed: " + url);
        }
        this.method = method;
        this.url = url;
    }

    /** Request with any method, e.g. {@code "PATCH"}. */
    public static UpstreamRequest of(String method, String url) {
        return new UpstreamRequest(method, url);
    }

    public static UpstreamRequest get(String url) {
        return new UpstreamRequest("GET", url);
    }

    public static UpstreamRequest post(String url, String contentType, byte[] body) {
        return new UpstreamRequest("POST", url).body(contentType, body);
    }

    /** POST with a UTF-8 {@code application/json} body. */
    public static UpstreamRequest postJson(String url, String json) {
        return post(url, "application/json; charset=utf-8", utf8(json));
    }

    /** Adds a header (repeatable). {@code Host}, {@code Connection}, {@code Content-Length} etc. are rejected. */
    public UpstreamRequest header(String name, String value) {
        if (name == null || value == null || name.length() == 0) {
            throw new IllegalArgumentException("Header name and value must be non-empty");
        }
        String lower = name.toLowerCase(Locale.US);
        if (lower.equals("host") || lower.equals("connection") || lower.equals("content-length")
                || lower.equals("transfer-encoding") || lower.equals("keep-alive") || lower.equals("upgrade")
                || lower.equals("proxy-connection") || lower.equals("te")) {
            throw new IllegalArgumentException("Header is managed by the client: " + name);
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

    /** In-memory body. */
    public UpstreamRequest body(String contentType, byte[] body) {
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        this.contentType = contentType;
        this.bodyBytes = body.clone();
        this.bodyStream = null;
        this.contentLength = body.length;
        return this;
    }

    /**
     * Streamed body, read once by the client (so it is never retried).
     *
     * @param contentLength exact length, or {@code -1} to send chunked
     */
    public UpstreamRequest body(String contentType, InputStream body, long contentLength) {
        if (body == null || contentLength < -1) {
            throw new IllegalArgumentException("body must not be null and contentLength >= -1");
        }
        this.contentType = contentType;
        this.bodyBytes = null;
        this.bodyStream = body;
        this.contentLength = contentLength;
        return this;
    }

    public String method() {
        return method;
    }

    public String url() {
        return url;
    }

    /** Headers as {@code [name, value]} pairs in insertion order. */
    public List<String[]> headerList() {
        List<String[]> copy = new ArrayList<String[]>(headers.size());
        for (String[] h : headers) {
            copy.add(new String[] {h[0], h[1]});
        }
        return Collections.unmodifiableList(copy);
    }

    public boolean hasBody() {
        return bodyBytes != null || bodyStream != null;
    }

    /** True if the body can be re-read (in-memory), which allows safe retries. */
    public boolean isBodyRepeatable() {
        return bodyStream == null;
    }

    /** Content type of the body, or {@code null}. */
    public String contentType() {
        return contentType;
    }

    /** Body length, {@code -1} if unknown (streamed chunked) or no body. */
    public long contentLength() {
        return hasBody() ? contentLength : -1;
    }

    /** Body stream (a fresh stream over the bytes for in-memory bodies), or {@code null}. */
    public InputStream bodyStream() {
        if (bodyBytes != null) {
            return new ByteArrayInputStream(bodyBytes);
        }
        return bodyStream;
    }

    private static byte[] utf8(String s) {
        if (s == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is always supported: " + e);
        }
    }
}
