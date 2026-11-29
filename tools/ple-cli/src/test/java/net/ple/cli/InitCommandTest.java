package net.ple.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InitCommandTest {

    @TempDir
    Path tmp;

    private int run(String... args) {
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(sink, true, StandardCharsets.UTF_8);
        return new Main(ps, ps).run(args);
    }

    @Test
    void createsSkeleton() throws Exception {
        Path dir = tmp.resolve("t");
        assertEquals(0, run("init", dir.toString(), "--id", "net.example.pinterest-legacy", "--host", "api.pinterest.com"));
        String manifest = Files.readString(dir.resolve("manifest.json"));
        assertTrue(manifest.contains("\"entryPoint\": \"net.example.pinterest_legacy.PinterestLegacyTweak\""));
        assertTrue(manifest.contains("\"host\": \"api.pinterest.com\""));
        assertTrue(Files.isRegularFile(dir.resolve("src/main/java/net/example/pinterest_legacy/PinterestLegacyTweak.java")));
        assertTrue(Files.isDirectory(dir.resolve("assets")));
    }

    @Test
    void refusesNonEmptyDir() throws Exception {
        Files.writeString(tmp.resolve("x"), "x");
        assertEquals(Main.CANT_CREATE, run("init", tmp.toString(), "--id", "net.example.a"));
    }

    @Test
    void rejectsBadInput() {
        assertEquals(Main.USAGE, run("init", tmp.resolve("a").toString(), "--id", "Bad.Id"));
        assertEquals(Main.USAGE, run("init", tmp.resolve("b").toString(), "--id", "net.x", "--host", "*.x.com"));
        assertEquals(Main.USAGE, run("init", tmp.resolve("c").toString()));
        assertEquals(Main.USAGE, run("init"));
        assertEquals(Main.USAGE, run("nope"));
    }

    @Test
    void namesFromIds() {
        assertEquals("net.example.class_.my_tweak", InitCommand.javaPackage("net.example.class.my-tweak"));
        assertEquals("HelloTweak", InitCommand.className("net.ple.hello-tweak"));
        assertEquals("T9liveTweak", InitCommand.className("net.ple.9live"));
        assertEquals("Pinterest Legacy", InitCommand.defaultName("net.example.pinterest-legacy"));
    }
}
