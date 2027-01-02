package net.ple.ytfix;

import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.RawStreamHandler;
import net.ple.sdk.RootAccess;
import net.ple.sdk.Router;
import net.ple.sdk.Settings;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import net.ple.sdk.json.JsonReader;

/** What PLE gives YouTube (GData) Revival, for the same code running inside the app. */
final class InApp implements TweakContext, Settings, UpstreamClient, KeyValueStore {
    static final Logger LOG = new Logger() {
        private static final String TAG = "YouTubeFix";

        @Override
        public void debug(String m) {
            Log.d(TAG, m);
        }

        @Override
        public void info(String m) {
            Log.i(TAG, m);
        }

        @Override
        public void warn(String m) {
            Log.w(TAG, m);
        }

        @Override
        public void warn(String m, Throwable e) {
            Log.w(TAG, m, e);
        }

        @Override
        public void error(String m) {
            Log.e(TAG, m);
        }

        @Override
        public void error(String m, Throwable e) {
            Log.e(TAG, m, e);
        }
    };

    private final Net net;
    /** Switches of the tweak, written by it next to the jar. */
    private final Properties switches = new Properties();
    private final Map<String, String> kept = new ConcurrentHashMap<String, String>();

    InApp(Net net) {
        this.net = net;
        try {
            InputStream in = new FileInputStream("/data/local/ple/youtube-fix.conf");
            try {
                switches.load(in);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            LOG.warn("no settings, everything as it comes: " + e);
        }
    }

    @Override
    public UpstreamResponse execute(UpstreamRequest request) throws IOException {
        final HttpURLConnection c = net.direct(request.url());
        c.setRequestMethod(request.method());
        for (String[] h : request.headerList()) {
            c.addRequestProperty(h[0], h[1]);
        }
        if (request.hasBody()) {
            if (request.contentType() != null) {
                c.setRequestProperty("Content-Type", request.contentType());
            }
            c.setDoOutput(true);
            OutputStream out = c.getOutputStream();
            InputStream in = request.bodyStream();
            byte[] b = new byte[8192];
            for (int n = in.read(b); n >= 0; n = in.read(b)) {
                out.write(b, 0, n);
            }
            out.close();
        }
        final int status = c.getResponseCode();
        final InputStream body = status >= 400 ? c.getErrorStream() : c.getInputStream();
        return new Got(c, status, body == null ? new java.io.ByteArrayInputStream(new byte[0]) : body);
    }

    private static final class Got implements UpstreamResponse {
        private final HttpURLConnection c;
        private final int status;
        private final InputStream body;

        Got(HttpURLConnection c, int status, InputStream body) {
            this.c = c;
            this.status = status;
            this.body = body;
        }

        @Override
        public int statusCode() {
            return status;
        }

        @Override
        public String header(String name) {
            return c.getHeaderField(name);
        }

        @Override
        public List<String> headers(String name) {
            for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
                if (name.equalsIgnoreCase(h.getKey())) {
                    return h.getValue();
                }
            }
            return Collections.emptyList();
        }

        @Override
        public List<String> headerNames() {
            List<String> names = new ArrayList<String>(c.getHeaderFields().keySet());
            names.remove(null);
            return names;
        }

        @Override
        public long contentLength() {
            String n = c.getHeaderField("Content-Length");
            return n == null ? -1 : Long.parseLong(n.trim());
        }

        @Override
        public InputStream body() {
            return new FilterInputStream(body) {
                @Override
                public void close() {
                    Got.this.close();
                }
            };
        }

        @Override
        public String bodyAsString() throws IOException {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n = body.read(b); n >= 0; n = body.read(b)) {
                all.write(b, 0, n);
            }
            return all.toString("UTF-8");
        }

        @Override
        public JsonReader json() throws IOException {
            return new JsonReader(new java.io.StringReader(bodyAsString()));
        }

        @Override
        public void close() {
            try {
                // Read to the end, Android keeps the connection for the next request.
                if (body.read() >= 0) {
                    c.disconnect();
                }
                body.close();
            } catch (IOException e) {
                c.disconnect();
            }
        }
    }

    @Override
    public String getString(String key) {
        if (key.equals("playback_mode")) {
            return "direct";
        }
        if (key.equals("phone_account")) {
            return "true";
        }
        throw new IllegalArgumentException(key); // the code's own default
    }

    @Override
    public boolean getBoolean(String key) {
        if (switches.containsKey(key)) {
            return Boolean.parseBoolean(switches.getProperty(key));
        }
        throw new IllegalArgumentException(key);
    }

    @Override
    public long getLong(String key) {
        throw new IllegalArgumentException(key);
    }

    @Override
    public boolean isSet(String key) {
        return key.equals("playback_mode") || switches.containsKey(key);
    }

    @Override
    public String get(String key) {
        return kept.get(key);
    }

    @Override
    public void put(String key, String value) {
        kept.put(key, value);
    }

    @Override
    public void remove(String key) {
        kept.remove(key);
    }

    @Override
    public Set<String> keys() {
        return kept.keySet();
    }

    @Override
    public Router router() {
        return net;
    }

    @Override
    public Settings settings() {
        return this;
    }

    @Override
    public KeyValueStore storage() {
        return this;
    }

    @Override
    public Logger log() {
        return LOG;
    }

    @Override
    public UpstreamClient upstream() {
        return this;
    }

    @Override
    public int deviceSdkInt() {
        return android.os.Build.VERSION.SDK_INT;
    }

    @Override
    public boolean isFeatureEnabled(String featureId) {
        return false;
    }

    @Override
    public RootAccess root(String featureId) {
        return null;
    }

    @Override
    public void observePassthrough(String host, PassthroughObserver observer) {
    }

    @Override
    public boolean notifyUser(String title, String text, String url) {
        return false;
    }

    @Override
    public void handleRawStream(String host, RawStreamHandler handler) {
    }

    @Override
    public File dataDir() {
        return new File(System.getProperty("java.io.tmpdir"));
    }

    @Override
    public String installedPackagePath(String packageName) {
        return null;
    }
}
