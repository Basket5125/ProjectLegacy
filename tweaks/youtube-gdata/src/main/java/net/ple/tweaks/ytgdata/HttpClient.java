package net.ple.tweaks.ytgdata;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * The proxy's HTTP helper, re-implemented on the PLE engine's upstream client (OkHttp + Conscrypt + bundled CA set +
 * the engine's own DNS, so intercepted hosts never resolve to the engine itself). Same method signatures as the
 * proxy; per-call timeouts are the engine's (connect 15 s, read 30 s). gzip is handled transparently by the client.
 */
final class HttpClient {

    private HttpClient() {
    }

    private static UpstreamClient client() throws IOException {
        UpstreamClient c = Host.upstream;
        if (c == null) {
            throw new IOException("upstream client not available");
        }
        return c;
    }

    static String postJson(String url, String jsonBody, String userAgent) throws IOException {
        return postJson(url, jsonBody, userAgent, null);
    }

    static String postJson(String url, String jsonBody, String userAgent, Map<String, String> headers)
            throws IOException {
        return postJson(url, jsonBody, userAgent, headers, 10000, 15000);
    }

    static String postJson(String url, String jsonBody, String userAgent, Map<String, String> headers,
            int connectTimeout, int readTimeout) throws IOException {
        UpstreamRequest req = UpstreamRequest.post(url, "application/json; charset=UTF-8", jsonBody.getBytes("UTF-8"))
                .header("Accept", "application/json");
        addHeaders(req, userAgent, headers);
        return text(req, url);
    }

    static String getUrl(String url, String userAgent) throws IOException {
        return getUrl(url, userAgent, 10000, 15000);
    }

    static String getUrl(String url, String userAgent, int connectTimeout, int readTimeout) throws IOException {
        UpstreamRequest req = UpstreamRequest.get(url);
        addHeaders(req, userAgent, null);
        return text(req, url);
    }

    /** Opens {@code url} for streaming (optionally with a Range header); the caller closes the response. */
    static UpstreamResponse open(String url, String range, String userAgent) throws IOException {
        UpstreamRequest req = UpstreamRequest.get(url);
        addHeaders(req, userAgent, null);
        if (range != null && range.length() > 0) {
            req.header("Range", range);
        }
        return client().execute(req);
    }

    /** HTTP status of the first byte of {@code url} (Range 0-0), or -1 when the request fails. */
    static int probe(String url, String userAgent) {
        try {
            UpstreamRequest req = UpstreamRequest.get(url);
            addHeaders(req, userAgent, null);
            req.header("Range", "bytes=0-0");
            UpstreamResponse r = client().execute(req);
            try {
                return r.statusCode();
            } finally {
                r.close();
            }
        } catch (IOException e) {
            return -1;
        }
    }

    /** GET with a {@code Cookie} header, for the signed-in session's own requests (YouTubeAuth). */
    static String getUrl(String url, String userAgent, String cookie) throws IOException {
        UpstreamRequest req = UpstreamRequest.get(url);
        java.util.Map<String, String> headers = new java.util.HashMap<String, String>();
        if (cookie != null && cookie.length() > 0) {
            headers.put("Cookie", cookie);
        }
        addHeaders(req, userAgent, headers);
        return text(req, url);
    }

    static byte[] postBytes(String url, byte[] body, String userAgent, String contentType, int connectTimeout,
            int readTimeout) throws IOException {
        UpstreamRequest req = UpstreamRequest.post(url, contentType, body);
        addHeaders(req, userAgent, null);
        UpstreamResponse r = client().execute(req);
        try {
            byte[] bytes = readAll(r.body());
            if (r.statusCode() < 200 || r.statusCode() >= 300) {
                throw new IOException("HTTP " + r.statusCode() + " from " + url);
            }
            return bytes;
        } finally {
            r.close();
        }
    }

    static String findInUrl(String url, Pattern pattern, String userAgent) throws IOException {
        UpstreamRequest req = UpstreamRequest.get(url);
        addHeaders(req, userAgent, null);
        UpstreamResponse r = client().execute(req);
        try {
            if (r.statusCode() < 200 || r.statusCode() >= 300) {
                throw new IOException("HTTP " + r.statusCode() + " from " + url);
            }
            Reader reader = new InputStreamReader(r.body(), "UTF-8");
            char[] buffer = new char[1 << 16];
            StringBuilder window = new StringBuilder(1 << 17);
            int read;
            while ((read = reader.read(buffer)) > 0) {
                window.append(buffer, 0, read);
                Matcher match = pattern.matcher(window);
                if (match.find()) {
                    return match.group(1);
                }
                if (window.length() > 1 << 16) {
                    window.delete(0, window.length() - 4096);
                }
            }
            return "";
        } finally {
            r.close();
        }
    }

    static byte[] getRange(String url, long start, long end, String userAgent) throws IOException {
        int expected = (int) (end - start + 1);
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            UpstreamResponse r = null;
            try {
                UpstreamRequest req = UpstreamRequest.get(url).header("Range", "bytes=" + start + "-" + end);
                addHeaders(req, userAgent, null);
                r = client().execute(req);
                int status = r.statusCode();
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
            } catch (IOException error) {
                last = error;
            } finally {
                if (r != null) {
                    r.close();
                }
            }
        }
        throw last;
    }

    private static void addHeaders(UpstreamRequest req, String userAgent, Map<String, String> headers) {
        if (userAgent != null && userAgent.length() > 0) {
            req.header("User-Agent", userAgent);
        }
        if (headers != null) {
            for (Map.Entry<String, String> h : headers.entrySet()) {
                String name = h.getKey();
                // The engine's client manages compression and framing itself.
                if (name.equalsIgnoreCase("Accept-Encoding") || name.equalsIgnoreCase("Content-Length")
                        || name.equalsIgnoreCase("Host") || name.equalsIgnoreCase("Connection")) {
                    continue;
                }
                if (h.getValue() != null && h.getValue().length() > 0) {
                    req.header(name, h.getValue());
                }
            }
        }
    }

    private static String text(UpstreamRequest req, String url) throws IOException {
        UpstreamResponse r = client().execute(req);
        try {
            String body = new String(readAll(r.body()), "UTF-8");
            int status = r.statusCode();
            if (status < 200 || status >= 300) {
                String details = body.length() > 500 ? body.substring(0, 500) : body;
                throw new IOException("HTTP " + status + " from " + url + (details.length() == 0 ? "" : ": " + details));
            }
            return body;
        } finally {
            r.close();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** Cache file under {@code cacheDir}, or null when there is no disk cache (callers then skip caching). */
    static File cacheFile(File cacheDir, String subdir, String key) {
        if (cacheDir == null) {
            return null;
        }
        File dir = new File(cacheDir, subdir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, key.replaceAll("[^a-zA-Z0-9_-]", "_") + ".json");
    }

    static boolean isFresh(File f, long maxAgeMs) {
        return f != null && f.exists() && (System.currentTimeMillis() - f.lastModified() < maxAgeMs);
    }

    static String readFile(File f) throws IOException {
        return new String(readBytes(f), "UTF-8");
    }

    static void writeFeedCache(File f, String content, boolean complete, long maxAgeMs) {
        if (f == null) {
            return;
        }
        try {
            writeFile(f, content);
            if (!complete) {
                f.setLastModified(System.currentTimeMillis() - maxAgeMs - 1000);
            }
        } catch (IOException ignored) {
            // cache is best effort
        }
    }

    static byte[] readBytes(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            return readAll(in);
        } finally {
            in.close();
        }
    }

    static void writeBytes(File f, byte[] content) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(content);
        } finally {
            out.close();
        }
    }

    static void writeFile(File f, String content) throws IOException {
        if (f == null) {
            return;
        }
        writeBytes(f, content.getBytes("UTF-8"));
    }
}
