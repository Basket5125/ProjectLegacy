package net.ple.tweaks.playmusic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * The proxy's HTTP helper, re-implemented on the engine's upstream client: modern TLS (Conscrypt on old phones),
 * the bundled CA set and the engine's own DNS, so requests to hosts PLE intercepts never loop back into it.
 */
final class HttpClient {

    private static volatile UpstreamClient upstream;

    private HttpClient() {
    }

    static void use(UpstreamClient client) {
        upstream = client;
    }

    private static UpstreamClient client() throws IOException {
        UpstreamClient c = upstream;
        if (c == null) {
            throw new IOException("upstream not ready");
        }
        return c;
    }

    static String postJson(String url, String json, String userAgent) throws IOException {
        return postJson(url, json, userAgent, null);
    }

    static String postJson(String url, String json, String userAgent, Map<String, String> headers)
            throws IOException {
        UpstreamRequest req = UpstreamRequest.postJson(url, json).header("User-Agent", userAgent)
                .header("Accept", "application/json");
        if (headers != null) {
            for (Map.Entry<String, String> h : headers.entrySet()) {
                req.header(h.getKey(), h.getValue());
            }
        }
        UpstreamResponse r = client().execute(req);
        try {
            String body = r.bodyAsString();
            if (r.statusCode() < 200 || r.statusCode() >= 300) {
                throw new IOException("HTTP " + r.statusCode() + " from " + url
                        + (body.length() > 0 ? ": " + (body.length() > 500 ? body.substring(0, 500) : body) : ""));
            }
            return body;
        } finally {
            r.close();
        }
    }

    /** Timeouts are the engine upstream client's (connect 15 s, read 30 s); the arguments are kept for the port. */
    static String postJson(String url, String json, String userAgent, Map<String, String> headers,
            int connectTimeout, int readTimeout) throws IOException {
        return postJson(url, json, userAgent, headers);
    }

    static String getUrl(String url, String userAgent) throws IOException {
        UpstreamResponse r = client().execute(UpstreamRequest.get(url).header("User-Agent", userAgent));
        try {
            if (r.statusCode() < 200 || r.statusCode() >= 300) {
                throw new IOException("HTTP " + r.statusCode() + " from " + url);
            }
            return r.bodyAsString();
        } finally {
            r.close();
        }
    }

    static String getUrl(String url, String userAgent, int connectTimeout, int readTimeout) throws IOException {
        return getUrl(url, userAgent);
    }

    /** Bytes {@code start..end} (inclusive), retried up to three times like the proxy did. */
    static byte[] getRange(String url, long start, long end, String userAgent) throws IOException {
        int expected = (int) (end - start + 1);
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            UpstreamResponse r = null;
            try {
                r = client().execute(UpstreamRequest.get(url).header("User-Agent", userAgent)
                        .header("Range", "bytes=" + start + "-" + end));
                int status = r.statusCode();
                if (status == 401 || status == 403 || status == 404 || status == 416) {
                    throw new RefusedException("HTTP " + status + " for media range");
                }
                if (status != 206 && status != 200) {
                    throw new IOException("HTTP " + status + " for media range");
                }
                InputStream in = r.body();
                if (status == 200 && start > 0) {
                    long skipped = 0;
                    while (skipped < start) {
                        long n = in.skip(start - skipped);
                        if (n <= 0) {
                            throw new IOException("Could not skip to media range");
                        }
                        skipped += n;
                    }
                }
                byte[] data = new byte[expected];
                int read = 0;
                while (read < expected) {
                    int n = in.read(data, read, expected - read);
                    if (n < 0) {
                        break;
                    }
                    read += n;
                }
                if (read != expected) {
                    throw new IOException("Short media range: " + read + "/" + expected);
                }
                return data;
            } catch (RefusedException e) {
                throw e; // the link is refused: asking again only waits
            } catch (IOException e) {
                last = e;
            } finally {
                if (r != null) {
                    r.close();
                }
            }
        }
        throw last;
    }

    /** The server refused the link itself (expired, blocked or cut off); retrying it does not help. */
    static final class RefusedException extends IOException {
        private static final long serialVersionUID = 1L;

        RefusedException(String message) {
            super(message);
        }
    }

    /** {bytes, content type} of a whole resource; null on a non-2xx answer. */
    static Object[] getBytes(String url, String userAgent) throws IOException {
        UpstreamResponse r = client().execute(UpstreamRequest.get(url).header("User-Agent", userAgent));
        try {
            if (r.statusCode() < 200 || r.statusCode() >= 300) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
            InputStream in = r.body();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new Object[] {out.toByteArray(), r.header("Content-Type")};
        } finally {
            r.close();
        }
    }
}
