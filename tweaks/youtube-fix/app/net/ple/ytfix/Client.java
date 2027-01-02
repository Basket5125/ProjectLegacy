package net.ple.ytfix;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.List;
import java.util.Map;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.HttpEntityEnclosingRequest;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.HttpVersion;
import org.apache.http.client.HttpClient;
import org.apache.http.client.ResponseHandler;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.conn.ClientConnectionManager;
import org.apache.http.entity.InputStreamEntity;
import org.apache.http.impl.conn.SingleClientConnManager;
import org.apache.http.conn.scheme.SchemeRegistry;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.params.BasicHttpParams;
import org.apache.http.params.HttpParams;
import org.apache.http.protocol.HttpContext;

/** The app's Apache client, which sends everything through {@link Net}. */
final class Client implements HttpClient {
    private final HttpParams params = new BasicHttpParams();
    /** Never used for a connection; some callers ask for it to close idle ones. */
    private final ClientConnectionManager connections = new SingleClientConnManager(params, new SchemeRegistry());

    /** As the app's own client names itself: the backend goes by the version in it. */
    private final String agent;

    Client(Context app) throws PackageManager.NameNotFoundException {
        agent = app.getPackageName() + '/' + app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName
                + "(Linux; U; Android " + Build.VERSION.RELEASE + "; " + java.util.Locale.getDefault() + "; "
                + Build.MODEL + " Build/" + Build.ID + ") gzip";
    }

    private HttpResponse send(HttpRequest request, URI uri) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(uri.toASCIIString()).openConnection();
        HttpEntity body = request instanceof HttpEntityEnclosingRequest
                ? ((HttpEntityEnclosingRequest) request).getEntity() : null;
        c.setRequestMethod(request.getRequestLine().getMethod());
        for (Header h : request.getAllHeaders()) {
            String name = h.getName();
            // Left out, gzip is asked for and undone by Android.
            if (!name.equalsIgnoreCase("Accept-Encoding") && !name.equalsIgnoreCase("Content-Length")
                    && !name.equalsIgnoreCase("Transfer-Encoding") && !name.equalsIgnoreCase("Connection")) {
                c.addRequestProperty(name, h.getValue());
            }
        }
        if (c.getRequestProperty("User-Agent") == null) {
            c.setRequestProperty("User-Agent", agent);
        }
        if (body != null) {
            if (body.getContentType() != null && c.getRequestProperty("Content-Type") == null) {
                c.setRequestProperty("Content-Type", body.getContentType().getValue());
            }
            if (body.getContentEncoding() != null && c.getRequestProperty("Content-Encoding") == null) {
                c.setRequestProperty("Content-Encoding", body.getContentEncoding().getValue());
            }
            c.setDoOutput(true);
            body.writeTo(c.getOutputStream());
            c.getOutputStream().close();
        }
        int status = c.getResponseCode();
        HttpResponse r = new BasicHttpResponse(HttpVersion.HTTP_1_1, status, c.getResponseMessage());
        for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
            for (String value : h.getKey() == null ? java.util.Collections.<String>emptyList() : h.getValue()) {
                r.addHeader(h.getKey(), value);
            }
        }
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        // Android takes the length away when it undid gzip, so it is right when it is there.
        InputStreamEntity entity = new InputStreamEntity(in == null ? new ByteArrayInputStream(new byte[0]) : in,
                in == null ? 0 : c.getContentLength());
        entity.setContentType(c.getContentType());
        r.setEntity(entity);
        return r;
    }

    @Override
    public HttpResponse execute(HttpUriRequest request) throws IOException {
        return send(request, request.getURI());
    }

    @Override
    public HttpResponse execute(HttpUriRequest request, HttpContext context) throws IOException {
        return execute(request);
    }

    @Override
    public HttpResponse execute(HttpHost host, HttpRequest request) throws IOException {
        URI uri = URI.create(request.getRequestLine().getUri());
        return send(request, uri.isAbsolute() ? uri : URI.create(host.toURI()).resolve(uri));
    }

    @Override
    public HttpResponse execute(HttpHost host, HttpRequest request, HttpContext context) throws IOException {
        return execute(host, request);
    }

    private static <T> T handled(ResponseHandler<? extends T> handler, HttpResponse r) throws IOException {
        try {
            return handler.handleResponse(r);
        } finally {
            r.getEntity().consumeContent();
        }
    }

    @Override
    public <T> T execute(HttpUriRequest request, ResponseHandler<? extends T> handler) throws IOException {
        return handled(handler, execute(request));
    }

    @Override
    public <T> T execute(HttpUriRequest request, ResponseHandler<? extends T> handler, HttpContext context)
            throws IOException {
        return handled(handler, execute(request));
    }

    @Override
    public <T> T execute(HttpHost host, HttpRequest request, ResponseHandler<? extends T> handler)
            throws IOException {
        return handled(handler, execute(host, request));
    }

    @Override
    public <T> T execute(HttpHost host, HttpRequest request, ResponseHandler<? extends T> handler,
            HttpContext context) throws IOException {
        return handled(handler, execute(host, request));
    }

    @Override
    public HttpParams getParams() {
        return params;
    }

    @Override
    public ClientConnectionManager getConnectionManager() {
        return connections;
    }
}
