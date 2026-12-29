package net.ple.tweaks.whatsapp;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.ple.sdk.Logger;

/**
 * Runs the WhatsappLegacy app's bundled {@code engine-armv7} (ADR-0018 §4): extracted from the <b>installed</b> APK
 * (never redistributed), started unmodified with the same arguments and environment as
 * {@code org.legacychat.local.EngineService}, restarted when it exits, stopped on disable. Its local HTTP API is
 * reached with {@link #call}.
 */
final class EngineHelper {

    /** WhatsappLegacy package names known to ship {@code assets/engine-armv7}. */
    static final String[] LEGACY_PACKAGES = {"org.legacychat.local.mediatest.fix", "org.legacychat.local.mediatest",
        "org.legacychat.local"};

    interface Listener {
        void onReady();

        /** One {@code NEW_MESSAGE} event; {@code json} is the raw object (contains message text: never log it). */
        void onNewMessage(String json);

        /** One {@code CALL_EVENT}: somebody calls, or called ({@code answerable} false). Holds a number and a name. */
        void onCall(String json);

        /** One {@code CALL_UPDATE}: a call changed its state. */
        void onCallUpdate(String json);
    }

    interface PathLookup {
        String installedPackagePath(String packageName);
    }

    private final PathLookup lookup;
    private final File home;
    private final String token;
    private final Logger log;
    private final Listener listener;
    private volatile boolean stopped;
    private volatile Process process;
    private volatile int port;
    private volatile boolean ready;
    private Thread thread;

    EngineHelper(PathLookup lookup, File home, String token, Logger log, Listener listener) {
        this.lookup = lookup;
        this.home = home;
        this.token = token;
        this.log = log;
        this.listener = listener;
    }

    static String newToken() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    /**
     * The zip that holds {@code assets/engine-armv7}: the tweak's own package when the engine was packed into it
     * (tweaks/whatsapp/native/build-engine.sh), else the installed WhatsappLegacy APK, else null.
     */
    String engineSource() {
        java.net.URL url = EngineHelper.class.getClassLoader().getResource("assets/engine-armv7");
        if (url != null && "jar".equals(url.getProtocol())) {
            String path = url.getPath(); // file:/data/.../code.jar!/assets/engine-armv7
            int bang = path.indexOf("!/");
            if (path.startsWith("file:") && bang > 0) {
                try {
                    return java.net.URLDecoder.decode(path.substring("file:".length(), bang), "UTF-8");
                } catch (java.io.UnsupportedEncodingException e) {
                    // UTF-8 always exists
                }
            }
        }
        return legacyApk();
    }

    /** Finds the installed WhatsappLegacy APK, or null. */
    String legacyApk() {
        for (String pkg : LEGACY_PACKAGES) {
            String path = lookup.installedPackagePath(pkg);
            if (path != null) {
                return path;
            }
        }
        return null;
    }

    synchronized void start() {
        if (thread != null) {
            return;
        }
        stopped = false;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                superviseLoop();
            }
        }, "ple-whatsapp-engine");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        stopped = true;
        ready = false;
        Process p = process;
        if (p != null) {
            p.destroy();
        }
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    boolean isReady() {
        return ready;
    }

    private void superviseLoop() {
        long backoff = 5000L;
        while (!stopped) {
            long started = System.currentTimeMillis();
            try {
                runOnce();
            } catch (IOException e) {
                log.warn("whatsapp: engine helper: " + e.getMessage());
            }
            ready = false;
            if (stopped) {
                return;
            }
            backoff = System.currentTimeMillis() - started > 120000L ? 5000L : Math.min(backoff * 2, 300000L);
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void runOnce() throws IOException {
        String apk = engineSource();
        if (apk == null) {
            throw new IOException("no engine: neither packed into the tweak nor WhatsappLegacy installed");
        }
        File bin = new File(home, "bin");
        File engine = new File(bin, "engine-armv7");
        File certs = new File(bin, "ca-bundle.crt");
        extract(apk, "assets/engine-armv7", engine);
        extract(apk, "assets/ca-bundle.crt", certs);
        if (!engine.setExecutable(true, true)) {
            throw new IOException("cannot mark the engine executable");
        }
        File data = new File(home, "engine");
        File tmp = new File(home, "tmp");
        data.mkdirs();
        tmp.mkdirs();
        port = freePort();
        List<String> cmd = new ArrayList<String>();
        cmd.add(engine.getAbsolutePath());
        cmd.add("-data");
        cmd.add(data.getAbsolutePath());
        cmd.add("-listen");
        cmd.add("127.0.0.1:" + port);
        cmd.add("-dns");
        cmd.add(dnsServers());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(data);
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        env.put("LEGACYCHAT_TOKEN", token);
        env.put("SSL_CERT_FILE", certs.getAbsolutePath());
        env.put("GOMEMLIMIT", "96MiB");
        env.put("GOMAXPROCS", "2");
        env.put("TMPDIR", tmp.getAbsolutePath());
        Process p = pb.start();
        process = p;
        if (stopped) {
            // stop() ran while the engine was being extracted: never leave an orphan engine running.
            p.destroy();
            process = null;
            return;
        }
        log.info("whatsapp: engine helper started");
        try {
            BufferedReader lines = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.equals("ENGINE_READY") || line.startsWith("ENGINE_READY ")) {
                    ready = true;
                    log.info("whatsapp: engine helper ready");
                    listener.onReady();
                } else if (line.startsWith("NEW_MESSAGE ")) {
                    listener.onNewMessage(line.substring("NEW_MESSAGE ".length()));
                } else if (line.startsWith("CALL_EVENT ")) {
                    listener.onCall(line.substring("CALL_EVENT ".length()));
                } else if (line.startsWith("CALL_UPDATE ")) {
                    listener.onCallUpdate(line.substring("CALL_UPDATE ".length()));
                }
                // Other lines (Go logs) may contain numbers or text: never copied to PLE's log.
            }
        } finally {
            p.destroy();
            process = null;
            int code = -1;
            try {
                code = p.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            log.info("whatsapp: engine helper exited (" + code + ")");
        }
    }

    /** Copies one APK entry unless the copy is already current (same size and newer than the APK). */
    private static void extract(String apk, String entryName, File to) throws IOException {
        File apkFile = new File(apk);
        ZipFile zip = new ZipFile(apkFile);
        try {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null) {
                throw new IOException(apkFile.getName() + " has no " + entryName);
            }
            if (to.isFile() && to.length() == entry.getSize() && to.lastModified() >= apkFile.lastModified()) {
                return;
            }
            File parent = to.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("cannot create " + parent);
            }
            File partial = new File(parent, to.getName() + ".part");
            InputStream in = zip.getInputStream(entry);
            OutputStream out = new FileOutputStream(partial);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
                in.close();
            }
            if (!partial.renameTo(to)) {
                throw new IOException("cannot install " + to.getName());
            }
        } finally {
            zip.close();
        }
    }

    private static int freePort() throws IOException {
        ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        try {
            return s.getLocalPort();
        } finally {
            s.close();
        }
    }

    /** As {@code org.legacychat.local.NetworkDns.servers}: the phone's DNS servers, then 1.1.1.1 and 8.8.8.8. */
    static String dnsServers() {
        List<String> servers = new ArrayList<String>();
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class);
            for (int i = 1; i <= 4; i++) {
                addDns(servers, (String) get.invoke(null, "net.dns" + i));
            }
        } catch (Exception e) {
            // Not on Android (tests) or hidden API unavailable: fall back to the public resolvers below.
        }
        addDns(servers, "1.1.1.1");
        addDns(servers, "8.8.8.8");
        StringBuilder sb = new StringBuilder();
        for (String s : servers) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private static void addDns(List<String> servers, String ip) {
        if (ip == null || ip.length() == 0 || !ip.matches("[0-9a-fA-F:.]+")) {
            return;
        }
        String entry = ip.indexOf(':') >= 0 ? "[" + ip + "]:53" : ip + ":53";
        if (!servers.contains(entry)) {
            servers.add(entry);
        }
    }

    /** Opens the sound and video stream of a call: frames of type, length and data, both ways. */
    java.net.Socket openCallMedia(String callId) throws IOException {
        if (!ready) {
            throw new IOException("engine helper not ready");
        }
        if (!callId.matches("[A-Za-z0-9%._-]{1,128}")) {
            throw new IOException("bad call id");
        }
        java.net.Socket s = new java.net.Socket();
        boolean ok = false;
        try {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 5000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            s.getOutputStream().write(("GET /call-media?id=" + callId + "&video=1 HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer "
                    + token + "\r\nConnection: Upgrade\r\nUpgrade: legacy-call\r\n\r\n").getBytes("US-ASCII"));
            // Byte by byte: the first sound may follow the header at once and must stay in the stream.
            StringBuilder head = new StringBuilder();
            InputStream in = s.getInputStream();
            while (head.indexOf("\r\n\r\n") < 0) {
                int c = in.read();
                if (c < 0 || head.length() > 8192) {
                    throw new IOException("engine closed the call stream");
                }
                head.append((char) c);
            }
            if (!head.toString().startsWith("HTTP/1.1 101")) {
                throw new IOException("engine /call-media -> " + head.substring(0, head.indexOf("\r\n")));
            }
            s.setSoTimeout(0);
            ok = true;
            return s;
        } finally {
            if (!ok) {
                s.close();
            }
        }
    }

    /** GETs raw bytes (an image) from the engine's local API; null on 404 / no content. */
    byte[] callBytes(String path) throws IOException {
        if (!ready) {
            throw new IOException("engine helper not ready");
        }
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            int code = c.getResponseCode();
            if (code == 404 || code == 204) {
                return null;
            }
            if (code >= 400) {
                throw new IOException("engine " + path.replaceAll("\\?.*", "") + " -> HTTP " + code);
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                buf.write(b, 0, n);
            }
            in.close();
            return buf.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    /** POSTs raw bytes (a file to send) to the engine's local API. Returns the response body. */
    String postBytes(String path, byte[] data) throws IOException {
        if (!ready) {
            throw new IOException("engine helper not ready");
        }
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(120000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setFixedLengthStreamingMode(data.length);
            OutputStream out = c.getOutputStream();
            out.write(data);
            out.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            if (in != null) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
                in.close();
            }
            if (code >= 400) {
                throw new IOException("engine " + path.replaceAll("\\?.*", "") + " -> HTTP " + code);
            }
            return buf.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Calls the engine's local API; a non-null {@code jsonBody} makes it a POST. Returns the response body. */
    String call(String path, String jsonBody) throws IOException {
        return call(path, jsonBody, 30000);
    }

    String call(String path, String jsonBody, int timeoutMs) throws IOException {
        if (!ready) {
            throw new IOException("engine helper not ready");
        }
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (jsonBody != null) {
                byte[] body = jsonBody.getBytes("UTF-8");
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(body.length);
                OutputStream out = c.getOutputStream();
                out.write(body);
                out.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            if (in != null) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
                in.close();
            }
            if (code >= 400) {
                throw new IOException("engine " + path.replaceAll("\\?.*", "") + " -> HTTP " + code);
            }
            return buf.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
