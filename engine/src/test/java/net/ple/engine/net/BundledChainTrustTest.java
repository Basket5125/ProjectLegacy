package net.ple.engine.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.Date;
import javax.net.ssl.X509TrustManager;
import net.ple.engine.core.upstream.CaBundle;
import net.ple.engine.log.EngineLogImpl;
import org.junit.jupiter.api.Test;

class BundledChainTrustTest {

    /** 2026-12-14, inside the validity of the captured chain. */
    private static final Date WHEN = new Date(1797206400000L);

    /** Stands in for the vendor trust manager that rejects valid chains. */
    private static final X509TrustManager REJECTS_ALL = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Trust anchor for certification path not found.");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Trust anchor for certification path not found.");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };

    private static X509Certificate[] chain() throws Exception {
        InputStream in = BundledChainTrustTest.class.getResourceAsStream("youtube-chain.pem");
        Collection<? extends java.security.cert.Certificate> certs =
                CertificateFactory.getInstance("X.509").generateCertificates(in);
        return certs.toArray(new X509Certificate[0]);
    }

    private static BundledChainTrust trust() throws Exception {
        return new BundledChainTrust(REJECTS_ALL, CaBundle.loadBundled().encoded(), new EngineLogImpl());
    }

    @Test
    void acceptsGoogleChainThePlatformRejected() throws Exception {
        X509Certificate[] chain = chain();
        assertEquals(3, chain.length);
        assertNull(trust().validate(chain, WHEN));
    }

    @Test
    void acceptsWithoutTheCrossSignedRoot() throws Exception {
        X509Certificate[] c = chain();
        assertNull(trust().validate(new X509Certificate[] {c[0], c[1]}, WHEN));
    }

    @Test
    void rejectsLeafWithoutIntermediate() throws Exception {
        assertNotNull(trust().validate(new X509Certificate[] {chain()[0]}, WHEN));
    }

    @Test
    void rejectsExpiredChain() throws Exception {
        assertNotNull(trust().validate(chain(), new Date(1893456000000L))); // 2030
    }

    @Test
    void rejectsLeafRepeatedAsItsOwnIssuer() throws Exception {
        X509Certificate[] c = chain();
        assertNotNull(trust().validate(new X509Certificate[] {c[0], c[0]}, WHEN));
    }

    @Test
    void throwsPlatformErrorWhenOwnCheckAlsoFails() throws Exception {
        final X509Certificate[] leafOnly = {chain()[0]};
        final BundledChainTrust t = trust();
        assertThrows(CertificateException.class, () -> t.checkServerTrusted(leafOnly, "GENERIC"));
    }

    /** raw.githubusercontent.com since late 2026: *.github.io -> LE YR2 -> ISRG Root YR (cross-signed by X1) (#5). */
    @Test
    void acceptsGithubLetsEncryptYrChainViaX1() throws Exception {
        InputStream in = BundledChainTrustTest.class.getResourceAsStream("github-raw-chain.pem");
        X509Certificate[] c = CertificateFactory.getInstance("X.509").generateCertificates(in)
                .toArray(new X509Certificate[0]);
        assertNull(trust().validate(c, new Date(1797811200000L))); // 2026-12-21
        assertNotNull(trust().validate(c, new Date(1795000000000L)), "before the leaf's notBefore (clock behind)");
    }
}
