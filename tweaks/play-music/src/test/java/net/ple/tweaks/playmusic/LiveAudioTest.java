package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import net.ple.sdk.json.JsonReader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Songs straight from YouTube, no Invidious: the player lookup, the whole download and the classic MP4. Talks to
 * the real YouTube, so it runs only with YT_LIVE=1 in the environment.
 */
class LiveAudioTest {

    @BeforeAll
    static void desktopUpstream() {
        assumeTrue(System.getenv("YT_LIVE") != null, "set YT_LIVE=1 to talk to YouTube");
        HttpClient.use(new UpstreamClient() {
            @Override
            public UpstreamResponse execute(UpstreamRequest request) throws IOException {
                final HttpURLConnection c = (HttpURLConnection) new URL(request.url()).openConnection();
                c.setRequestMethod(request.method());
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                for (String[] h : request.headerList()) c.addRequestProperty(h[0], h[1]);
                if (request.hasBody()) {
                    c.setDoOutput(true);
                    if (request.contentType() != null) c.setRequestProperty("Content-Type", request.contentType());
                    InputStream in = request.bodyStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) c.getOutputStream().write(buf, 0, n);
                }
                final int status = c.getResponseCode();
                return new UpstreamResponse() {
                    public int statusCode() {
                        return status;
                    }

                    public String header(String name) {
                        return c.getHeaderField(name);
                    }

                    public List<String> headers(String name) {
                        List<String> v = c.getHeaderFields().get(name);
                        return v == null ? new ArrayList<String>() : v;
                    }

                    public List<String> headerNames() {
                        return new ArrayList<String>(c.getHeaderFields().keySet());
                    }

                    public long contentLength() {
                        return c.getContentLengthLong();
                    }

                    public InputStream body() throws IOException {
                        return status >= 400 ? c.getErrorStream() : c.getInputStream();
                    }

                    public String bodyAsString() throws IOException {
                        InputStream in = body();
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                        return out.toString("UTF-8");
                    }

                    public JsonReader json() {
                        throw new UnsupportedOperationException();
                    }

                    public void close() {
                        c.disconnect();
                    }
                };
            }
        });
    }


    @Test
    void songsBuildFromYouTube() throws Exception {
        for (String id : new String[] {"dQw4w9WgXcQ", "kJQP7kiw5Fk", "fJ9rUzIMcZQ"}) {
            Mp4Mux.Plan plan = GpmStream.build(id, new Config(null));
            assertTrue(plan.length > 1024 * 1024, id + ": only " + plan.length + " bytes");
            InputStream in = Mp4Mux.open(plan, 0);
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) total += n;
            assertTrue(total == plan.length, id + ": read " + total + " of " + plan.length);
            System.out.println(id + ": " + plan.length / 1024 + " KB classic MP4");
        }
    }
}
