package net.ple.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AppUpdateTest {

    @Test
    void comparesDottedVersions() {
        assertEquals(1, AppUpdate.compare("v0.2.0", "0.1.10"));
        assertEquals(-1, AppUpdate.compare("0.1.9", "v0.1.10"));
        assertEquals(0, AppUpdate.compare("v1.0", "1.0.0"));
        assertEquals(0, AppUpdate.compare("v0.1.0-beta", "0.1.0"));
        assertEquals(1, AppUpdate.compare("1.0.0", "0.0.1"));
    }

    @Test
    void plainStripsPrefixAndSuffix() {
        assertEquals("0.1.0", AppUpdate.plain("v0.1.0-rc1"));
    }
}
