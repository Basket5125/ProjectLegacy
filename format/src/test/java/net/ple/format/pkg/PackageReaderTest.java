package net.ple.format.pkg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.ple.format.FormatException;
import net.ple.format.Issue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Format spec §1.1, §1.2, §3, §5.1: reader defences against malformed and malicious archives. */
class PackageReaderTest {

    @TempDir
    Path dir;

    private PackageReadResult read(RawZip zip) throws Exception {
        return PackageReader.read(zip.write(dir, "t.ple").toFile());
    }

    private static List<String> codes(PackageReadResult r) {
        List<String> codes = new ArrayList<>();
        for (Issue i : r.issues()) {
            codes.add(i.code());
        }
        return codes;
    }

    private static void assertRejected(PackageReadResult r, String code) {
        assertFalse(r.isOk(), "expected rejection with " + code);
        assertNull(r.contents());
        assertTrue(codes(r).contains(code), "expected " + code + " in " + r.issues());
    }

    @Test
    void acceptsMinimalPackage() throws Exception {
        PackageReadResult r = read(TestPackages.rawPackage(TestPackages.minimalFiles()));
        assertTrue(r.isOk(), r.issues().toString());
        try (PackageContents c = r.contents()) {
            assertEquals(List.of("assets/readme.txt", "classes.dex", "manifest.json"), c.files());
            assertArrayEquals(TestPackages.MANIFEST, c.manifestBytes());
            assertFalse(c.isSigned());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            c.extract("classes.dex", out);
            assertArrayEquals(TestPackages.DEX, out.toByteArray());
            assertThrows(FormatException.class, () -> c.extract("nope.txt", new ByteArrayOutputStream()));
        }
    }

    @Test
    void acceptsDeflatedEntriesAndDirectoryEntries() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        RawZip zip = new RawZip();
        zip.add("assets/", new byte[0]);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            zip.add(e.getKey(), e.getValue()).deflated();
        }
        zip.add("CHECKSUMS", TestPackages.checksums(files)).deflated();
        PackageReadResult r = read(zip);
        assertTrue(r.isOk(), r.issues().toString());
        r.contents().close();
    }

    @Test
    void rejectsDuplicateEntryNames() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("classes.dex", "dex\n035\0evil".getBytes(StandardCharsets.ISO_8859_1));
        assertRejected(read(zip), "duplicate-entry");
    }

    @Test
    void rejectsPathTraversal() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("../evil.sh", "x");
        assertRejected(read(zip), "invalid-path");
    }

    @Test
    void rejectsAbsolutePath() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("/etc/hosts", "x");
        assertRejected(read(zip), "invalid-path");
    }

    @Test
    void rejectsBackslash() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets\\evil.txt", "x");
        assertRejected(read(zip), "invalid-path");
    }

    @Test
    void rejectsNonAsciiName() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/zażółć.txt", "x");
        assertRejected(read(zip), "invalid-path");
    }

    @Test
    void rejectsCaseCollision() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        files.put("assets/README.TXT", "other".getBytes(StandardCharsets.UTF_8));
        assertRejected(read(TestPackages.rawPackage(files)), "case-collision");
    }

    @Test
    void rejectsEncryptedEntry() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        RawZip zip = new RawZip();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            RawZip.Entry entry = zip.add(e.getKey(), e.getValue());
            if (e.getKey().equals("assets/readme.txt")) {
                entry.flags(1);
            }
        }
        zip.add("CHECKSUMS", TestPackages.checksums(files));
        assertRejected(read(zip), "encrypted-entry");
    }

    @Test
    void rejectsUnsupportedCompression() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/bz.txt", "x").method(12);
        assertRejected(read(zip), "unsupported-compression");
    }

    @Test
    void rejectsLocalHeaderNameMismatch() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/a.txt", "x").localName("assets/b.txt");
        assertRejected(read(zip), "local-header-mismatch");
    }

    @Test
    void rejectsUnsupportedFlagBits() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/a.txt", "x").flags(1 << 8);
        assertRejected(read(zip), "unsupported-zip-flags");
    }

    @Test
    void acceptsUtf8NameFlag() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/a.txt", "x").flags(1 << 11);
        PackageReadResult r = read(zip);
        org.junit.jupiter.api.Assertions.assertFalse(
                r.issues().stream().anyMatch(i -> i.code().equals("unsupported-zip-flags")), r.issues()::toString);
    }

    @Test
    void rejectsLocalHeaderFlagMismatch() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/a.txt", "x").localFlags(1 << 11);
        assertRejected(read(zip), "local-header-mismatch");
    }

    @Test
    void rejectsLocalHeaderMethodMismatch() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/a.txt", "x").localMethod(8);
        assertRejected(read(zip), "local-header-mismatch");
    }

    @Test
    void rejectsZipBombByActualBytesNotDeclaredSize() throws Exception {
        // Declares 100 bytes, inflates to 33 MiB (> 32 MiB per-file limit); compressed it is tiny.
        byte[] bomb = new byte[33 * 1024 * 1024];
        Map<String, byte[]> files = TestPackages.minimalFiles();
        files.put("assets/bomb.bin", bomb);
        RawZip zip = new RawZip();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            RawZip.Entry entry = zip.add(e.getKey(), e.getValue());
            if (e.getKey().equals("assets/bomb.bin")) {
                entry.deflated().declaredSize(100);
            }
        }
        zip.add("CHECKSUMS", TestPackages.checksums(files));
        assertTrue(Files.size(zip.write(dir, "size-check.zip")) < 1024 * 1024, "bomb must be small on disk");
        assertRejected(read(zip), "entry-too-large");
    }

    @Test
    void rejectsDeclaredSizeOverLimitEarly() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/huge.bin", "x").declaredSize(40L * 1024 * 1024);
        assertRejected(read(zip), "entry-too-large");
    }

    @Test
    void rejectsSizeThatLiesWithinLimits() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        files.put("assets/data.bin", new byte[5000]);
        RawZip zip = new RawZip();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            RawZip.Entry entry = zip.add(e.getKey(), e.getValue());
            if (e.getKey().equals("assets/data.bin")) {
                entry.deflated().declaredSize(100);
            }
        }
        zip.add("CHECKSUMS", TestPackages.checksums(files));
        assertRejected(read(zip), "entry-size-mismatch");
    }

    @Test
    void rejectsFileNotListedInChecksums() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("assets/extra.txt", "sneaky");
        assertRejected(read(zip), "unlisted-file");
    }

    @Test
    void rejectsListedButMissingFile() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        RawZip zip = new RawZip();
        zip.add("manifest.json", files.get("manifest.json"));
        zip.add("classes.dex", files.get("classes.dex"));
        zip.add("CHECKSUMS", TestPackages.checksums(files));
        assertRejected(read(zip), "missing-file");
    }

    @Test
    void rejectsMissingChecksumsManifestOrDex() throws Exception {
        RawZip noChecksums = new RawZip();
        noChecksums.add("manifest.json", TestPackages.MANIFEST);
        noChecksums.add("classes.dex", TestPackages.DEX);
        assertRejected(read(noChecksums), "missing-checksums");

        Map<String, byte[]> noDex = TestPackages.minimalFiles();
        noDex.remove("classes.dex");
        assertRejected(read(TestPackages.rawPackage(noDex)), "missing-dex");

        Map<String, byte[]> noManifest = TestPackages.minimalFiles();
        noManifest.remove("manifest.json");
        assertRejected(read(TestPackages.rawPackage(noManifest)), "missing-manifest");
    }

    @Test
    void rejectsTamperedFile() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        RawZip zip = new RawZip();
        zip.add("manifest.json", files.get("manifest.json"));
        zip.add("classes.dex", files.get("classes.dex"));
        zip.add("assets/readme.txt", "HELLO");
        zip.add("CHECKSUMS", TestPackages.checksums(files));
        assertRejected(read(zip), "checksum-mismatch");
    }

    @Test
    void rejectsWrongDexVersion() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        files.put("classes.dex", "dex\n039\0newer".getBytes(StandardCharsets.ISO_8859_1));
        assertRejected(read(TestPackages.rawPackage(files)), "invalid-dex-header");
    }

    @Test
    void rejectsZip64() throws Exception {
        assertRejected(read(TestPackages.rawPackage(TestPackages.minimalFiles()).zip64Locator()), "zip64-unsupported");
        assertRejected(read(TestPackages.rawPackage(TestPackages.minimalFiles()).totalEntries(0xffff)),
                "zip64-unsupported");
    }

    @Test
    void rejectsTrailingDataAfterEocd() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles()).trailing(new byte[] {1, 2, 3});
        assertRejected(read(zip), "zip-malformed");
    }

    @Test
    void rejectsNonZip() throws Exception {
        Path p = dir.resolve("x.ple");
        Files.writeString(p, "definitely not a zip file, just some text that is long enough");
        PackageReadResult r = PackageReader.read(p.toFile());
        assertEquals(List.of("zip-malformed"), codes(r));
    }

    @Test
    void rejectsTooManyEntries() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        for (int i = 0; i < PackageLayout.MAX_ENTRIES; i++) {
            zip.add("assets/f" + i, new byte[0]);
        }
        assertRejected(read(zip), "too-many-entries");
    }

    @Test
    void rejectsNonCanonicalChecksums() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        RawZip zip = new RawZip();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            zip.add(e.getKey(), e.getValue());
        }
        zip.add("CHECKSUMS", TestPackages.checksums(files).replace("\n", "\r\n"));
        assertRejected(read(zip), "checksums-not-canonical");
    }

    @Test
    void readsSignatureBytes() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("SIGNATURE", "anything");
        PackageReadResult r = read(zip);
        assertTrue(r.isOk(), r.issues().toString());
        try (PackageContents c = r.contents()) {
            assertTrue(c.isSigned());
            assertArrayEquals("anything".getBytes(StandardCharsets.UTF_8), c.signatureBytes());
        }
    }

    @Test
    void rejectsOversizedSignature() throws Exception {
        RawZip zip = TestPackages.rawPackage(TestPackages.minimalFiles());
        zip.add("SIGNATURE", new byte[PackageLayout.MAX_SIGNATURE_BYTES + 1]);
        assertRejected(read(zip), "entry-too-large");
    }
}
