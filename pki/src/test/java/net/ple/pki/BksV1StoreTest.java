package net.ple.pki;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ple.bc.jcajce.provider.keystore.bc.BcKeyStoreSpi;

/**
 * BKS-V1 editing against the real {@code /system/etc/security/cacerts.bks} of the Android 2.3.3 (API 10) system
 * image, cross-checked with Bouncy Castle's own {@code BcKeyStoreSpi.Version1} reader (test-only use).
 */
class BksV1StoreTest {

    private static final char[] PW = BksV1Store.ANDROID_PASSWORD.toCharArray();
    private static byte[] original;

    @BeforeAll
    static void load() throws Exception {
        // Relocated name of org.bouncycastle.bks.enable_v1 — BC 1.87 refuses BKS-V1 without it (ADR-0006).
        System.setProperty("ple.bc.bks.enable_v1", "true");
        try (InputStream in = BksV1StoreTest.class.getResourceAsStream("/api10-cacerts.bks")) {
            original = in.readAllBytes();
        }
    }

    private static BcKeyStoreSpi bcLoad(byte[] data) throws Exception {
        BcKeyStoreSpi spi = new BcKeyStoreSpi.Version1();
        spi.engineLoad(new ByteArrayInputStream(data), PW);
        return spi;
    }

    @Test
    void parsesTheSameEntriesAsBouncyCastle() throws Exception {
        BksV1Store store = BksV1Store.load(original, PW);
        BcKeyStoreSpi bc = bcLoad(original);
        assertEquals(bc.engineSize(), store.size());
        assertTrue(store.size() > 50, "real system store has many CAs: " + store.size());
        for (String alias : store.aliases()) {
            Certificate c = bc.engineGetCertificate(alias);
            assertNotNull(c, alias);
            assertArrayEquals(c.getEncoded(), store.certificateDer(alias), alias);
        }
    }

    @Test
    void unchangedStoreIsByteIdentical() throws Exception {
        assertArrayEquals(original, BksV1Store.load(original, PW).store(PW));
    }

    @Test
    void addThenRemoveRestoresOriginalBytes() throws Exception {
        BksV1Store store = BksV1Store.load(original, PW);
        int before = store.size();
        String alias = "ple-device-ca";
        store.addCertificate(alias, TestPki.ca().certificate(), 1_700_000_000_000L);
        byte[] modified = store.store(PW);

        BcKeyStoreSpi bc = bcLoad(modified);
        assertEquals(before + 1, bc.engineSize());
        assertTrue(bc.engineIsCertificateEntry(alias));
        assertArrayEquals(TestPki.ca().certificate().getEncoded(), bc.engineGetCertificate(alias).getEncoded());
        assertEquals(alias, bc.engineGetCertificateAlias(TestPki.ca().certificate()));
        // Every original entry survives unchanged.
        BcKeyStoreSpi orig = bcLoad(original);
        for (String a : BksV1Store.load(original, PW).aliases()) {
            assertArrayEquals(orig.engineGetCertificate(a).getEncoded(), bc.engineGetCertificate(a).getEncoded(), a);
            assertEquals(orig.engineGetCreationDate(a), bc.engineGetCreationDate(a), a);
        }

        BksV1Store reloaded = BksV1Store.load(modified, PW);
        assertEquals(alias, reloaded.aliasOf(TestPki.ca().certificate()));
        assertTrue(reloaded.remove(alias));
        assertFalse(reloaded.remove(alias));
        assertArrayEquals(original, reloaded.store(PW), "removal must restore the original file exactly");
    }

    @Test
    void bouncyCastleWrittenV1StoreLoads() throws Exception {
        BcKeyStoreSpi bc = new BcKeyStoreSpi.Version1();
        bc.engineLoad(null, null);
        bc.engineSetCertificateEntry("a", TestPki.ca().certificate());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bc.engineStore(out, PW);
        BksV1Store store = BksV1Store.load(out.toByteArray(), PW);
        assertEquals(List.of("a"), store.aliases());
        assertEquals("a", store.aliasOf(TestPki.ca().certificate()));
    }

    @Test
    void rejectsDuplicates() throws Exception {
        BksV1Store store = BksV1Store.load(original, PW);
        String existing = store.aliases().get(0);
        assertThrows(PkiException.class, () -> store.addCertificate(existing, TestPki.ca().certificate(), 0));
        store.addCertificate("x", TestPki.ca().certificate(), 0);
        assertThrows(PkiException.class, () -> store.addCertificate("y", TestPki.ca().certificate(), 0));
        assertNull(BksV1Store.load(original, PW).aliasOf(TestPki.ca().certificate()));
    }

    @Test
    void rejectsWrongPasswordCorruptionAndOtherVersions() throws Exception {
        assertThrows(PkiException.class, () -> BksV1Store.load(original, "wrong".toCharArray()));
        List<Integer> undetected = new ArrayList<>();
        for (int i = 0; i < original.length; i += 1009) {
            byte[] bad = original.clone();
            bad[i] ^= 0x01;
            try {
                BksV1Store.load(bad, PW);
                undetected.add(i);
            } catch (PkiException expected) {
                // detected
            }
        }
        // Only the salt/iteration header bytes are outside the MAC; they change the derived key, so even those fail.
        assertEquals(List.of(), undetected);
        assertThrows(PkiException.class, () -> BksV1Store.load(java.util.Arrays.copyOf(original, 100), PW));
        assertThrows(PkiException.class, () -> BksV1Store.load(new byte[0], PW));

        // Default (version 2) BKS from current Bouncy Castle is refused — Android 2.3 could not read it either.
        BcKeyStoreSpi v2 = new BcKeyStoreSpi.Std();
        v2.engineLoad(null, null);
        v2.engineSetCertificateEntry("a", TestPki.ca().certificate());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        v2.engineStore(out, PW);
        assertThrows(PkiException.class, () -> BksV1Store.load(out.toByteArray(), PW));
    }
}
