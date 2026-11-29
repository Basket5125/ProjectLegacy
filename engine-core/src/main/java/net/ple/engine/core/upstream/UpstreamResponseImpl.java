package net.ple.engine.core.upstream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.sdk.UpstreamResponse;
import net.ple.sdk.json.JsonReader;
import okhttp3.MediaType;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** {@link UpstreamResponse} over an OkHttp response. OkHttp has already removed gzip it negotiated itself. */
final class UpstreamResponseImpl implements UpstreamResponse {

    static final int MAX_STRING_BODY = 8 * 1024 * 1024;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Response response;
    private boolean closed;

    UpstreamResponseImpl(Response response) {
        this.response = response;
    }

    @Override
    public int statusCode() {
        return response.code();
    }

    @Override
    public String header(String name) {
        return response.header(name);
    }

    @Override
    public List<String> headers(String name) {
        return response.headers(name);
    }

    @Override
    public List<String> headerNames() {
        return Collections.unmodifiableList(new ArrayList<String>(response.headers().names()));
    }

    @Override
    public long contentLength() {
        ResponseBody b = response.body();
        return b == null ? -1 : b.contentLength();
    }

    @Override
    public InputStream body() throws IOException {
        ResponseBody b = response.body();
        if (b == null) {
            throw new IOException("response has no body");
        }
        return b.byteStream();
    }

    @Override
    public String bodyAsString() throws IOException {
        InputStream in = body();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > MAX_STRING_BODY) {
                    throw new IOException("body larger than " + MAX_STRING_BODY + " bytes; stream body() instead");
                }
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), charset());
        } finally {
            in.close();
        }
    }

    @Override
    public JsonReader json() throws IOException {
        return new JsonReader(new InputStreamReader(body(), charset()));
    }

    private Charset charset() {
        ResponseBody b = response.body();
        MediaType type = b == null ? null : b.contentType();
        Charset c = type == null ? null : type.charset(null);
        return c != null ? c : UTF8;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            response.close();
        }
    }
}
