package net.ple.engine.tweak;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.ple.engine.log.EngineLogImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An update that was cut short must not lose the tweak. */
class TweakManagerTest {

    private static final String ID = "net.example.t";

    @TempDir
    Path root;

    private void write(String dir, String version) throws Exception {
        Path d = Files.createDirectories(root.resolve("tweaks").resolve(dir));
        String json = version == null ? "" : "{\"formatVersion\":1,\"id\":\"" + ID + "\",\"name\":\"T\",\"version\":\""
                + version + "\",\"author\":{\"name\":\"A\"},\"sdkVersion\":1,"
                + "\"intercept\":[{\"host\":\"a.example.com\"}],\"entryPoint\":\"net.example.T\"}";
        Files.write(d.resolve("manifest.json"), json.getBytes(StandardCharsets.UTF_8));
    }

    private TweakManager manager() {
        return new TweakManager(root.toFile(), new File(root.toFile(), "dex"), null, new EngineLogImpl());
    }

    private boolean previousLeft() {
        return Files.exists(root.resolve("tweaks").resolve(ID + ".old"));
    }

    @Test
    void theVersionBeforeComesBackWhenTheNewOneIsMissing() throws Exception {
        write(ID + ".old", "1.0.0");
        assertEquals("1.0.0", manager().manifest(ID).version().toString());
        assertFalse(previousLeft());
    }

    @Test
    void theVersionBeforeComesBackWhenTheNewOneIsEmpty() throws Exception {
        write(ID + ".old", "1.0.0");
        write(ID, null);
        assertEquals("1.0.0", manager().manifest(ID).version().toString());
    }

    @Test
    void aFinishedUpdateStays() throws Exception {
        write(ID + ".old", "1.0.0");
        write(ID, "1.1.0");
        assertEquals("1.1.0", manager().manifest(ID).version().toString());
        assertFalse(previousLeft());
    }

    @Test
    void nothingIsMadeUp() {
        assertNull(manager().manifest(ID));
    }
}
