/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import net.ple.sdk.json.JsonReader;

public final class DownloadServer {
    private static final String KEY = "download_key";
    private static final int MAX_AT_ONCE = 3;
    private static final int[] PORTS = {38473, 38474, 38475, 0};
    private static TweakContext ctx;
    private static int running;
    private static String secret;
    private static ServerSocket server;
    private static Handler video;

    private DownloadServer() {
    }

    public static synchronized void setUp(TweakContext tweakContext, Handler handler) {
        ctx = tweakContext;
        video = handler;
        if (server != null && !server.isClosed()) {
            return;
        }
        try {
            start();
        } catch (IOException e) {
            ctx.log().warn("Download: the local link could not be opened: " + e);
        }
    }

    public static synchronized void stop() {
        synchronized (DownloadServer.class) {
            if (server != null) {
                try {
                    server.close();
                } catch (IOException e) {
                }
                server = null;
            }
        }
    }

    public static synchronized String linkFor(String str, String str2) throws Exception {
        synchronized (DownloadServer.class) {
            if (ctx != null && video != null && str != null && str.matches("[A-Za-z0-9_-]{11}")) {
                try {
                    if (server == null || server.isClosed()) {
                        start();
                    }
                    return "http://127.0.0.1:" + server.getLocalPort() + "/save/" + str + "?k=" + secret + "&n=" + URLEncoder.encode(fileName(str2, str), "UTF-8");
                } catch (IOException e) {
                    ctx.log().warn("Download: the local link could not be opened: " + e);
                    return null;
                }
            }
            return null;
        }
    }

    private static void start() throws IOException {
        if (secret == null) {
            secret = ctx.storage().get(KEY);
            if (secret == null || secret.length() < 24) {
                byte[] bArr = new byte[16];
                new SecureRandom().nextBytes(bArr);
                StringBuilder sb = new StringBuilder();
                for (byte b : bArr) {
                    sb.append(String.format(Locale.US, "%02x", Integer.valueOf(b & 255)));
                }
                secret = sb.toString();
                ctx.storage().put(KEY, secret);
            }
        }
        InetAddress byAddress = InetAddress.getByAddress(new byte[]{Byte.MAX_VALUE, 0, 0, 1});
        IOException iOException = null;
        for (int i : PORTS) {
            try {
                server = new ServerSocket(i, 8, byAddress);
                break;
            } catch (IOException e) {
                iOException = e;
            }
        }
        if (server == null || server.isClosed()) {
            if (iOException != null) {
                throw iOException;
            }
            throw new IOException("no free port");
        }
        final ServerSocket serverSocket = server;
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!serverSocket.isClosed()) {
                    try {
                        DownloadServer.serveLater(serverSocket.accept());
                    } catch (IOException e2) {
                        return;
                    }
                }
            }
        }, "ple-download");
        thread.setDaemon(true);
        thread.start();
    }

    public static void serveLater(final Socket socket) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    try {
                        DownloadServer.serve(socket);
                        try {
                            socket.close();
                        } catch (IOException e) {
                        }
                    } catch (Throwable th) {
                        try {
                            socket.close();
                        } catch (IOException e2) {
                        }
                        throw th;
                    }
                } catch (Exception e3) {
                    DownloadServer.ctx.log().info("Download: stopped: " + e3.getClass().getSimpleName());
                    try {
                        socket.close();
                    } catch (IOException e4) {
                    }
                }
            }
        }, "ple-download-file");
        thread.setDaemon(true);
        thread.start();
    }

    public static void serve(Socket socket) throws Exception {
        String line;
        socket.setSoTimeout(30000);
        BufferedInputStream bufferedInputStream = new BufferedInputStream(socket.getInputStream());
        OutputStream outputStream = socket.getOutputStream();
        String line2 = line(bufferedInputStream);
        if (line2 != null) {
            String str = null;
            String str2 = null;
            for (int i = 0; i < 64 && (line = line(bufferedInputStream)) != null && line.length() != 0; i++) {
                int indexOf = line.indexOf(58);
                if (indexOf >= 0) {
                    String lowerCase = line.substring(0, indexOf).trim().toLowerCase(Locale.US);
                    if (lowerCase.equals("range")) {
                        str = line.substring(indexOf + 1).trim();
                    }
                    if (lowerCase.equals("host")) {
                        str2 = line.substring(indexOf + 1).trim();
                    }
                }
            }
            String[] split = line2.split(" ");
            boolean z = split.length > 1 && "HEAD".equals(split[0]);
            int localPort = socket.getLocalPort();
            if (split.length < 2 || ((!z && !"GET".equals(split[0])) || (!("127.0.0.1:" + localPort).equals(str2) && !("localhost:" + localPort).equals(str2)))) {
                fail(outputStream, "403 Forbidden", "Not available");
                return;
            }
            int indexOf2 = split[1].indexOf(63);
            String substring = indexOf2 >= 0 ? split[1].substring(0, indexOf2) : split[1];
            String substring2 = indexOf2 >= 0 ? split[1].substring(indexOf2 + 1) : "";
            if (!substring.matches("/save/[A-Za-z0-9_-]{11}") || !secret.equals(param(substring2, "k"))) {
                fail(outputStream, "404 Not Found", "This download link has expired. Open the video again and tap Download.");
                return;
            }
            String substring3 = substring.substring("/save/".length());
            String fileName = fileName(param(substring2, "n"), substring3);
            synchronized (DownloadServer.class) {
                if (running >= 3) {
                    fail(outputStream, "503 Service Unavailable", "Three downloads are already running. Try again later.");
                    return;
                }
                running++;
                try {
                    send(outputStream, substring3, fileName, str, z);
                    synchronized (DownloadServer.class) {
                        running--;
                    }
                } catch (Throwable th) {
                    synchronized (DownloadServer.class) {
                        running--;
                        throw th;
                    }
                }
            }
        }
    }

    private static void send(OutputStream out, String id, String name, String range, boolean head) throws Exception {
        ctx.log().info("Download: preparing " + id);
        Response answer = video.handle(new VideoRequest(id, range, head));
        int status = answer.statusCode();
        InputStream body = answer.body();
        long length = answer.contentLength();
        String contentRange = find(answer.headerList(), "Content-Range");
        String type = find(answer.headerList(), "Content-Type");
        UpstreamResponse upstream = null;
        try {
            if (status == 301 || status == 302 || status == 303 || status == 307) {
                String location = find(answer.headerList(), "Location");
                if (location == null) {
                    fail(out, "502 Bad Gateway", "No file for this video.");
                    return;
                }
                UpstreamRequest request = UpstreamRequest.of(head ? "HEAD" : "GET", location);
                if (range != null) request.header("Range", range);
                upstream = ctx.upstream().execute(request);
                status = upstream.statusCode();
                body = head ? null : upstream.body();
                length = upstream.contentLength();
                if (length < 0 && upstream.header("Content-Length") != null) {
                    length = Long.parseLong(upstream.header("Content-Length").trim());
                }
                contentRange = upstream.header("Content-Range");
                type = upstream.header("Content-Type");
            }
            if (status != 200 && status != 206) {
                ctx.log().warn("Download: no file for " + id + " (" + status + ")");
                fail(out, "502 Bad Gateway", "This video could not be downloaded.");
                return;
            }
            StringBuilder headers = new StringBuilder("HTTP/1.1 ");
            headers.append(status == 206 ? "206 Partial Content" : "200 OK").append("\r\n");
            headers.append("Content-Type: ").append(type != null && type.startsWith("video/") ? clean(type) : "video/mp4")
                    .append("\r\n");
            if (length >= 0) headers.append("Content-Length: ").append(length).append("\r\n");
            if (status == 206 && contentRange != null) {
                headers.append("Content-Range: ").append(clean(contentRange)).append("\r\n");
            }
            headers.append("Content-Disposition: attachment; filename=\"").append(ascii(name, id))
                    .append("\"; filename*=UTF-8''").append(percent(name)).append("\r\n");
            headers.append("Accept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
            out.write(headers.toString().getBytes("UTF-8"));
            if (!head && body != null) {
                byte[] buffer = new byte[32768];
                long sent = 0;
                int read;
                while ((read = body.read(buffer)) >= 0) {
                    out.write(buffer, 0, read);
                    sent += read;
                }
                ctx.log().info("Download: sent " + id + ", " + (sent / 1024) + " KB");
            }
            out.flush();
        } finally {
            if (upstream != null) {
                upstream.close();
            } else if (body != null) {
                body.close();
            }
        }
    }

    static String fileName(String str, String str2) {
        String trim = str != null ? str.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim() : "";
        if (trim.endsWith(".mp4")) {
            trim = trim.substring(0, trim.length() - 4).trim();
        }
        if (trim.length() > 60) {
            trim = trim.substring(0, !Character.isHighSurrogate(trim.charAt(59)) ? 60 : 59).trim();
        }
        while (trim.startsWith(".")) {
            trim = trim.substring(1).trim();
        }
        return (trim.length() != 0 ? trim : str2) + ".mp4";
    }

    private static String ascii(String str, String str2) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < str.length(); i++) {
            char charAt = str.charAt(i);
            if (charAt >= ' ' && charAt < 127 && charAt != '\"' && charAt != '\\') {
                sb.append(charAt);
            }
        }
        String trim = sb.toString().trim();
        return trim.length() > 4 ? trim : str2 + ".mp4";
    }

    private static String percent(String str) throws IOException {
        return URLEncoder.encode(str, "UTF-8").replace("+", "%20").replace("*", "%2A");
    }

    private static String clean(String str) {
        return str.replace("\r", "").replace("\n", "");
    }

    private static String find(List list, String str) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String[] strArr = (String[]) it.next();
            if (strArr[0].equalsIgnoreCase(str)) {
                return strArr[1];
            }
        }
        return null;
    }

    private static String param(String str, String str2) throws IOException {
        for (String str3 : str.split("&")) {
            if (str3.startsWith(str2 + "=")) {
                return URLDecoder.decode(str3.substring(str2.length() + 1), "UTF-8");
            }
        }
        return null;
    }

    private static String line(InputStream inputStream) throws IOException {
        StringBuilder sb = new StringBuilder();
        do {
            int read = inputStream.read();
            if (read >= 0) {
                if (read == 10) {
                    return sb.toString();
                }
                if (read != 13) {
                    sb.append((char) read);
                }
            } else {
                if (sb.length() != 0) {
                    return sb.toString();
                }
                return null;
            }
        } while (sb.length() <= 4096);
        throw new IOException("request line too long");
    }

    private static void fail(OutputStream outputStream, String str, String str2) throws IOException {
        byte[] bytes = str2.getBytes("UTF-8");
        outputStream.write(("HTTP/1.1 " + str + "\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        outputStream.write(bytes);
        outputStream.flush();
    }

    public static final class VideoRequest implements Request {
        private final boolean head;
        private final String id;
        private final String range;

        VideoRequest(String str, String str2, boolean z) {
            this.id = str;
            this.range = str2;
            this.head = z;
        }

        public String method() {
            return !this.head ? "GET" : "HEAD";
        }

        public String host() {
            return "gdata.youtube.com";
        }

        public String scheme() {
            return "http";
        }

        public String path() {
            return "/video/" + this.id;
        }

        public String rawQuery() {
            return "q=360";
        }

        public String queryParam(String str) {
            if ("q".equals(str)) {
                return "360";
            }
            return null;
        }

        public List queryParams(String str) {
            return !"q".equals(str) ? Collections.emptyList() : Collections.singletonList("360");
        }

        public String pathParam(String str) {
            if ("p0".equals(str)) {
                return this.id;
            }
            return null;
        }

        public String header(String str) {
            if ("range".equalsIgnoreCase(str)) {
                return this.range;
            }
            if ("host".equalsIgnoreCase(str)) {
                return host();
            }
            if ("user-agent".equalsIgnoreCase(str)) {
                return "ple-download";
            }
            return null;
        }

        public List headers(String str) {
            String header = header(str);
            return header != null ? Collections.singletonList(header) : Collections.emptyList();
        }

        public List headerNames() {
            ArrayList arrayList = new ArrayList();
            arrayList.add("host");
            arrayList.add("user-agent");
            if (this.range != null) {
                arrayList.add("range");
            }
            return arrayList;
        }

        public long contentLength() {
            return 0L;
        }

        public InputStream body() {
            return new ByteArrayInputStream(new byte[0]);
        }

        public String bodyAsString() {
            return "";
        }

        public JsonReader json() throws IOException {
            return new JsonReader(new InputStreamReader(body(), "UTF-8"));
        }
    }
}
