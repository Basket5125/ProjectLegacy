package net.ple.pki;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.Signature;
import java.security.cert.X509Certificate;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CertificateAuthorityTest {

    @Test
    void caCertificateHasRequiredProfile() throws Exception {
        X509Certificate c = TestPki.ca().certificate();
        assertEquals(0, c.getBasicConstraints(), "CA:TRUE, pathlen 0");
        assertTrue(c.getCriticalExtensionOIDs().contains("2.5.29.19"), "basicConstraints critical");
        assertTrue(c.getCriticalExtensionOIDs().contains("2.5.29.15"), "keyUsage critical");
        boolean[] ku = c.getKeyUsage();
        assertTrue(ku[5] && ku[6], "keyCertSign + cRLSign");
        assertTrue(!ku[0] && !ku[2], "no digitalSignature / keyEncipherment on the CA");
        assertTrue(c.getNonCriticalExtensionOIDs().contains("2.5.29.14"), "SKI present");
        assertEquals("1.2.840.113549.1.1.11", c.getSigAlgOID(), "SHA256withRSA");
        assertEquals(2048, ((java.security.interfaces.RSAPublicKey) c.getPublicKey()).getModulus().bitLength());
        assertTrue(c.getSubjectX500Principal().getName().matches("CN=P:Le Device CA [0-9a-f]{8},O=PROJECT:Legacy"),
                c.getSubjectX500Principal().getName());
        assertEquals(c.getSubjectX500Principal(), c.getIssuerX500Principal());
        c.verify(c.getPublicKey());
        assertTrue(c.getSerialNumber().signum() > 0);
        assertEquals(64, TestPki.ca().fingerprintSha256().length());
    }

    @Test
    void validityIsTenYearsFromFlooredNow() throws Exception {
        TestPki.MutableClock clock1980 = new TestPki.MutableClock(Instant.parse("1980-01-06T00:00:00Z").toEpochMilli());
        CertificateAuthority ca = CertificateAuthority.generate(TestPki.RANDOM, clock1980, TestPki.FLOOR);
        long nb = ca.certificate().getNotBefore().getTime();
        assertEquals(TestPki.FLOOR - Validity.HOUR, nb, "1980 clock must not move notBefore before the build time");
        assertEquals(nb + CertificateAuthority.VALIDITY_MILLIS, ca.certificate().getNotAfter().getTime());

        long future = Instant.parse("2030-05-01T12:00:00Z").toEpochMilli();
        CertificateAuthority later = CertificateAuthority.generate(TestPki.RANDOM, new TestPki.MutableClock(future),
                TestPki.FLOOR);
        assertEquals(future - Validity.HOUR, later.certificate().getNotBefore().getTime());
    }

    @Test
    void everyGenerationIsUnique() throws Exception {
        CertificateAuthority other = CertificateAuthority.generate(TestPki.RANDOM, Clock.SYSTEM, TestPki.FLOOR);
        assertNotEquals(TestPki.ca().fingerprintSha256(), other.fingerprintSha256());
        assertNotEquals(TestPki.ca().certificate().getSubjectX500Principal(),
                other.certificate().getSubjectX500Principal());
    }

    @Test
    void containerRoundTripKeepsWorkingKey() throws Exception {
        CertificateAuthority ca = TestPki.ca();
        byte[] bytes = ca.toBytes();
        assertArrayEquals(bytes, ca.toBytes(), "deterministic encoding");
        CertificateAuthority restored = CertificateAuthority.fromBytes(bytes);
        assertEquals(ca.certificate(), restored.certificate());
        assertEquals(ca.fingerprintSha256(), restored.fingerprintSha256());
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(restored.privateKey());
        s.update(new byte[] {1, 2, 3});
        byte[] sig = s.sign();
        s.initVerify(ca.certificate().getPublicKey());
        s.update(new byte[] {1, 2, 3});
        assertTrue(s.verify(sig));
    }

    @Test
    void corruptedContainersAreRejected() throws Exception {
        byte[] good = TestPki.ca().toBytes();
        for (int i = 0; i < good.length; i += 97) {
            byte[] bad = good.clone();
            bad[i] ^= 0x40;
            assertThrows(PkiException.class, () -> CertificateAuthority.fromBytes(bad), "flip at " + i);
        }
        byte[] truncated = java.util.Arrays.copyOf(good, good.length - 1);
        assertThrows(PkiException.class, () -> CertificateAuthority.fromBytes(truncated));
        assertThrows(PkiException.class, () -> CertificateAuthority.fromBytes(new byte[0]));
        assertThrows(PkiException.class, () -> CertificateAuthority.fromBytes(null));
        assertThrows(PkiException.class, () -> CertificateAuthority.fromBytes(TestPki.issuer().keyBytes()),
                "leaf key container must not load as CA");
    }

    @Test
    void exportIsPublicOnly() throws Exception {
        CertificateAuthority ca = TestPki.ca();
        assertArrayEquals(ca.certificate().getEncoded(), CertificateExport.der(ca));
        String pem = CertificateExport.pem(ca);
        assertEquals(ca.certificate(), PemCodec.decode(pem));
        assertTrue(!pem.contains("PRIVATE KEY"));
    }
}
