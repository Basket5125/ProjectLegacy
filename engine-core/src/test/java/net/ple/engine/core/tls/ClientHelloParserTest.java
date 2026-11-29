package net.ple.engine.core.tls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import net.ple.engine.core.TestPki;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ClientHelloParserTest {

    private static TestPki pki;

    @BeforeAll
    static void setUp() throws Exception {
        pki = new TestPki();
    }

    /** Captures the raw first flight a real client sends to a dumb server socket. */
    private static byte[] capture(ThrowingClient client) throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            CompletableFuture<byte[]> got = CompletableFuture.supplyAsync(() -> {
                try (Socket s = ss.accept()) {
                    s.setSoTimeout(3000);
                    InputStream in = s.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    while (true) {
                        int n = in.read(buf);
                        if (n < 0) {
                            break;
                        }
                        out.write(buf, 0, n);
                        ClientHello h = ClientHelloParser.parse(out.toByteArray(), 0, out.size());
                        if (h.status() != ClientHello.Status.NEED_MORE) {
                            break;
                        }
                    }
                    return out.toByteArray();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            Thread t = new Thread(() -> {
                try {
                    client.run(ss.getLocalPort());
                } catch (Exception ignored) {
                    // The dumb server never answers; the client fails afterwards — expected.
                }
            });
            t.setDaemon(true);
            t.start();
            return got.get(10, TimeUnit.SECONDS);
        }
    }

    interface ThrowingClient {
        void run(int port) throws Exception;
    }

    private static byte[] jdkHello(String sni, String... protocols) throws Exception {
        return capture(port -> {
            SSLContext ctx = pki.clientContext("TLS");
            try (SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 3000);
                SSLParameters p = s.getSSLParameters();
                p.setServerNames(sni == null ? List.of() : List.of(new SNIHostName(sni)));
                if (protocols.length > 0) {
                    p.setProtocols(protocols);
                }
                s.setSSLParameters(p);
                s.setSoTimeout(2000);
                s.startHandshake();
            }
        });
    }

    @Test
    void jdkClientWithSni() throws Exception {
        ClientHello h = ClientHelloParser.parse(bytes(jdkHello("API.Example.com")), 0, last.length);
        assertEquals(ClientHello.Status.CLIENT_HELLO, h.status());
        assertEquals("api.example.com", h.serverName());
        assertEquals(last.length, h.length());
    }

    @Test
    void jdkClientWithoutSni() throws Exception {
        ClientHello h = ClientHelloParser.parse(bytes(jdkHello(null)), 0, last.length);
        assertEquals(ClientHello.Status.CLIENT_HELLO, h.status());
        assertNull(h.serverName());
    }

    @Test
    void tls10OnlyClient() throws Exception {
        ClientHello h = ClientHelloParser.parse(bytes(jdkHello("old.example.com", "TLSv1")), 0, last.length);
        assertEquals(ClientHello.Status.CLIENT_HELLO, h.status());
        assertEquals(0x0301, h.legacyVersion());
        assertEquals("old.example.com", h.serverName());
    }

    @Test
    void okHttpClientOffersAlpnAndSni() throws Exception {
        byte[] hello = capture(port -> {
            OkHttpClient c = new OkHttpClient.Builder()
                    .sslSocketFactory(pki.clientContext("TLS").getSocketFactory(), pki.trustManager())
                    .dns(host -> List.of(InetAddress.getByName("127.0.0.1")))
                    .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
                    .build();
            c.newCall(new Request.Builder().url("https://api.pinterest.com:" + port + "/v3/").build()).execute();
        });
        ClientHello h = ClientHelloParser.parse(hello, 0, hello.length);
        assertEquals(ClientHello.Status.CLIENT_HELLO, h.status());
        assertEquals("api.pinterest.com", h.serverName());
        assertTrue(h.alpnOffered(), "OkHttp offers h2/http1.1 via ALPN");
    }

    @Test
    void fragmentedAcrossRecordsAndIncrementalInput() throws Exception {
        byte[] hello = jdkHello("frag.example.com");
        byte[] fragmented = refragment(hello, 7);
        for (int i = 1; i < fragmented.length; i++) {
            assertEquals(ClientHello.Status.NEED_MORE, ClientHelloParser.parse(fragmented, 0, i).status(), "at " + i);
        }
        ClientHello h = ClientHelloParser.parse(fragmented, 0, fragmented.length);
        assertEquals(ClientHello.Status.CLIENT_HELLO, h.status());
        assertEquals("frag.example.com", h.serverName());
        assertEquals(fragmented.length, h.length());
    }

    @Test
    void plainHttpIsNotTls() {
        byte[] b = "GET / HTTP/1.1\r\n".getBytes(StandardCharsets.US_ASCII);
        assertEquals(ClientHello.Status.NOT_TLS, ClientHelloParser.parse(b, 0, b.length).status());
    }

    @Test
    void sslv2CompatibleHello() {
        byte[] b = {(byte) 0x80, 0x2e, 0x01, 0x03, 0x01, 0x00, 0x15};
        assertEquals(ClientHello.Status.SSLV2_HELLO, ClientHelloParser.parse(b, 0, b.length).status());
        assertEquals(ClientHello.Status.NEED_MORE, ClientHelloParser.parse(b, 0, 2).status());
    }

    @Test
    void malformedInputs() throws Exception {
        byte[] hello = jdkHello("x.example.com");
        // Wrong handshake type.
        byte[] wrongType = hello.clone();
        wrongType[5] = 2;
        assertEquals(ClientHello.Status.MALFORMED, ClientHelloParser.parse(wrongType, 0, wrongType.length).status());
        // Non-handshake record.
        byte[] alert = {21, 3, 1, 0, 2, 2, 40};
        assertEquals(ClientHello.Status.NOT_TLS, ClientHelloParser.parse(alert, 0, alert.length).status());
        // Declared handshake length beyond the peek limit.
        byte[] huge = {22, 3, 1, 0, 4, 1, 0x01, 0x00, 0x00};
        assertEquals(ClientHello.Status.MALFORMED, ClientHelloParser.parse(huge, 0, huge.length).status());
        // Zero-length record and bad major version.
        byte[] empty = {22, 3, 1, 0, 0};
        assertEquals(ClientHello.Status.MALFORMED, ClientHelloParser.parse(empty, 0, empty.length).status());
        byte[] badMajor = {22, 2, 0, 0, 4, 1, 0, 0, 0};
        assertEquals(ClientHello.Status.MALFORMED, ClientHelloParser.parse(badMajor, 0, badMajor.length).status());
        // Inner lengths lying: corrupt the session-id length so the body overruns.
        byte[] lying = hello.clone();
        lying[5 + 4 + 2 + 32] = (byte) 0xff;
        assertEquals(ClientHello.Status.MALFORMED, ClientHelloParser.parse(lying, 0, lying.length).status());
        // Every truncation of a valid hello is NEED_MORE, never an exception.
        for (int i = 0; i < hello.length; i++) {
            ClientHelloParser.parse(hello, 0, i);
        }
    }

    @Test
    void randomGarbageNeverThrows() {
        java.util.Random r = new java.util.Random(42);
        for (int i = 0; i < 2000; i++) {
            byte[] b = new byte[r.nextInt(300)];
            r.nextBytes(b);
            if (b.length > 0 && r.nextBoolean()) {
                b[0] = 22;
            }
            ClientHelloParser.parse(b, 0, b.length);
        }
    }

    @Test
    void hostNormalization() {
        assertEquals("a.b", ClientHelloParser.normalizeHost("A.B.".getBytes(StandardCharsets.US_ASCII)));
        assertNull(ClientHelloParser.normalizeHost("10.0.0.1".getBytes(StandardCharsets.US_ASCII)));
        assertNull(ClientHelloParser.normalizeHost("bad host".getBytes(StandardCharsets.US_ASCII)));
        assertNull(ClientHelloParser.normalizeHost("a..b".getBytes(StandardCharsets.US_ASCII)));
        assertNull(ClientHelloParser.normalizeHost(new byte[0]));
        assertFalse(ClientHelloParser.normalizeHost("x-y.example".getBytes(StandardCharsets.US_ASCII)) == null);
    }

    private static byte[] last;

    private static byte[] bytes(byte[] b) {
        last = b;
        return b;
    }

    /** Splits the handshake payload of a single-record hello into records of {@code size} bytes. */
    static byte[] refragment(byte[] hello, int size) {
        int recLen = ((hello[3] & 0xff) << 8) | (hello[4] & 0xff);
        byte[] payload = Arrays.copyOfRange(hello, 5, 5 + recLen);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int off = 0; off < payload.length; off += size) {
            int n = Math.min(size, payload.length - off);
            out.write(22);
            out.write(hello[1]);
            out.write(hello[2]);
            out.write(n >> 8);
            out.write(n & 0xff);
            out.write(payload, off, n);
        }
        return out.toByteArray();
    }
}
