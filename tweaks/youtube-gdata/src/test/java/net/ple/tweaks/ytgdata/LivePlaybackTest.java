package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Playback straight from YouTube, no Invidious instance: the direct 360p file and the
 * IOS_PRODUCER streams the muxer uses. Talks to the real YouTube, so it runs only with
 * YT_LIVE=1 in the environment.
 */
class LivePlaybackTest {

    private static final String VIDEO = "jNQXAC9IVRw";
    private static final String HD_VIDEO = "dQw4w9WgXcQ";

    @BeforeAll
    static void desktopUpstream() {
        assumeTrue(System.getenv("YT_LIVE") != null, "set YT_LIVE=1 to talk to YouTube");
        Host.upstream = new UpstreamClient() {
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
        };
    }

    /** 360p plays from YouTube's single file when it hands one out, else muxed from its own streams. */
    @Test
    void threeSixtyPlaysWithoutInstance() throws Exception {
        JSONObject player = PlayerLookup.fetchPlaybackPlayer(VIDEO, Config.get(), "360p");
        JSONObject format = PlayerLookup.findProgressive360pFormat(player);
        if (format != null) {
            String url = PlayerLookup.formatUrl(format);
            long length = Long.parseLong(format.optString("contentLength", "0"));
            int status = rangeStatus(url, length > 0 ? (length - 1024) + "-" : "0-1023");
            assertTrue(status == 206 || status == 200, "360p link answered HTTP " + status);
            return;
        }
        InvidiousLookup.Streams streams = InvidiousLookup.streams(VIDEO, Config.get());
        assertNotNull(streams, "no streams at all");
        assertEquals(InvidiousLookup.YOUTUBE, streams.instance, "fell back to an Invidious instance");
        assertNotNull(streams.pair(360), "no 360p pair to mux");
    }

    @Test
    void youtubeOwnStreamsNeedNoInstance() throws Exception {
        InvidiousLookup.Streams streams = InvidiousLookup.streams(VIDEO, Config.get());
        assertNotNull(streams, "no streams at all");
        assertEquals(InvidiousLookup.YOUTUBE, streams.instance, "fell back to an Invidious instance");
        assertTrue(!streams.heights.isEmpty(), "no muxable qualities");
        assertNotNull(streams.pair(720), "no 720p pair");
    }

    /** The whole muxed 360p file of a short video, built from YouTube's streams only. */
    @Test
    void muxedThreeSixtyIsAnMp4() throws Exception {
        assertMuxed(VIDEO, 360, 100000);
    }

    /** 720p from YouTube's own streams, as the proxy plays it (an HD video, a few minutes long). */
    @Test
    void muxedSevenTwentyIsAnMp4() throws Exception {
        InvidiousLookup.Streams streams = InvidiousLookup.streams(HD_VIDEO, Config.get());
        assertNotNull(streams, "no streams at all");
        assertEquals(InvidiousLookup.YOUTUBE, streams.instance, "fell back to an Invidious instance");
        assertTrue(streams.heights.contains(720), "no 720p in " + streams.heights);
        assertMuxed(HD_VIDEO, 720, 5000000);
    }

    private static void assertMuxed(final String video, int height, int minBytes) throws Exception {
        final java.util.Map<String, String> headers = new java.util.HashMap<String, String>();
        headers.put("host", "gdata.youtube.com");
        headers.put("user-agent", "stagefright/1.2 (Linux;Android 4.4.2)");
        final java.util.Map<String, String> parms = new java.util.HashMap<String, String>();
        parms.put("q", String.valueOf(height));
        NanoHTTPD.IHTTPSession session = new NanoHTTPD.IHTTPSession() {
            public java.util.Map<String, String> getHeaders() {
                return headers;
            }

            public java.util.Map<String, String> getParms() {
                return parms;
            }

            public NanoHTTPD.Method getMethod() {
                return NanoHTTPD.Method.GET;
            }

            public String getUri() {
                return "/video/" + video;
            }

            public InputStream getInputStream() {
                return new java.io.ByteArrayInputStream(new byte[0]);
            }
        };
        NanoHTTPD.Response response = new VideoRedirectEndpoint().handle(
                session, new String[] {video}, Config.get(), Ctx.INSTANCE);
        assertNotNull(response.data, "no body (status " + response.status + ")");
        byte[] file = response.data.readAllBytes();
        assertTrue(file.length > minBytes, "muxed file only " + file.length + " bytes");
        assertEquals("ftyp", new String(file, 4, 4, "US-ASCII"));
        String text = new String(file, 0, Math.min(file.length, 200000), "ISO-8859-1");
        int tkhd = text.indexOf("tkhd");
        assertTrue(tkhd > 0, "no track header");
        System.out.println(video + " q=" + height + ": " + file.length + " bytes");
    }

    private static int rangeStatus(String url, String range) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Range", "bytes=" + range);
        try {
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }
}
