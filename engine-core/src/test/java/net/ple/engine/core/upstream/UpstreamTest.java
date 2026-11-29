package net.ple.engine.core.upstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.core.RecordingLog;
import net.ple.engine.core.TestPki;
import net.ple.engine.core.dispatch.HandlerInvoker;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.dns.DnsMessage;
import net.ple.engine.core.dns.DnsResolver;
import net.ple.engine.core.dns.DohTransport;
import net.ple.engine.core.route.RouteTable;
import net.ple.engine.core.route.TweakRouter;
import net.ple.engine.core.server.EngineServer;
import net.ple.format.manifest.InterceptRule;
import net.ple.sdk.Response;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import okhttp3.Dns;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Upstream client, DoH, remote pinning and passthrough against local servers (no internet). */
class UpstreamTest {

    static final String UPSTREAM = "upstream.test.invalid";
    static final String OLD_HOST = "api.legacy-demo.invalid";

    private static TestPki pki;
    private RecordingLog log;
    private EngineServer upstream;
    private int upstreamTls;
    private int upstreamHttp;
    private final AtomicInteger hits = new AtomicInteger();
    private final List<EngineServer> extra = new java.util.ArrayList<>();
    private final long now = System.currentTimeMillis();
    private final DnsResolver.Clock clock = () -> now;

    @BeforeAll
    static void createPki() throws Exception {
        pki = new TestPki();
    }

    @BeforeEach
    void startUpstream() throws Exception {
        log = new RecordingLog();
        TweakRouter r = new TweakRouter("fake-upstream", List.of(new InterceptRule(UPSTREAM,
                List.of("http", "https"), List.of(80, 443), List.of("/"), InterceptRule.Mode.HANDLE, null)));
        r.get(UPSTREAM, "/json", req -> {
            hits.incrementAndGet();
            return Response.json("{\"ok\":true,\"q\":\"" + req.queryParam("q") + "\",\"ae\":\""
                    + req.header("Accept-Encoding") + "\"}");
        });
        r.post(UPSTREAM, "/echo", req -> {
            hits.incrementAndGet();
            byte[] b = req.body().readAllBytes();
            return Response.bytes(200, "text/plain; charset=utf-8", b).header("X-Seen-Type",
                    String.valueOf(req.header("Content-Type")));
        });
        r.get(UPSTREAM, "/redirect", req -> Response.status(302).header("Location", "/json"));
        r.get(UPSTREAM, "/gz", req -> {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (GZIPOutputStream gz = new GZIPOutputStream(bo)) {
                gz.write("{\"gzipped\":true}".getBytes(StandardCharsets.UTF_8));
            }
            return Response.bytes(200, "application/json", bo.toByteArray()).header("Content-Encoding", "gzip");
        });
        r.post(UPSTREAM, "/dns-query", req -> {
            byte[] q = req.body().readAllBytes();
            DnsMessage m = DnsMessage.parse(q, q.length);
            return Response.bytes(200, "application/dns-message", dnsAnswer(q, m, "203.0.113.7"));
        });
        RouteTable table = new RouteTable();
        table.publish("fake-upstream", Set.of(), r.routes());
        upstream = server(new RequestDispatcher(table, new HandlerInvoker(4, 5000, log, log), null, log));
        upstreamTls = upstream.boundPorts().get(0);
        upstreamHttp = upstream.boundPorts().get(1);
    }

    @AfterEach
    void stop() {
        upstream.stop();
        for (EngineServer s : extra) {
            s.stop();
        }
    }

    private EngineServer server(RequestDispatcher d) throws Exception {
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        EngineServer s = new EngineServer.Builder()
                .tlsEndpoint(new InetSocketAddress(lo, 0))
                .httpEndpoint(new InetSocketAddress(lo, 0))
                .certificates(pki)
                .hostMap(addr -> null)
                .dispatcher(d)
                .log(log)
                .build();
        s.start();
        return s;
    }

    private static Dns loopbackDns() {
        return host -> List.of(InetAddress.getByAddress(host, new byte[] {127, 0, 0, 1}));
    }

    private OkHttpClient base(X509TrustManager tm) throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new X509TrustManager[] {tm}, null);
        return UpstreamClientFactory.create(ctx.getSocketFactory(), tm, loopbackDns());
    }

    private UpstreamClientImpl client(long buildTime) throws Exception {
        return new UpstreamClientImpl(base(pki.trustManager()), "net.example.t", log, clock, buildTime);
    }

    private String url(String path) {
        return "https://" + UPSTREAM + ":" + upstreamTls + path;
    }

    @Test
    void getJsonOverTls() throws Exception {
        try (UpstreamResponse r = client(0).execute(UpstreamRequest.get(url("/json?q=x%20y")))) {
            assertEquals(200, r.statusCode());
            assertTrue(r.bodyAsString().contains("\"q\":\"x y\""));
        }
        assertTrue(log.contains("INFO net.example.t GET " + UPSTREAM + " 200"), log::toString);
        assertTrue(!log.toString().contains("x%20y"), "query must not be logged");
    }

    @Test
    void jsonReaderAndHeaders() throws Exception {
        try (UpstreamResponse r = client(0).execute(UpstreamRequest.get(url("/json")))) {
            assertTrue(r.header("content-type").startsWith("application/json"));
            net.ple.sdk.json.JsonReader j = r.json();
            j.beginObject();
            assertEquals("ok", j.nextName());
            assertTrue(j.nextBoolean());
        }
    }

    @Test
    void postBodyAndContentType() throws Exception {
        UpstreamRequest req = UpstreamRequest.postJson(url("/echo"), "{\"a\":\"ż\"}");
        try (UpstreamResponse r = client(0).execute(req)) {
            assertEquals("{\"a\":\"ż\"}", r.bodyAsString());
            assertEquals("application/json; charset=utf-8", r.header("X-Seen-Type"));
        }
    }

    @Test
    void streamedChunkedBody() throws Exception {
        byte[] data = new byte[70_000];
        new java.util.Random(1).nextBytes(data);
        UpstreamRequest req = UpstreamRequest.of("POST", url("/echo"))
                .body("application/octet-stream", new ByteArrayInputStream(data), -1);
        try (UpstreamResponse r = client(0).execute(req)) {
            assertEquals(data.length, r.body().readAllBytes().length);
        }
    }

    @Test
    void followsSameSchemeRedirect() throws Exception {
        try (UpstreamResponse r = client(0).execute(UpstreamRequest.get(url("/redirect")))) {
            assertEquals(200, r.statusCode());
        }
    }

    @Test
    void untrustedServerFailsAndWrongClockIsExplained() throws Exception {
        CaBundle bundle = CaBundle.loadBundled();
        UpstreamClientImpl realTrust = new UpstreamClientImpl(base(bundle.trustManager()), "t", log, clock,
                now - 1000);
        IOException plain = assertThrows(IOException.class,
                () -> realTrust.execute(UpstreamRequest.get(url("/json"))));
        assertTrue(!plain.getMessage().startsWith(ClockCheck.ERROR_PREFIX), plain.getMessage());

        long buildInFuture = now + 30L * 24 * 3600 * 1000;
        UpstreamClientImpl wrongClock = new UpstreamClientImpl(base(bundle.trustManager()), "t", log, clock,
                buildInFuture);
        IOException e = assertThrows(IOException.class, () -> wrongClock.execute(UpstreamRequest.get(url("/json"))));
        assertTrue(e.getMessage().startsWith("system-clock-wrong: "), e.getMessage());
    }

    @Test
    void retriesIdempotentRequestsOnceButNeverPost() throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            AtomicInteger connections = new AtomicInteger();
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        Socket s = ss.accept();
                        int n = connections.incrementAndGet();
                        InputStream in = s.getInputStream();
                        byte[] buf = new byte[4096];
                        in.read(buf);
                        if (n % 2 == 1) {
                            s.close(); // drop the connection without answering
                            continue;
                        }
                        OutputStream out = s.getOutputStream();
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                                .getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        s.close();
                    }
                } catch (IOException closed) {
                    // server socket closed
                }
            });
            t.setDaemon(true);
            t.start();
            String plain = "http://" + UPSTREAM + ":" + ss.getLocalPort();
            UpstreamClientImpl c = client(0);
            try (UpstreamResponse r = c.execute(UpstreamRequest.get(plain + "/a"))) {
                assertEquals("ok", r.bodyAsString());
            }
            assertEquals(2, connections.get());
            assertThrows(IOException.class, () -> c.execute(UpstreamRequest.postJson(plain + "/b", "{}")));
            assertEquals(3, connections.get(), "POST must not be retried");
        }
    }

    @Test
    void remotePinning() throws Exception {
        String goodPin = "sha256/" + Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(pki.ca().getPublicKey().getEncoded()));
        String badPin = "sha256/" + Base64.getEncoder().encodeToString(new byte[32]);
        String endpoint = "https://" + UPSTREAM + ":" + upstreamTls + "/";
        UpstreamClientImpl ok = UpstreamClientImpl.remote(base(pki.trustManager()), endpoint, List.of(goodPin),
                "t", log, clock, 0);
        try (UpstreamResponse r = ok.execute(UpstreamRequest.get(url("/json")))) {
            assertEquals(200, r.statusCode());
        }
        UpstreamClientImpl bad = UpstreamClientImpl.remote(base(pki.trustManager()), endpoint, List.of(badPin),
                "t", log, clock, 0);
        assertThrows(IOException.class, () -> bad.execute(UpstreamRequest.get(url("/json"))));
        assertThrows(IOException.class, () -> ok.execute(UpstreamRequest.get("https://other.test.invalid/")),
                "remote client must refuse other hosts");
        assertThrows(IllegalArgumentException.class, () -> UpstreamClientImpl.remote(base(pki.trustManager()),
                "http://x.com/", List.of(goodPin), "t", log, clock, 0));
    }

    @Test
    void dohTransportResolvesThroughBootstrapIp() throws Exception {
        DohTransport.Endpoint ep = new DohTransport.Endpoint("https://" + UPSTREAM + ":" + upstreamTls
                + "/dns-query", "127.0.0.1");
        DohTransport doh = new DohTransport(ep, base(pki.trustManager()).newBuilder()
                .dns(h -> {
                    throw new java.net.UnknownHostException("base DNS must not be used: " + h);
                }).build());
        DnsResolver r = new DnsResolver(List.of(doh), false, log, clock);
        assertEquals("203.0.113.7", r.lookup("www.example.org").get(0).getHostAddress());
    }

    @Test
    void dohRejectsNonHttpsEndpoint() {
        assertThrows(IllegalArgumentException.class, () -> new DohTransport.Endpoint("http://x.com/dns", "1.1.1.1"));
        assertThrows(IllegalArgumentException.class, () -> new DohTransport.Endpoint("https://x.com/dns"));
    }

    @Test
    void passthroughRelaysRequestsAndKeepsEncodingAndRedirects() throws Exception {
        PassthroughHandler pass = new PassthroughHandler(base(pki.trustManager()), log, upstreamTls);
        RouteTable empty = new RouteTable();
        EngineServer front = server(new RequestDispatcher(empty, new HandlerInvoker(2, 5000, log, log),
                pass::handle, log));
        extra.add(front);
        int frontTls = front.boundPorts().get(0);
        // The "old app" talks to the front server as if it were the real UPSTREAM host.
        OkHttpClient oldApp = base(pki.trustManager()).newBuilder().followRedirects(false).build();
        String frontUrl = "https://" + UPSTREAM + ":" + frontTls;

        try (okhttp3.Response r = oldApp.newCall(new okhttp3.Request.Builder().url(frontUrl + "/json?q=1").build())
                .execute()) {
            assertEquals(200, r.code());
            assertTrue(r.body().string().contains("\"q\":\"1\""));
        }
        try (okhttp3.Response r = oldApp.newCall(new okhttp3.Request.Builder().url(frontUrl + "/echo")
                .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("text/plain"), "hello")).build()).execute()) {
            assertEquals("hello", r.body().string());
        }
        try (okhttp3.Response r = oldApp.newCall(new okhttp3.Request.Builder().url(frontUrl + "/redirect").build())
                .execute()) {
            assertEquals(302, r.code(), "passthrough must not follow redirects");
            assertEquals("/json", r.header("Location"));
        }
        try (okhttp3.Response r = oldApp.newCall(new okhttp3.Request.Builder().url(frontUrl + "/gz").build())
                .execute()) {
            // OkHttp (old app) sent its own Accept-Encoding: gzip, so it sees and decodes the relayed gzip body.
            assertEquals("{\"gzipped\":true}", r.body().string());
        }
        assertTrue(log.contains("passthrough GET " + UPSTREAM + " 200"), log::toString);
    }

    @Test
    void passthroughReportsUnreachableUpstreamAs502() throws Exception {
        PassthroughHandler pass = new PassthroughHandler(base(pki.trustManager()), log, 1);
        EngineServer front = server(new RequestDispatcher(new RouteTable(), new HandlerInvoker(2, 5000, log, log),
                pass::handle, log));
        extra.add(front);
        OkHttpClient oldApp = base(pki.trustManager());
        try (okhttp3.Response r = oldApp.newCall(new okhttp3.Request.Builder()
                .url("https://" + UPSTREAM + ":" + front.boundPorts().get(0) + "/x").build()).execute()) {
            assertEquals(502, r.code());
        }
    }

    @Test
    void caBundleLoadsQuickly() throws Exception {
        long t0 = System.nanoTime();
        CaBundle b = CaBundle.loadBundled();
        X509TrustManager tm = b.trustManager();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.println("CA bundle: " + b.certificates().size() + " roots, skipped " + b.skipped() + ", " + ms
                + " ms");
        assertTrue(b.certificates().size() >= 100);
        assertEquals(0, b.skipped());
        assertTrue(b.certificates().stream().anyMatch(c -> c.getSubjectX500Principal().getName()
                .contains("ISRG Root X1")), "Let's Encrypt root must be present");
        assertEquals(b.certificates().size(), tm.getAcceptedIssuers().length);
    }

    @Test
    void caBundleToleratesTextAndBadBlocks() throws Exception {
        String pem = new String(CaBundle.class.getResourceAsStream(CaBundle.RESOURCE).readAllBytes(),
                StandardCharsets.US_ASCII);
        int first = pem.indexOf("-----BEGIN CERTIFICATE-----");
        int end = pem.indexOf("-----END CERTIFICATE-----", first) + 25;
        String one = "Some header text\n==========\n" + pem.substring(first, end)
                + "\n\nGarbage\n-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n";
        CaBundle b = CaBundle.parse(new ByteArrayInputStream(one.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(1, b.certificates().size());
        assertEquals(1, b.skipped());
        assertThrows(IOException.class, () -> CaBundle.parse(new ByteArrayInputStream(new byte[0])));
        assertThrows(IOException.class, () -> CaBundle.parse(new ByteArrayInputStream(
                "-----BEGIN CERTIFICATE-----\nAAAA".getBytes(StandardCharsets.US_ASCII))));
    }

    @Test
    void clockPlausibility() {
        long build = 1_800_000_000_000L;
        assertTrue(ClockCheck.isPlausible(build, build));
        assertTrue(ClockCheck.isPlausible(build - 24L * 3600 * 1000, build));
        assertTrue(!ClockCheck.isPlausible(315_964_800_000L, build), "1980 is not plausible");
        assertNull(ClockCheck.explain(new IOException("plain"), 315_964_800_000L, build),
                "non-TLS errors are not reinterpreted");
        assertTrue(ClockCheck.explain(new javax.net.ssl.SSLHandshakeException("x"), 315_964_800_000L, build)
                .getMessage().startsWith(ClockCheck.ERROR_PREFIX));
    }

    @Test
    void idempotency() {
        assertTrue(UpstreamClientImpl.isIdempotent("GET"));
        assertTrue(UpstreamClientImpl.isIdempotent("PUT"));
        assertTrue(!UpstreamClientImpl.isIdempotent("POST"));
        assertTrue(!UpstreamClientImpl.isIdempotent("PATCH"));
    }

    private static byte[] dnsAnswer(byte[] query, DnsMessage m, String ip) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(query, 0, 2);
        out.write(0x81);
        out.write(0x80);
        out.write(query, 4, 2);
        out.write(0);
        out.write(1);
        out.write(new byte[4], 0, 4);
        out.write(query, 12, query.length - 12);
        out.write(0xc0);
        out.write(12);
        out.write(0);
        out.write(m.questionType());
        out.write(0);
        out.write(1);
        out.write(new byte[] {0, 0, 0, 60}, 0, 4);
        out.write(0);
        out.write(4);
        for (String p : ip.split("\\.")) {
            out.write(Integer.parseInt(p));
        }
        return out.toByteArray();
    }
}
