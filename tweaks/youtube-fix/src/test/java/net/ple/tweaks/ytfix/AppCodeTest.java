package net.ple.tweaks.ytfix;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import net.ple.sdk.RootAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppCodeTest {
    @TempDir
    File dir;

    /** Runs the commands here; the phone's {@code am} is left out. */
    private final RootAccess shell = new RootAccess() {
        @Override
        public Result run(String command, long timeout) throws IOException {
            try {
                Process p = new ProcessBuilder("sh", "-c", command.replace("am force-stop " + AppCode.PACKAGE, "true"))
                        .redirectErrorStream(true).start();
                while (p.getInputStream().read() >= 0) { }
                return new Result(p.waitFor(), "", "");
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }
    };

    private static byte[] app(String signature) {
        byte[] b = new byte[5300000];
        new java.util.Random(1).nextBytes(b);
        System.arraycopy(new byte[] {'d', 'e', 'y', '\n', '0', '3', '6', 0, 40, 0, 0, 0}, 0, b, 0, 12);
        for (int i = 0; i < 20; i++) {
            b[52 + i] = (byte) Integer.parseInt(signature.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    @Test
    void changesAndPutsBack() throws Exception {
        for (String[] version : AppCode.VERSIONS) {
            File code = new File(dir, "app.dex");
            byte[] before = app(version[0]);
            Files.write(code.toPath(), before);
            assertTrue(AppCode.set(shell, dir, code, true));
            assertFalse(AppCode.set(shell, dir, code, true));
            byte[] after = Files.readAllBytes(code.toPath());
            int colon = version[version.length - 1].indexOf(':');
            int call = 40 + Integer.parseInt(version[version.length - 1].substring(0, colon));
            assertTrue(after[call] == 0x71 && after.length == before.length);

            // An earlier version of this tweak left another text there: the app's own code is still what comes back.
            int text = 40 + Integer.parseInt(version[1].substring(0, version[1].indexOf(':')));
            after[text + 1] ^= 1;
            Files.write(code.toPath(), after);
            assertTrue(AppCode.set(shell, dir, code, true));
            assertTrue(AppCode.set(shell, dir, code, false));
            assertArrayEquals(before, Files.readAllBytes(code.toPath()));
        }
    }

    @Test
    void leavesAnotherVersionAlone() throws Exception {
        File code = new File(dir, "app.dex");
        byte[] before = app("0000000000000000000000000000000000000000");
        Files.write(code.toPath(), before);
        assertThrows(IOException.class, () -> AppCode.set(shell, dir, code, true));
        assertArrayEquals(before, Files.readAllBytes(code.toPath()));
    }
}
