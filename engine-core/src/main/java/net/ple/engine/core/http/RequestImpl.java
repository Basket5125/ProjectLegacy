package net.ple.engine.core.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.Request;
import net.ple.sdk.json.JsonReader;

/** {@link Request} backed by a parsed {@link RequestHead} and the connection's body stream. */
public final class RequestImpl implements Request {

    /** In-memory limit for {@link #bodyAsString()}. */
    public static final int MAX_STRING_BODY = 1024 * 1024;

    private final RequestHead head;
    private final String host;
    private final String scheme;
    private final String path;
    private final InputStream body;
    private final long contentLength;
    private Map<String, List<String>> query;
    private Map<String, String> pathParams = Collections.emptyMap();
    private boolean bodyTaken;

    /**
     * @param host intercepted host (lower case)
     * @param body decoded body stream (framing and content coding already removed)
     * @param contentLength declared length of {@code body}, -1 if unknown
     * @throws HttpException 400 if the path has a malformed escape
     */
    public RequestImpl(RequestHead head, String host, String scheme, InputStream body, long contentLength)
            throws HttpException {
        this.head = head;
        this.host = host;
        this.scheme = scheme;
        this.body = body;
        this.contentLength = contentLength;
        try {
            this.path = head.rawPath().equals("*") ? "*" : UrlCodec.decode(head.rawPath(), false);
        } catch (IllegalArgumentException e) {
            throw new HttpException(400, "Malformed path: " + e.getMessage());
        }
    }

    public RequestHead head() {
        return head;
    }

    /** Set by the dispatcher after routing. */
    public void setPathParams(Map<String, String> params) {
        this.pathParams = params == null ? Collections.<String, String>emptyMap() : params;
    }

    /** True once a handler obtained the body stream. */
    public boolean bodyTaken() {
        return bodyTaken;
    }

    @Override
    public String method() {
        return head.method().toUpperCase(Locale.US);
    }

    @Override
    public String host() {
        return host;
    }

    @Override
    public String scheme() {
        return scheme;
    }

    @Override
    public String path() {
        return path;
    }

    @Override
    public String rawQuery() {
        return head.rawQuery();
    }

    private Map<String, List<String>> query() {
        if (query == null) {
            query = UrlCodec.parseQuery(head.rawQuery());
        }
        return query;
    }

    @Override
    public String queryParam(String name) {
        List<String> v = query().get(name);
        return v == null || v.isEmpty() ? null : v.get(0);
    }

    @Override
    public List<String> queryParams(String name) {
        List<String> v = query().get(name);
        return v == null ? Collections.<String>emptyList() : v;
    }

    @Override
    public String pathParam(String name) {
        return pathParams.get(name);
    }

    @Override
    public String header(String name) {
        return head.headers().get(name);
    }

    @Override
    public List<String> headers(String name) {
        return head.headers().getAll(name);
    }

    @Override
    public List<String> headerNames() {
        return head.headers().names();
    }

    @Override
    public long contentLength() {
        return contentLength;
    }

    @Override
    public InputStream body() {
        bodyTaken = true;
        return body;
    }

    @Override
    public String bodyAsString() throws IOException {
        InputStream in = body();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > MAX_STRING_BODY) {
                throw new IOException("Request body exceeds " + MAX_STRING_BODY + " bytes; stream body() instead");
            }
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), charset());
    }

    @Override
    public JsonReader json() throws IOException {
        return new JsonReader(new InputStreamReader(body(), charset()));
    }

    /** Charset from {@code Content-Type}, UTF-8 if absent. */
    Charset charset() throws IOException {
        String ct = header("Content-Type");
        if (ct != null) {
            for (String part : ct.split(";")) {
                String p = part.trim();
                if (p.regionMatches(true, 0, "charset=", 0, 8)) {
                    String name = p.substring(8).trim();
                    if (name.length() > 1 && name.startsWith("\"") && name.endsWith("\"")) {
                        name = name.substring(1, name.length() - 1);
                    }
                    try {
                        return Charset.forName(name);
                    } catch (IllegalArgumentException e) {
                        throw new IOException("Unsupported request charset: " + name);
                    }
                }
            }
        }
        return Charset.forName("UTF-8");
    }
}
