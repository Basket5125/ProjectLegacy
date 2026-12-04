package net.ple.cli;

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

/** {@code ple repo index/verify} on a real package built from tweaks/hello-legacy (needs ANDROID_HOME for d8). */
class RepoCommandTest {

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();
    private Path repo;
    private Path key;

    private int run(String... args) {
        PrintStream ps = new PrintStream(log, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @BeforeEach
    void buildRepo() throws Exception {
        assumeTrue(System.getenv("ANDROID_HOME") != null, "ANDROID_HOME not set");
        Path source = Paths.get(System.getProperty("ple.helloLegacyDir"));
        Path project = tmp.resolve("hello");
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
        key = tmp.resolve("keys/repo");
        assertEquals(0, run("keygen", key.toString()));
        assertEquals(0, run("build", project.toString()), log::toString);
        repo = tmp.resolve("repo");
        Files.createDirectories(repo.resolve("packages"));
        assertEquals(0, run("pack", project.toString(), "--key", key + ".key", "--output",
                repo.resolve("packages/hello.ple").toString()), log::toString);
        assertEquals(0, run("repo", "index", repo.resolve("packages").toString(), "--key", key + ".key", "--trust",
                key + ".pub"), log::toString);
    }

    @Test
    void indexVerifiesWithTrustedKey() {
        assertEquals(Main.OK, run("repo", "verify", repo.toString(), "--trust", key + ".pub"), log::toString);
        assertTrue(log.toString().contains("ok    net.ple.hello-legacy@1.0.0  packages/hello.ple"), log::toString);
    }

    @Test
    void tamperedIndexOrPackageFails() throws Exception {
        Path index = repo.resolve("index.json");
        byte[] good = Files.readAllBytes(index);
        Files.write(index, new String(good, StandardCharsets.UTF_8).replace("P:Le", "P:LE")
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(Main.VERIFY_FAILED, run("repo", "verify", repo.toString(), "--trust", key + ".pub"));
        Files.write(index, good);
        Path pkg = repo.resolve("packages/hello.ple");
        byte[] p = Files.readAllBytes(pkg);
        p[p.length / 2] ^= 1;
        Files.write(pkg, p);
        assertEquals(Main.VERIFY_FAILED, run("repo", "verify", repo.toString(), "--trust", key + ".pub"));
    }

    @Test
    void unknownKeyAndUsageErrors() throws Exception {
        Path other = tmp.resolve("keys/other");
        assertEquals(0, run("keygen", other.toString()));
        assertEquals(Main.VERIFY_FAILED, run("repo", "verify", repo.toString(), "--trust", other + ".pub"));
        assertEquals(Main.USAGE, run("repo", "verify", repo.toString()));
        assertEquals(Main.USAGE, run("repo", "nope", "x"));
    }
}
