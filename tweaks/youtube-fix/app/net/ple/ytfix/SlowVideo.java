package net.ple.ytfix;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.util.List;
import java.util.Map;

/**
 * 1080p at 60 fps for a phone whose decoder is made for 30: it falls behind, and the app then shows a still picture.
 * YouTube has no 1080p30 of such a video, so the connection leaves out pictures ({@link HalfRate}).
 */
final class SlowVideo extends HttpURLConnection {
    /** H.264 1080p60. */
    private static final String ITAG = "299";
    private static Boolean slow;

    private final HttpURLConnection c;

    private SlowVideo(URL url, HttpURLConnection c) {
        super(url);
        this.c = c;
    }

    static HttpURLConnection of(URL url, HttpURLConnection c) {
        String link = url.toString();
        boolean is = url.getHost().endsWith(".googlevideo.com")
                && (link.contains("itag=" + ITAG + "&") || link.contains("/itag/" + ITAG + "/"));
        return is && slow() ? new SlowVideo(url, c) : c;
    }

    /** Whether no H.264 decoder of the phone claims level 4.2, which 1080p60 needs. */
    private static synchronized boolean slow() {
        if (slow == null) {
            int best = 0;
            for (int i = 0; i < MediaCodecList.getCodecCount(); i++) {
                MediaCodecInfo codec = MediaCodecList.getCodecInfoAt(i);
                if (codec.isEncoder() || codec.getName().startsWith("OMX.google.")
                        || !java.util.Arrays.asList(codec.getSupportedTypes()).contains("video/avc")) {
                    continue;
                }
                for (MediaCodecInfo.CodecProfileLevel l : codec.getCapabilitiesForType("video/avc").profileLevels) {
                    best = Math.max(best, l.level);
                }
            }
            slow = best < MediaCodecInfo.CodecProfileLevel.AVCLevel42;
            InApp.LOG.info("H.264 level of the decoder: 0x" + Integer.toHexString(best));
        }
        return slow;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new HalfRate(c.getInputStream());
    }

    @Override
    public void connect() throws IOException {
        c.connect();
    }

    @Override
    public void disconnect() {
        c.disconnect();
    }

    @Override
    public boolean usingProxy() {
        return c.usingProxy();
    }

    @Override
    public void setConnectTimeout(int ms) {
        c.setConnectTimeout(ms);
    }

    @Override
    public void setReadTimeout(int ms) {
        c.setReadTimeout(ms);
    }

    @Override
    public void setRequestMethod(String method) throws ProtocolException {
        c.setRequestMethod(method);
    }

    @Override
    public void setDoOutput(boolean on) {
        c.setDoOutput(on);
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        return c.getOutputStream();
    }

    @Override
    public void setRequestProperty(String name, String value) {
        c.setRequestProperty(name, value);
    }

    @Override
    public void addRequestProperty(String name, String value) {
        c.addRequestProperty(name, value);
    }

    @Override
    public int getResponseCode() throws IOException {
        return c.getResponseCode();
    }

    @Override
    public String getResponseMessage() throws IOException {
        return c.getResponseMessage();
    }

    @Override
    public InputStream getErrorStream() {
        return c.getErrorStream();
    }

    @Override
    public String getHeaderField(String name) {
        return c.getHeaderField(name);
    }

    @Override
    public String getHeaderField(int n) {
        return c.getHeaderField(n);
    }

    @Override
    public String getHeaderFieldKey(int n) {
        return c.getHeaderFieldKey(n);
    }

    @Override
    public Map<String, List<String>> getHeaderFields() {
        return c.getHeaderFields();
    }
}
