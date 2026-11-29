package net.ple.pki;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LeafIssuerTest {

    @Test
    void leafHasServerProfile() throws Exception {
        IssuedCertificate issued = TestPki.issuer().issue("api.legacy-demo.invalid");
        X509Certificate leaf = issued.leaf();
        assertEquals("CN=api.legacy-demo.invalid", leaf.getSubjectX500Principal().getName());
        assertEquals(TestPki.ca().certificate().getSubjectX500Principal(), leaf.getIssuerX500Principal());
        assertEquals(-1, leaf.getBasicConstraints(), "not a CA");
        boolean[] ku = leaf.getKeyUsage();
        assertTrue(ku[0] && ku[2], "digitalSignature + keyEncipherment");
        assertEquals(List.of("1.3.6.1.5.5.7.3.1"), leaf.getExtendedKeyUsage());
        assertEquals(List.of(List.of(2, "api.legacy-demo.invalid")), sans(leaf));
        assertTrue(leaf.getNonCriticalExtensionOIDs().contains("2.5.29.35"), "AKI present");
        assertTrue(leaf.getSerialNumber().signum() > 0);
        leaf.verify(TestPki.ca().certificate().getPublicKey());
        assertArrayEquals(new X509Certificate[] {leaf, TestPki.ca().certificate()}, issued.chain());
    }

    @Test
    void wildcardHostGetsWildcardSan() throws Exception {
        X509Certificate leaf = TestPki.issuer().issue("*.pinimg.com").leaf();
        assertEquals(List.of(List.of(2, "*.pinimg.com")), sans(leaf));
    }

    @Test
    void chainPassesPkixWithCaAsOnlyAnchor() throws Exception {
        IssuedCertificate issued = TestPki.issuer().issue("api.pinterest.com");
        X509TrustManager tm = trustManager();
        tm.checkServerTrusted(issued.chain(), "RSA");
    }

    @Test
    void realTlsHandshakeVerifiesHostname() throws Exception {
        String host = "api.legacy-demo.invalid";
        IssuedCertificate issued = TestPki.issuer().issue(host);
        assertEquals("ok", handshake(issued, host));
        assertThrows(SSLHandshakeException.class, () -> handshake(issued, "evil.example.com"));
    }

    @Test
    void validityStaysInsideCaAndUnder397Days() throws Exception {
        X509Certificate leaf = TestPki.issuer().issue("a.example.com").leaf();
        X509Certificate ca = TestPki.ca().certificate();
        assertTrue(!leaf.getNotBefore().before(ca.getNotBefore()));
        assertTrue(!leaf.getNotAfter().after(ca.getNotAfter()));
        assertTrue(leaf.getNotAfter().getTime() - leaf.getNotBefore().getTime() <= LeafIssuer.MAX_VALIDITY_MILLIS);
    }

    @Test
    void notBeforeIsFlooredOnAPhoneFrom1980() throws Exception {
        TestPki.MutableClock clock = new TestPki.MutableClock(Instant.parse("1980-01-06T00:00:00Z").toEpochMilli());
        LeafIssuer issuer = LeafIssuer.fromBytes(TestPki.ca(), TestPki.issuer().keyBytes(), TestPki.RANDOM, clock,
                TestPki.FLOOR);
        X509Certificate leaf = issuer.issue("x.example.com").leaf();
        assertEquals(Math.max(TestPki.FLOOR - Validity.HOUR, TestPki.ca().certificate().getNotBefore().getTime()),
                leaf.getNotBefore().getTime());
    }

    @Test
    void leafNearCaExpiryIsShortenedAndAfterExpiryRefused() throws Exception {
        long caEnd = TestPki.ca().notAfterMillis();
        TestPki.MutableClock clock = new TestPki.MutableClock(caEnd - 10 * Validity.DAY);
        LeafIssuer issuer = LeafIssuer.fromBytes(TestPki.ca(), TestPki.issuer().keyBytes(), TestPki.RANDOM, clock,
                TestPki.FLOOR);
        assertEquals(caEnd, issuer.issue("x.example.com").leaf().getNotAfter().getTime());
        clock.now = caEnd + Validity.HOUR * 2;
        assertThrows(PkiException.class, () -> issuer.issue("x.example.com"));
    }

    @Test
    void sharedKeyRoundTrip() throws Exception {
        LeafIssuer restored = LeafIssuer.fromBytes(TestPki.ca(), TestPki.issuer().keyBytes(), TestPki.RANDOM,
                Clock.SYSTEM, TestPki.FLOOR);
        assertArrayEquals(TestPki.issuer().publicKey().getEncoded(),
                restored.issue("a.example.com").leaf().getPublicKey().getEncoded());
        assertThrows(PkiException.class, () -> LeafIssuer.fromBytes(TestPki.ca(), TestPki.ca().toBytes(),
                TestPki.RANDOM, Clock.SYSTEM, TestPki.FLOOR), "CA container must not load as leaf key");
    }

    @Test
    void serialsAreRandom() throws Exception {
        assertNotEquals(TestPki.issuer().issue("a.example.com").leaf().getSerialNumber(),
                TestPki.issuer().issue("a.example.com").leaf().getSerialNumber());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "API.example.com", "a..b", ".a.b", "a.b.", "a b.com", "*.", "*", "a.*.com", "ä.com"})
    void rejectsMalformedHosts(String host) {
        assertThrows(PkiException.class, () -> TestPki.issuer().issue(host));
    }

    @Test
    void concurrentIssuanceIsSafe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<X509Certificate>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 32; i++) {
                String host = "h" + (i % 4) + ".example.com";
                futures.add(pool.submit(() -> TestPki.issuer().issue(host).leaf()));
            }
            for (Future<X509Certificate> f : futures) {
                f.get(60, TimeUnit.SECONDS).verify(TestPki.ca().certificate().getPublicKey());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    static List<List<?>> sans(X509Certificate c) throws Exception {
        Collection<List<?>> s = c.getSubjectAlternativeNames();
        return s == null ? List.of() : List.copyOf(s);
    }

    static X509TrustManager trustManager() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setCertificateEntry("ca", TestPki.ca().certificate());
        TrustManagerFactory tmf = TrustManagerFactory.getInstance("PKIX");
        tmf.init(ks);
        return (X509TrustManager) tmf.getTrustManagers()[0];
    }

    /** Real TLS server with the issued leaf; client trusts only the CA and verifies {@code clientHost}. */
    private static String handshake(IssuedCertificate issued, String clientHost) throws Exception {
        char[] pw = "x".toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("leaf", issued.privateKey(), pw, issued.chain());
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pw);
        SSLContext serverCtx = SSLContext.getInstance("TLS");
        serverCtx.init(kmf.getKeyManagers(), null, null);
        SSLContext clientCtx = SSLContext.getInstance("TLS");
        clientCtx.init(null, new javax.net.ssl.TrustManager[] {trustManager()}, null);
        InetAddress lo = InetAddress.getLoopbackAddress();
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try (SSLServerSocket server = (SSLServerSocket) serverCtx.getServerSocketFactory().createServerSocket(0, 1, lo)) {
            Future<?> serverTask = exec.submit(() -> {
                try (SSLSocket s = (SSLSocket) server.accept()) {
                    s.startHandshake();
                    OutputStream out = s.getOutputStream();
                    out.write("ok".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    out.flush();
                } catch (Exception ignored) {
                    // Client-side failure is what the test asserts.
                }
                return null;
            });
            Socket plain = new Socket(lo, server.getLocalPort());
            try (SSLSocket client = (SSLSocket) clientCtx.getSocketFactory().createSocket(plain, clientHost,
                    server.getLocalPort(), true)) {
                SSLParameters p = client.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                client.setSSLParameters(p);
                client.setSoTimeout(10000);
                client.startHandshake();
                InputStream in = client.getInputStream();
                byte[] buf = in.readNBytes(2);
                serverTask.get(10, TimeUnit.SECONDS);
                return new String(buf, java.nio.charset.StandardCharsets.US_ASCII);
            }
        } finally {
            exec.shutdownNow();
        }
    }
}
