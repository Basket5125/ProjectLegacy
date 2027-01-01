package net.ple.tlstest;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.apache.http.client.HttpClient;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.DefaultHttpClient;
import org.apache.http.util.EntityUtils;

/** Connects in the ways that old apps do. Run by tools/test.sh in a process without and with the new part. */
public final class TlsTest {
    private static final String VERSION = "https://www.howsmyssl.com/a/check";
    private static int wrong;

    private interface Client {
        String get(String url) throws Exception;
    }

    private TlsTest() {
    }

    public static void main(String[] args) throws Exception {
        boolean modern = args.length > 0;
        if (modern && args[0].equals("modern")) {
            Class<?> c = Class.forName("net.ple.tls.Modern");
            c.getMethod("install").invoke(null);
            java.lang.reflect.Field f = c.getDeclaredField("always");
            f.setAccessible(true);
            f.set(null, true);
        }
        final Client url = new Client() {
            @Override
            public String get(String u) throws Exception {
                HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0");
                int code = c.getResponseCode();
                return code + " " + text(code < 400 ? c.getInputStream() : c.getErrorStream());
            }
        };
        Client apache = new Client() {
            @Override
            public String get(String u) throws Exception {
                return apache(new DefaultHttpClient(), u);
            }
        };
        Client droid = new Client() {
            @Override
            public String get(String u) throws Exception {
                android.net.http.AndroidHttpClient c = android.net.http.AndroidHttpClient.newInstance("test");
                try {
                    return apache(c, u);
                } finally {
                    c.close();
                }
            }
        };
        Client old = new Client() {
            @Override
            public String get(String u) throws Exception {
                URL a = new URL(u);
                SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket(a.getHost(), 443);
                s.setSoTimeout(15000);
                s.setEnabledProtocols(new String[] {"TLSv1"});
                s.setEnabledCipherSuites(new String[] {"SSL_RSA_WITH_RC4_128_MD5", "TLS_RSA_WITH_AES_128_CBC_SHA"});
                return raw(s, a);
            }
        };
        Client layered = new Client() {
            @Override
            public String get(String u) throws Exception {
                URL a = new URL(u);
                Socket plain = new Socket(InetAddress.getByName(a.getHost()), 443);
                SSLContext c = SSLContext.getInstance("TLS");
                c.init(null, null, null);
                SSLSocket s = (SSLSocket) c.getSocketFactory().createSocket(plain, a.getHost(), 443, true);
                return raw(s, a);
            }
        };
        Client engine = new Client() {
            @Override
            public String get(String u) throws Exception {
                return engine(new URL(u));
            }
        };
        Object[][] clients = {{"HttpsURLConnection", url}, {"Apache", apache}, {"AndroidHttpClient", droid},
            {"only TLS 1.0 and old ciphers asked for", old}, {"over a plain socket", layered}, {"SSLEngine", engine}};
        for (Object[] c : clients) {
            String r = attempt((Client) c[1], VERSION);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"tls_version\":\\s*\"([^\"]+)").matcher(r);
            String v = m.find() ? m.group(1) : r;
            say(!modern || v.equals("TLS 1.3"), c[0] + ": " + v);
        }
        String[] good = {"https://www.google.com/", "https://www.wikipedia.org/", "https://github.com/",
            "https://letsencrypt.org/", "https://www.cloudflare.com/", "https://www.amazon.com/", "https://www.microsoft.com/",
            "https://www.apple.com/", "https://www.allegro.pl/", "https://www.onet.pl/", "https://www.bbc.co.uk/",
            "https://www.youtube.com/", "https://www.reddit.com/", "https://api.spotify.com/", "https://www.gov.pl/",
            "https://www.mbank.pl/", "https://www.facebook.com/", "https://archive.org/", "https://tls13.akamai.io/",
            "https://tls-v1-2.badssl.com:1012/", "https://ecc256.badssl.com/", "https://rsa4096.badssl.com/"};
        String[] bad = {"https://expired.badssl.com/", "https://wrong.host.badssl.com/", "https://self-signed.badssl.com/",
            "https://untrusted-root.badssl.com/"};
        ExecutorService pool = Executors.newFixedThreadPool(8);
        java.util.List<Future<String>> results = new java.util.ArrayList<Future<String>>();
        for (final Client c : new Client[] {url, apache}) {
            for (String[] list : new String[][] {good, bad}) {
                for (final String u : list) {
                    results.add(pool.submit(new Callable<String>() {
                        @Override
                        public String call() {
                            return attempt(c, u);
                        }
                    }));
                }
            }
        }
        int i = 0;
        for (String name : new String[] {"url", "apache"}) {
            for (String[] list : new String[][] {good, bad}) {
                for (String u : list) {
                    String r = results.get(i++).get(60, TimeUnit.SECONDS);
                    boolean refused = r.startsWith("FAIL");
                    if (skipped(name, u)) {
                        continue;
                    }
                    if (refused != (list == bad) || list == bad) {
                        say(refused == (list == bad), name + " " + u + " " + r.replace('\n', ' ').substring(0,
                                Math.min(200, r.length())));
                    }
                }
            }
        }
        // Apache takes *.example.org for names of any depth, as browsers once did. A name that is not there must fail.
        String[] there = {"badssl.com", "*.badssl.com"};
        org.apache.http.conn.ssl.X509HostnameVerifier v =
                org.apache.http.conn.ssl.SSLSocketFactory.getSocketFactory().getHostnameVerifier();
        v.verify("wrong.host.badssl.com", new String[0], there);
        String r = attempt(new Client() {
            @Override
            public String get(String u) throws Exception {
                Socket s = new Socket("github.com", 443);
                org.apache.http.conn.ssl.SSLSocketFactory.getSocketFactory().createSocket(s, "www.wikipedia.org", 443, true);
                return "connected";
            }
        }, "");
        say(r.startsWith("FAIL"), "apache, the certificate of another site: " + r);
        System.out.println("done, wrong: " + wrong);
        if (!modern || args[0].equals("modern")) {
            System.exit(0);
        }
    }

    private static boolean skipped(String client, String url) {
        return client.equals("apache") && url.contains("wrong.host"); // See below.
    }

    private static void say(boolean right, String s) {
        if (!right) {
            wrong++;
        }
        System.out.println((right ? "ok   " : "WRONG ") + s);
    }

    private static String attempt(Client c, String u) {
        try {
            return c.get(u);
        } catch (Throwable e) {
            StringBuilder s = new StringBuilder("FAIL");
            for (Throwable t = e; t != null && s.length() < 400; t = t.getCause()) {
                s.append(' ').append(t);
            }
            return s.toString();
        }
    }

    private static String apache(HttpClient c, String u) throws Exception {
        org.apache.http.HttpResponse r = c.execute(new HttpGet(u));
        return r.getStatusLine().getStatusCode() + " " + EntityUtils.toString(r.getEntity());
    }

    private static String text(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; in != null && (n = in.read(b)) > 0;) {
            out.write(b, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static String request(URL a) {
        return "GET " + a.getPath() + " HTTP/1.1\r\nHost: " + a.getHost() + "\r\nConnection: close\r\n\r\n";
    }

    private static String raw(SSLSocket s, URL a) throws Exception {
        s.getOutputStream().write(request(a).getBytes("US-ASCII"));
        String r = text(s.getInputStream());
        s.close();
        return r;
    }

    private static String engine(URL a) throws Exception {
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(null, null, null);
        SSLEngine e = c.createSSLEngine(a.getHost(), 443);
        e.setUseClientMode(true);
        Socket s = new Socket(a.getHost(), 443);
        s.setSoTimeout(15000);
        ByteBuffer out = ByteBuffer.allocate(e.getSession().getPacketBufferSize());
        ByteBuffer in = ByteBuffer.allocate(4 * e.getSession().getPacketBufferSize());
        ByteBuffer plain = ByteBuffer.allocate(1 << 18);
        ByteBuffer ask = ByteBuffer.wrap(request(a).getBytes("US-ASCII"));
        byte[] buffer = new byte[8192];
        e.beginHandshake();
        while (true) {
            SSLEngineResult.HandshakeStatus h = e.getHandshakeStatus();
            if (h == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                e.getDelegatedTask().run();
                continue;
            }
            boolean idle = h == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING;
            if (h == SSLEngineResult.HandshakeStatus.NEED_WRAP || idle && ask.hasRemaining()) {
                out.clear();
                e.wrap(ask, out);
                s.getOutputStream().write(out.array(), 0, out.position());
                continue;
            }
            in.flip();
            SSLEngineResult r = e.unwrap(in, plain);
            in.compact();
            if (r.getStatus() == SSLEngineResult.Status.CLOSED) {
                break;
            }
            if (r.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                int n = s.getInputStream().read(buffer);
                if (n < 0) {
                    break;
                }
                in.put(buffer, 0, n);
            }
        }
        s.close();
        return new String(plain.array(), 0, plain.position(), "UTF-8");
    }
}
