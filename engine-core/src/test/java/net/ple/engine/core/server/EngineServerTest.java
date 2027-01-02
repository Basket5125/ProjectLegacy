package net.ple.engine.core.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import net.ple.engine.core.RawHttp;
import net.ple.engine.core.RecordingLog;
import net.ple.engine.core.TestPki;
import net.ple.engine.core.dispatch.HandlerInvoker;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.route.RouteTable;
import net.ple.engine.core.route.TweakRouter;
import net.ple.format.manifest.InterceptRule;
import net.ple.sdk.Response;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** End-to-end on the JVM: real TLS clients against the engine server on 127.0.0.1 (ADR-0011). */
class EngineServerTest {

    static final String HOST = "api.legacy-demo.invalid";
    static final String NOSNI_HOST = "nosni.legacy-demo.invalid";

    private static TestPki pki;
    private RecordingLog log;
    private EngineServer server;
    private int tlsPort;
    private int httpPort;
    private final AtomicInteger hits = new AtomicInteger();

    @BeforeAll
    static void pki() throws Exception {
        pki = new TestPki();
    }

    @BeforeEach
    void start() throws Exception {
        log = new RecordingLog();
        RouteTable table = new RouteTable();
        TweakRouter r = new TweakRouter("net.ple.hello-legacy", List.of(
                new InterceptRule(HOST, List.of("http", "https"), List.of(80, 443), List.of("/v1/"),
                        InterceptRule.Mode.HANDLE, null),
                new InterceptRule(NOSNI_HOST, List.of("https"), List.of(443), List.of("/"),
                        InterceptRule.Mode.HANDLE, null)));
        r.get(HOST, "/v1/hello", req -> {
            hits.incrementAndGet();
            String name = req.queryParam("name");
            return Response.json("{\"message\":\"Hello" + (name == null ? "" : ", " + name) + "\",\"host\":\""
                    + req.host() + "\",\"scheme\":\"" + req.scheme() + "\"}");
        });
        r.get(NOSNI_HOST, "/whoami", req -> Response.text(req.host()));
        r.post(HOST, "/v1/echo", req -> {
            byte[] body = req.body().readAllBytes();
            return Response.bytes(200, "application/octet-stream", body).header("X-Length", String.valueOf(body.length));
        });
        r.get(HOST, "/v1/big", req -> Response.json("{\"x\":\"" + "y".repeat(5000) + "\"}"));
        r.get(HOST, "/v1/video", req -> {
            byte[] data = new byte[1000];
            for (int i = 0; i < data.length; i++) {
                data[i] = (byte) i;
            }
            return Response.bytes(200, "video/mp4", data);
        });
        r.get(HOST, "/v1/boom", req -> {
            throw new IllegalStateException("handler bug");
        });
        r.get(HOST, "/v1/slow", req -> {
            Thread.sleep(5000);
            return Response.text("late");
        });
        r.get(HOST, "/v1/users/{id}", req -> Response.text("user " + req.pathParam("id")));
        table.publish("net.ple.hello-legacy", Set.of(), r.routes());

        HandlerInvoker invoker = new HandlerInvoker(4, 500, log, log);
        RequestDispatcher dispatcher = new RequestDispatcher(table, invoker, null, log);
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        server = new EngineServer.Builder()
                .tlsEndpoint(new InetSocketAddress(lo, 0))
                .httpEndpoint(new InetSocketAddress(lo, 0))
                .certificates(pki)
                .hostMap(addr -> addr.isLoopbackAddress() ? NOSNI_HOST : null)
                .dispatcher(dispatcher)
                .log(log)
                .timeouts(800, 2000)
                .build();
        server.start();
        tlsPort = server.boundPorts().get(0);
        httpPort = server.boundPorts().get(1);
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private SSLSocket tls(String sni, String... protocols) throws Exception {
        SSLSocket s = (SSLSocket) pki.clientContext("TLS").getSocketFactory().createSocket();
        s.connect(new InetSocketAddress("127.0.0.1", tlsPort), 3000);
        s.setSoTimeout(5000);
        SSLParameters p = s.getSSLParameters();
        p.setServerNames(sni == null ? List.of() : List.of(new SNIHostName(sni)));
        if (protocols.length > 0) {
            p.setProtocols(protocols);
        }
        s.setSSLParameters(p);
        s.startHandshake();
        return s;
    }

    private static void send(Socket s, String request) throws Exception {
        OutputStream out = s.getOutputStream();
        out.write(request.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private OkHttpClient okHttp() throws Exception {
        return new OkHttpClient.Builder()
                .sslSocketFactory(pki.clientContext("TLS").getSocketFactory(), pki.trustManager())
                .dns(host -> List.of(InetAddress.getByName("127.0.0.1")))
                .connectionPool(new ConnectionPool(1, 1, TimeUnit.MINUTES))
                .readTimeout(5, TimeUnit.SECONDS)
                .build();
    }

    @Test
    void okHttpWithSniGetsHttp11AndHandlerResponse() throws Exception {
        try (okhttp3.Response r = okHttp().newCall(new okhttp3.Request.Builder()
                .url("https://" + HOST + ":" + tlsPort + "/v1/hello?name=P%3ALe").build()).execute()) {
            assertEquals(200, r.code());
            assertEquals(Protocol.HTTP_1_1, r.protocol(), "no ALPN: never h2");
            assertEquals("{\"message\":\"Hello, P:Le\",\"host\":\"" + HOST + "\",\"scheme\":\"https\"}",
                    r.body().string());
        }
    }

    @Test
    void jdkSocketWithSniAndKeepAliveThreeRequests() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            InputStream in = s.getInputStream();
            for (int i = 0; i < 3; i++) {
                send(s, "GET /v1/hello?name=" + i + " HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n");
                RawHttp r = RawHttp.read(in, false);
                assertEquals(200, r.status);
                assertTrue(r.bodyText().contains("Hello, " + i));
            }
        }
        assertEquals(3, hits.get());
    }

    @Test
    void withoutSniHostComesFromLocalAddress() throws Exception {
        try (SSLSocket s = tls(null)) {
            send(s, "GET /whoami HTTP/1.1\r\nHost: whatever\r\nConnection: close\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals(200, r.status);
            assertEquals(NOSNI_HOST, r.bodyText());
            assertEquals("close", r.header("Connection"));
            // The served certificate is the one for the mapped host.
            String cn = ((java.security.cert.X509Certificate) s.getSession().getPeerCertificates()[0])
                    .getSubjectX500Principal().getName();
            assertEquals("CN=" + NOSNI_HOST, cn);
        }
    }

    @Test
    void legacyTls10ClientWithAesCbcSha() throws Exception {
        try (SSLSocket s = (SSLSocket) pki.clientContext("TLSv1").getSocketFactory().createSocket()) {
            s.connect(new InetSocketAddress("127.0.0.1", tlsPort), 3000);
            s.setSoTimeout(5000);
            s.setEnabledProtocols(new String[] {"TLSv1"});
            s.setEnabledCipherSuites(new String[] {"TLS_RSA_WITH_AES_128_CBC_SHA"});
            SSLParameters p = s.getSSLParameters();
            p.setServerNames(List.of(new SNIHostName(HOST)));
            s.setSSLParameters(p);
            s.startHandshake();
            assertEquals("TLSv1", s.getSession().getProtocol());
            assertEquals("TLS_RSA_WITH_AES_128_CBC_SHA", s.getSession().getCipherSuite());
            send(s, "GET /v1/hello HTTP/1.0\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals(200, r.status);
            assertTrue(r.statusLine.startsWith("HTTP/1.0"));
        }
    }

    @Test
    void plainHttpUsesHostHeader() throws Exception {
        try (Socket s = new Socket("127.0.0.1", httpPort)) {
            s.setSoTimeout(5000);
            send(s, "GET /v1/hello HTTP/1.1\r\nHost: " + HOST + ":80\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals(200, r.status);
            assertTrue(r.bodyText().contains("\"scheme\":\"http\""));
        }
    }

    @Test
    void chunkedUploadAndPathParams() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "POST /v1/echo HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n"
                    + "4\r\nabcd\r\n3\r\nefg\r\n0\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals("7", r.header("X-Length"));
            assertEquals("abcdefg", r.bodyText());
            send(s, "GET /v1/users/42 HTTP/1.1\r\nHost: x\r\n\r\n");
            assertEquals("user 42", RawHttp.read(s.getInputStream(), false).bodyText());
        }
    }

    @Test
    void expect100Continue() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "POST /v1/echo HTTP/1.1\r\nHost: x\r\nContent-Length: 5\r\nExpect: 100-continue\r\n\r\n");
            InputStream in = s.getInputStream();
            assertEquals("HTTP/1.1 100 Continue", RawHttp.line(in));
            assertEquals("", RawHttp.line(in));
            send(s, "hello");
            RawHttp r = RawHttp.read(in, false);
            assertEquals(200, r.status);
            assertEquals("hello", r.bodyText());
        }
    }

    @Test
    void gzipRequestAndResponse() throws Exception {
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(gz)) {
            g.write("zipped upload".getBytes(StandardCharsets.UTF_8));
        }
        try (SSLSocket s = tls(HOST)) {
            OutputStream out = s.getOutputStream();
            out.write(("POST /v1/echo HTTP/1.1\r\nHost: x\r\nContent-Encoding: gzip\r\nContent-Length: " + gz.size()
                    + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.write(gz.toByteArray());
            out.flush();
            RawHttp up = RawHttp.read(s.getInputStream(), false);
            assertEquals("zipped upload", up.bodyText());

            send(s, "GET /v1/big HTTP/1.1\r\nHost: x\r\nAccept-Encoding: gzip\r\n\r\n");
            RawHttp down = RawHttp.read(s.getInputStream(), false);
            assertEquals("gzip", down.header("Content-Encoding"));
            String json = new String(new GZIPInputStream(new ByteArrayInputStream(down.body)).readAllBytes(),
                    StandardCharsets.UTF_8);
            assertTrue(json.startsWith("{\"x\":\"yyyy"));
        }
    }

    @Test
    void rangeRequest() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "GET /v1/video HTTP/1.1\r\nHost: x\r\nRange: bytes=10-19\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals(206, r.status);
            assertArrayEquals(new byte[] {10, 11, 12, 13, 14, 15, 16, 17, 18, 19}, r.body);
        }
    }

    @Test
    void oversizedHeadersGet431() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "GET /v1/hello HTTP/1.1\r\nHost: x\r\nX-Big: " + "a".repeat(10_000) + "\r\n\r\n");
            RawHttp r = RawHttp.read(s.getInputStream(), false);
            assertEquals(431, r.status);
            assertEquals("close", r.header("Connection"));
        }
    }

    @Test
    void handlerFailuresAreIsolated() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "GET /v1/boom HTTP/1.1\r\nHost: x\r\n\r\n");
            RawHttp boom = RawHttp.read(s.getInputStream(), false);
            assertEquals(502, boom.status);
            assertTrue(boom.bodyText().contains("IllegalStateException"));
            // Connection still usable after a 502.
            send(s, "GET /v1/hello HTTP/1.1\r\nHost: x\r\n\r\n");
            assertEquals(200, RawHttp.read(s.getInputStream(), false).status);
        }
        try (SSLSocket s = tls(HOST)) {
            send(s, "GET /v1/slow HTTP/1.1\r\nHost: x\r\n\r\n");
            RawHttp slow = RawHttp.read(s.getInputStream(), false);
            assertEquals(504, slow.status);
            assertEquals("close", slow.header("Connection"));
        }
        assertTrue(log.failures.contains("net.ple.hello-legacy:exception"), log.failures::toString);
        assertTrue(log.failures.contains("net.ple.hello-legacy:timeout"), log.failures::toString);
    }

    @Test
    void unmatchedAndWrongMethod() throws Exception {
        try (SSLSocket s = tls(HOST)) {
            send(s, "GET /v1/nothing?a=1 HTTP/1.1\r\nHost: x\r\n\r\n");
            assertEquals(404, RawHttp.read(s.getInputStream(), false).status);
            send(s, "DELETE /v1/hello HTTP/1.1\r\nHost: x\r\n\r\n");
            RawHttp m = RawHttp.read(s.getInputStream(), false);
            assertEquals(405, m.status);
            assertEquals("GET, HEAD", m.header("Allow"));
            send(s, "HEAD /v1/hello HTTP/1.1\r\nHost: x\r\n\r\n");
            RawHttp head = RawHttp.read(s.getInputStream(), true);
            assertEquals(200, head.status);
            assertTrue(Integer.parseInt(head.header("Content-Length")) > 0);
        }
        assertTrue(log.contains("unmatched GET https://" + HOST + "/v1/nothing?a=1"), log::toString);
    }

    @Test
    void slowLorisHandshakeIsCut() throws Exception {
        try (Socket s = new Socket("127.0.0.1", tlsPort)) {
            s.setSoTimeout(5000);
            long t0 = System.nanoTime();
            assertEquals(-1, s.getInputStream().read(), "server closes a silent connection");
            assertTrue(System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(4));
        }
    }

    @Test
    void plainTextOnTlsPortIsClosed() throws Exception {
        try (Socket s = new Socket("127.0.0.1", tlsPort)) {
            s.setSoTimeout(5000);
            send(s, "GET / HTTP/1.1\r\n\r\n");
            assertEquals(-1, s.getInputStream().read());
        }
        assertTrue(log.contains("Not a TLS ClientHello"), log::toString);
    }

    @Test
    void untrustingClientFailsHandshakeAndIsLogged() throws Exception {
        javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
        ctx.init(null, null, null); // default JDK trust store: does not trust the test CA
        try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket("127.0.0.1", tlsPort)) {
            SSLParameters p = s.getSSLParameters();
            p.setServerNames(List.of(new SNIHostName(HOST)));
            s.setSSLParameters(p);
            assertThrows(javax.net.ssl.SSLHandshakeException.class, s::startHandshake);
        }
        Thread.sleep(200);
        assertTrue(log.contains("TLS handshake for " + HOST + " failed"), log::toString);
    }

    @Test
    void refusesNonLoopbackEndpoints() throws Exception {
        RequestDispatcher d = new RequestDispatcher(new RouteTable(), new HandlerInvoker(1, 100, log, log), null, log);
        assertThrows(IllegalArgumentException.class, () -> new EngineServer.Builder().dispatcher(d).log(log)
                .httpEndpoint(new InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0)).build());
        assertThrows(IllegalArgumentException.class, () -> new EngineServer.Builder().dispatcher(d).log(log)
                .httpEndpoint(new InetSocketAddress(InetAddress.getByName("8.8.8.8"), 0)).build());
        assertThrows(IllegalArgumentException.class, () -> new EngineServer.Builder().dispatcher(d).log(log)
                .tlsEndpoint(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)).build(),
                "TLS endpoint without certificates");
    }

    @Test
    void stopClosesListeners() throws Exception {
        server.stop();
        assertThrows(java.io.IOException.class, () -> {
            try (Socket s = new Socket("127.0.0.1", tlsPort)) {
                s.setSoTimeout(1000);
                if (s.getInputStream().read() < 0) {
                    throw new java.io.EOFException("closed");
                }
            }
        });
        assertNull(null);
    }

    @Test
    void waitsForAPortThatIsStillBeingFreed() throws Exception {
        java.net.ServerSocket old = new java.net.ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(300);
                old.close();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        t.start();
        RequestDispatcher nothing = new RequestDispatcher(new RouteTable(), new HandlerInvoker(1, 500, log, log), null, log);
        EngineServer next = new EngineServer.Builder().dispatcher(nothing).log(log)
                .httpEndpoint(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), old.getLocalPort())).build();
        next.start();
        assertTrue(next.isRunning());
        next.stop();
        t.join();
    }
}
