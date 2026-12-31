package net.ple.tweaks.ytmodern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which app versions get the newer screens: the older ones must stay with the original code. */
class ModernTest {

    private static boolean known(String version) {
        return AppVersion.parse(version).inKnownRange();
    }

    @Test
    void newScreensAreForTheirVersionsOnly() {
        assertTrue(known("15.33.34"));
        assertTrue(known("16.01.35"));
        assertTrue(known("17.34.36"));
        assertFalse(known("5.2.27"));
        assertFalse(known("12.17.54"));
        assertFalse(known("14.38.53"));
        assertFalse(known("19.01.34"));
    }

    @Test
    void unreadableVersionsAreNotNew() {
        assertFalse(known(null));
        assertFalse(known(""));
        assertFalse(known("abc"));
    }

    @Test
    void versionIsReadFromTheUserAgent() {
        assertEquals("16.01.35", Modern.versionOfAgent("com.google.android.youtube/16.01.35 (Linux; U; Android 5.0) gzip"));
        assertNull(Modern.versionOfAgent("Mozilla/5.0"));
        assertNull(Modern.versionOfAgent(null));
    }

    @Test
    void videoIdIsReadFromAPlayerRequest() {
        byte[] id = "dQw4w9WgXcQ".getBytes();
        byte[] request = new byte[id.length + 2];
        request[0] = 2 << 3 | 2;
        request[1] = (byte) id.length;
        System.arraycopy(id, 0, request, 2, id.length);
        assertEquals("dQw4w9WgXcQ", Modern.videoIdOf(request));
        assertNull(Modern.videoIdOf(new byte[]{18, 50, 1}));
    }
}
