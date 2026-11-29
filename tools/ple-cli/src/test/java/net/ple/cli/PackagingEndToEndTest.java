package net.ple.cli;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Phase 1 acceptance (prompt §12): build, pack, sign and verify the real {@code tweaks/hello-legacy} project
 * through the CLI, including tampering and determinism. Needs ANDROID_HOME for d8.
 */
class PackagingEndToEndTest {

    @TempDir
    Path tmp;

    private Path project;
    private final ByteArrayOutputStream log = new ByteArrayOutputStream();

    @BeforeEach
    void copyHelloLegacy() throws Exception {
        assumeTrue(System.getenv("ANDROID_HOME") != null, "ANDROID_HOME not set");
        Path source = Paths.get(System.getProperty("ple.helloLegacyDir"));
        project = tmp.resolve("hello");
        try (Stream<Path> s = Files.walk(source)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path rel = source.relativize(p);
                if (rel.toString().startsWith("build")) {
                    continue;
                }
                Path dst = project.resolve(rel.toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dst);
                } else {
                    Files.copy(p, dst, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        assertEquals(0, run("build", project.toString()), log::toString);
    }

    private int run(String... args) {
        PrintStream ps = new PrintStream(log, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @Test
    void signedPackageVerifiesOnlyWithTrustedKey() throws Exception {
        Path key = tmp.resolve("keys/author");
        Path other = tmp.resolve("keys/other");
        assertEquals(0, run("keygen", key.toString()));
        assertEquals(0, run("keygen", other.toString()));
        Path ple = tmp.resolve("hello.ple");
        assertEquals(0, run("pack", project.toString(), "--key", key + ".key", "--output", ple.toString()), log::toString);

        assertEquals(Main.OK, run("verify", ple.toString(), "--trust", key + ".pub"), log::toString);
        assertEquals(Main.VERIFY_FAILED, run("verify", ple.toString(), "--trust", other + ".pub"));
        assertEquals(Main.VERIFY_FAILED, run("verify", ple.toString()));
        assertEquals(Main.OK, run("verify", ple.toString(), "--allow-untrusted"));
        assertEquals(Main.OK, run("inspect", ple.toString()));
    }

    @Test
    void unsignedThenSigned() throws Exception {
        Path key = tmp.resolve("k");
        assertEquals(0, run("keygen", key.toString()));
        Path ple = tmp.resolve("u.ple");
        assertEquals(0, run("pack", project.toString(), "--output", ple.toString()));
        assertEquals(Main.VERIFY_FAILED, run("verify", ple.toString(), "--trust", key + ".pub"));
        assertEquals(Main.OK, run("verify", ple.toString(), "--allow-untrusted"));
        assertEquals(0, run("sign", ple.toString(), "--key", key + ".key"), log::toString);
        assertEquals(Main.OK, run("verify", ple.toString(), "--trust", key + ".pub"));
    }

    /**
     * Security property: flipping any single bit of a signed package never changes what gets installed. Either
     * verification fails, or the flip hit ZIP metadata that does not affect content (times, versions, attributes,
     * data-descriptor copies) — then every file extracted the way the engine extracts it is byte-identical.
     */
    @Test
    void noSingleBitFlipChangesInstalledContent() throws Exception {
        Path key = tmp.resolve("k");
        assertEquals(0, run("keygen", key.toString()));
        Path ple = tmp.resolve("s.ple");
        assertEquals(0, run("pack", project.toString(), "--key", key + ".key", "--output", ple.toString()));
        java.util.Map<String, byte[]> original = extractAll(ple);
        byte[] good = Files.readAllBytes(ple);
        int rejected = 0;
        Path tampered = tmp.resolve("t.ple");
        for (int i = 0; i < good.length; i++) {
            byte[] bad = good.clone();
            bad[i] ^= 0x01;
            Files.write(tampered, bad);
            if (run("verify", tampered.toString(), "--trust", key + ".pub") != Main.OK) {
                rejected++;
                continue;
            }
            java.util.Map<String, byte[]> got = extractAll(tampered);
            assertEquals(original.keySet(), got.keySet(), "file set changed by flipping byte " + i);
            for (String path : original.keySet()) {
                assertArrayEquals(original.get(path), got.get(path), "content of " + path + " changed by byte " + i);
            }
        }
        // Sanity: the overwhelming majority of flips (all content and signature bytes) must be rejected outright.
        assertTrue(rejected > good.length * 0.8, "only " + rejected + "/" + good.length + " flips rejected");
    }

    private static java.util.Map<String, byte[]> extractAll(Path ple) throws Exception {
        net.ple.format.pkg.PackageReadResult r = net.ple.format.pkg.PackageReader.read(ple.toFile());
        assertTrue(r.isOk(), () -> "package unreadable: " + r.issues());
        java.util.Map<String, byte[]> files = new java.util.TreeMap<>();
        try (net.ple.format.pkg.PackageContents c = r.contents()) {
            for (String path : c.files()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                c.extract(path, out);
                files.put(path, out.toByteArray());
            }
        }
        return files;
    }

    @Test
    void packIsDeterministic() throws Exception {
        Path a = tmp.resolve("a.ple");
        Path b = tmp.resolve("b.ple");
        assertEquals(0, run("pack", project.toString(), "--output", a.toString()));
        assertEquals(0, run("pack", project.toString(), "--output", b.toString()));
        assertArrayEquals(Files.readAllBytes(a), Files.readAllBytes(b));
    }

    @Test
    void packWithoutBuildTellsWhatToDo() throws Exception {
        Files.delete(project.resolve("build/ple/classes.dex"));
        assertEquals(Main.NO_INPUT, run("pack", project.toString()));
        assertTrue(log.toString().contains("run: ple build"));
    }

    @Test
    void keygenRefusesOverwrite() {
        Path key = tmp.resolve("k");
        assertEquals(0, run("keygen", key.toString()));
        assertEquals(Main.CANT_CREATE, run("keygen", key.toString()));
    }
}
