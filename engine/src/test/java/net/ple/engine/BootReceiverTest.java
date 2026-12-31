package net.ple.engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BootReceiverTest {

    @TempDir
    File dir;

    @Test
    void aBootThatDidNotLastIsFollowedByOneWithoutTheEngine() {
        File marker = new File(dir, "boot-started");
        assertTrue(BootReceiver.claimStart(marker));
        assertFalse(BootReceiver.claimStart(marker));
        assertTrue(BootReceiver.claimStart(marker));
    }

    @Test
    void aBootThatLastedDoesNotStopTheNextOne() {
        File marker = new File(dir, "boot-started");
        assertTrue(BootReceiver.claimStart(marker));
        assertTrue(marker.delete());
        assertTrue(BootReceiver.claimStart(marker));
    }
}
