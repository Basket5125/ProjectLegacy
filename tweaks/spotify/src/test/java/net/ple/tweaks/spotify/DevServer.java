package net.ple.tweaks.spotify;

import java.io.File;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;

/** Runs the access point on a computer for development: DevServer [private key, PKCS#8 DER]. */
public final class DevServer {
    private static final Log LOG = new Log() {
        public void tell(String title, String text) {
            System.out.println(title + ": " + text);
        }

        public void info(String m) {
            System.out.println(System.currentTimeMillis() % 1000000 + " I " + m);
        }

        public void debug(String m) {
            System.out.println("D " + System.currentTimeMillis() % 1000000 + " " + m);
        }
    };
    private static Backend backend;

    static final class JavaWeb implements Web {
        public String postJson(String url, String json, java.util.Map<String, String> headers)
                throws java.io.IOException {
            java.net.HttpURLConnection c = open(url);
            for (java.util.Map.Entry<String, String> h : headers.entrySet()) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            c.getOutputStream().write(Bytes.utf8(json));
            return Bytes.utf8(all(c));
        }

        public byte[] get(String url, String userAgent, String range) throws java.io.IOException {
            java.net.HttpURLConnection c = open(url);
            c.setRequestProperty("User-Agent", userAgent);
            if (range != null) {
                c.setRequestProperty("Range", range);
            }
            return all(c);
        }

        public Answer send(String method, String url, java.util.Map<String, String> headers, byte[] body)
                throws java.io.IOException {
            java.net.HttpURLConnection c = open(url);
            c.setRequestMethod(method);
            for (java.util.Map.Entry<String, String> h : headers.entrySet()) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
            if (body != null) {
                c.setDoOutput(true);
                c.getOutputStream().write(body);
            }
            int status = c.getResponseCode();
            java.io.InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
            return new Answer(status, in == null ? new byte[0] : in.readAllBytes());
        }

        private static java.net.HttpURLConnection open(String url) throws java.io.IOException {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            return c;
        }

        private static byte[] all(java.net.HttpURLConnection c) throws java.io.IOException {
            if (c.getResponseCode() == 403 || c.getResponseCode() == 429) {
                throw new Refused(c.getResponseCode());
            }
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                o.write(b, 0, n);
            }
            return o.toByteArray();
        }
    }

    public static void main(String[] args) throws Exception {
        File home = new File(args[0]).getParentFile();
        JavaWeb web = new JavaWeb();
        Catalog catalog = new Catalog(new YouTube(web, "en", "PL"), new Store(new File(home, "store.txt")));
        backend = new Backend(catalog, new Audio(catalog, web, (kbps, skip) -> new ProcessBuilder(Converter.command("ffmpeg", kbps, skip)).redirectError(ProcessBuilder.Redirect.INHERIT).start(),
                new File(home, "audio"), 200L << 20, LOG), new Covers(catalog, web), home, LOG);
        final PrivateKey key = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(new File(args[0]).toPath())));
        for (final int port : new int[] {4070, 443, 80}) {
            final ServerSocket ss = new ServerSocket(port);
            new Thread(() -> {
                while (true) {
                    try {
                        final Socket s = ss.accept();
                        new Thread(() -> {
                            try {
                                serve(s, key, port);
                            } catch (Exception e) {
                                System.out.println(System.currentTimeMillis() % 1000000 + " " + port + ": " + e);
                            } finally {
                                try {
                                    s.close();
                                } catch (Exception ignored) {
                                }
                            }
                        }).start();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }).start();
        }
        System.out.println("listening");
    }

    private static void http(Socket s) throws Exception {
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream()));
        StringBuilder head = new StringBuilder();
        for (String l = r.readLine(); l != null && l.length() > 0; l = r.readLine()) {
            head.append(l).append(" | ");
        }
        System.out.println("http " + head);
        String[] line = head.toString().split(" ");
        java.util.regex.Matcher img = java.util.regex.Pattern.compile("/(\\d+)/([0-9a-f]{40})[0-9a-f]*").matcher(line[1]);
        byte[] body = img.matches()
                ? backend.covers.get(Bytes.unhex(img.group(2)))
                : Bytes.utf8("{\"ap_list\":[\"mobile-ap.spotify.com:443\"]}");
        s.getOutputStream().write(Bytes.concat(Bytes.utf8("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n"), body));
        s.getOutputStream().flush();
    }

    private static void serve(Socket s, PrivateKey key, int port) throws Exception {
        if (port == 80) {
            http(s);
            return;
        }
        ApConnection c = ApConnection.accept(s.getInputStream(), s.getOutputStream(), key);
        new ApSession(c, backend, LOG).run();
    }
}
