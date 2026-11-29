package net.ple.cli;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs javac + d8 for real; skipped when no Android SDK is configured (ANDROID_HOME). */
class BuildCommandTest {

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream log = new ByteArrayOutputStream();

    private int run(String... args) {
        PrintStream ps = new PrintStream(log, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @Test
    void initThenBuildProducesDex035() throws Exception {
        assumeTrue(System.getenv("ANDROID_HOME") != null, "ANDROID_HOME not set");
        Path dir = tmp.resolve("t");
        assertEquals(0, run("init", dir.toString(), "--id", "net.example.build-test"));
        assertEquals(0, run("build", dir.toString()), log::toString);
        byte[] dex = Files.readAllBytes(dir.resolve("build/ple/classes.dex"));
        assertArrayEquals("dex\n035\0".getBytes(StandardCharsets.US_ASCII), Arrays.copyOf(dex, 8));
    }

    @Test
    void compileErrorIsDataError() throws Exception {
        assumeTrue(System.getenv("ANDROID_HOME") != null, "ANDROID_HOME not set");
        Path dir = tmp.resolve("t");
        assertEquals(0, run("init", dir.toString(), "--id", "net.example.broken"));
        Path src = dir.resolve("src/main/java/net/example/broken/BrokenTweak.java");
        Files.writeString(src, Files.readString(src).replace("super.onLoad(ctx);", "super.onLoad(ctx); int x = ;"));
        assertEquals(Main.DATA_ERR, run("build", dir.toString()));
    }

    @Test
    void missingManifestIsNoInput() {
        assertEquals(Main.NO_INPUT, run("build", tmp.toString()));
    }

    @Test
    void versionNamesCompareNumerically() {
        assertEquals(-1, Integer.signum(AndroidSdk.compareVersionNames("android-34", "android-37.0")));
        assertEquals(1, Integer.signum(AndroidSdk.compareVersionNames("36.0.0", "34.0.0")));
        assertEquals(1, Integer.signum(AndroidSdk.compareVersionNames("30.0.10", "30.0.3")));
    }
}
