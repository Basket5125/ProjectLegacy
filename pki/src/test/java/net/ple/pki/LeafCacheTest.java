package net.ple.pki;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LeafCacheTest {

    @TempDir
    Path dir;

    @Test
    void memoryHitReturnsSameObject() throws Exception {
        LeafCache cache = new LeafCache(TestPki.issuer(), dir.toFile());
        assertSame(cache.get("a.example.com"), cache.get("a.example.com"));
    }

    @Test
    void diskEntryIsReusedByANewCache() throws Exception {
        byte[] first = new LeafCache(TestPki.issuer(), dir.toFile()).get("a.example.com").leaf().getEncoded();
        assertTrue(Files.isRegularFile(dir.resolve("a.example.com.der")));
        byte[] second = new LeafCache(TestPki.issuer(), dir.toFile()).get("a.example.com").leaf().getEncoded();
        assertArrayEquals(first, second);
    }

    @Test
    void newCaInvalidatesDiskEntries() throws Exception {
        byte[] first = new LeafCache(TestPki.issuer(), dir.toFile()).get("a.example.com").leaf().getEncoded();
        CertificateAuthority newCa = CertificateAuthority.generate(TestPki.RANDOM, Clock.SYSTEM, TestPki.FLOOR);
        LeafIssuer newIssuer = LeafIssuer.fromBytes(newCa, TestPki.issuer().keyBytes(), TestPki.RANDOM, Clock.SYSTEM,
                TestPki.FLOOR);
        IssuedCertificate again = new LeafCache(newIssuer, dir.toFile()).get("a.example.com");
        assertNotEquals(new java.math.BigInteger(1, first), new java.math.BigInteger(1, again.leaf().getEncoded()));
        again.leaf().verify(newCa.certificate().getPublicKey());
    }

    @Test
    void leafWithLessThan30DaysLeftIsReissued() throws Exception {
        TestPki.MutableClock clock = new TestPki.MutableClock(System.currentTimeMillis());
        LeafIssuer issuer = LeafIssuer.fromBytes(TestPki.ca(), TestPki.issuer().keyBytes(), TestPki.RANDOM, clock,
                TestPki.FLOOR);
        LeafCache cache = new LeafCache(issuer, dir.toFile());
        IssuedCertificate first = cache.get("a.example.com");
        clock.now = first.leaf().getNotAfter().getTime() - 29 * Validity.DAY;
        IssuedCertificate second = cache.get("a.example.com");
        assertNotEquals(first.leaf().getSerialNumber(), second.leaf().getSerialNumber());
        assertTrue(second.leaf().getNotAfter().after(first.leaf().getNotAfter()));
        // A fresh cache must not pick up the stale file either: it was replaced.
        assertEquals(second.leaf(), new LeafCache(issuer, dir.toFile()).get("a.example.com").leaf());
    }

    @Test
    void corruptOrMisnamedFilesAreIgnored() throws Exception {
        LeafCache cache = new LeafCache(TestPki.issuer(), dir.toFile());
        byte[] b = cache.get("b.example.com").leaf().getEncoded();
        Files.write(dir.resolve("a.example.com.der"), b); // valid cert, wrong host
        Files.write(dir.resolve("c.example.com.der"), new byte[] {1, 2, 3});
        LeafCache fresh = new LeafCache(TestPki.issuer(), dir.toFile());
        assertEquals("CN=a.example.com", fresh.get("a.example.com").leaf().getSubjectX500Principal().getName());
        assertEquals("CN=c.example.com", fresh.get("c.example.com").leaf().getSubjectX500Principal().getName());
    }

    @Test
    void wildcardFileName() throws Exception {
        new LeafCache(TestPki.issuer(), dir.toFile()).get("*.pinimg.com");
        assertTrue(Files.isRegularFile(dir.resolve("_wildcard_.pinimg.com.der")));
    }

    @Test
    void memoryIsBounded() throws Exception {
        LeafCache cache = new LeafCache(TestPki.issuer(), null);
        for (int i = 0; i < LeafCache.MEMORY_ENTRIES + 10; i++) {
            cache.get("h" + i + ".example.com");
        }
        assertEquals(LeafCache.MEMORY_ENTRIES, cache.memorySize());
    }

    @Test
    void clearRemovesFiles() throws Exception {
        LeafCache cache = new LeafCache(TestPki.issuer(), dir.toFile());
        cache.get("a.example.com");
        cache.clear();
        assertEquals(0, cache.memorySize());
        File[] left = dir.toFile().listFiles();
        assertEquals(0, left == null ? 0 : left.length);
    }

    @Test
    void concurrentGetsYieldOneCertificatePerHost() throws Exception {
        LeafCache cache = new LeafCache(TestPki.issuer(), dir.toFile());
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Future<IssuedCertificate>> results = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                String host = "h" + (i % 4) + ".example.com";
                results.add(pool.submit(() -> cache.get(host)));
            }
            java.util.Map<String, java.math.BigInteger> serials = new java.util.HashMap<>();
            for (Future<IssuedCertificate> f : results) {
                IssuedCertificate c = f.get(60, TimeUnit.SECONDS);
                java.math.BigInteger prev = serials.putIfAbsent(c.host(), c.leaf().getSerialNumber());
                if (prev != null) {
                    assertEquals(prev, c.leaf().getSerialNumber(), "one leaf per host");
                }
            }
            assertEquals(4, serials.size());
        } finally {
            pool.shutdownNow();
        }
    }
}
