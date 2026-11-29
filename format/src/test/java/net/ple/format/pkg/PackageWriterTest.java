package net.ple.format.pkg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackageWriterTest {

    @TempDir
    Path dir;

    private static byte[] write(Map<String, byte[]> files) throws Exception {
        PackageWriter w = new PackageWriter();
        List<String> keys = new ArrayList<>(files.keySet());
        Collections.reverse(keys); // insertion order must not matter
        for (String k : keys) {
            w.add(k, files.get(k));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        w.writeTo(out);
        return out.toByteArray();
    }

    @Test
    void producesReadablePackage() throws Exception {
        Map<String, byte[]> files = TestPackages.minimalFiles();
        files.put("icon.png", new byte[] {(byte) 0x89, 'P', 'N', 'G'});
        Path p = dir.resolve("a.ple");
        Files.write(p, write(files));
        PackageReadResult r = PackageReader.read(p.toFile());
        assertTrue(r.isOk(), r.issues().toString());
        r.contents().close();

        try (ZipFile zip = new ZipFile(p.toFile())) {
            List<String> names = new ArrayList<>();
            for (ZipEntry e : Collections.list(zip.entries())) {
                names.add(e.getName());
                assertEquals(null, e.getExtra(), "no extra fields");
            }
            assertEquals(List.of("assets/readme.txt", "classes.dex", "icon.png", "manifest.json", "CHECKSUMS"), names);
            assertEquals(ZipEntry.STORED, zip.getEntry("icon.png").getMethod());
            assertEquals(ZipEntry.DEFLATED, zip.getEntry("classes.dex").getMethod());
            assertEquals(TestPackages.checksums(files), new String(zip.getInputStream(zip.getEntry("CHECKSUMS")).readAllBytes()));
        }
    }

    @Test
    void isDeterministicAcrossRunsAndTimeZones() throws Exception {
        byte[] first = write(TestPackages.minimalFiles());
        assertArrayEquals(first, write(TestPackages.minimalFiles()));
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati")); // UTC+14
            assertArrayEquals(first, write(TestPackages.minimalFiles()));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Pago_Pago")); // UTC-11
            assertArrayEquals(first, write(TestPackages.minimalFiles()));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void rejectsInvalidInput() {
        PackageWriter w = new PackageWriter();
        assertThrows(IllegalArgumentException.class, () -> w.add("../x", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> w.add("CHECKSUMS", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> w.add("SIGNATURE", new byte[0]));
        w.add("a.txt", new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> w.add("a.txt", new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> w.add("manifest.json", new byte[PackageLayout.MAX_MANIFEST_BYTES + 1]));
        assertThrows(IllegalStateException.class, () -> w.writeTo(new ByteArrayOutputStream()));
    }

    @Test
    void rejectsCaseCollisionAtWrite() {
        PackageWriter w = new PackageWriter();
        w.add("manifest.json", TestPackages.MANIFEST).add("classes.dex", TestPackages.DEX);
        w.add("assets/A.txt", new byte[1]).add("assets/a.txt", new byte[1]);
        assertThrows(IllegalStateException.class, () -> w.writeTo(new ByteArrayOutputStream()));
    }
}
