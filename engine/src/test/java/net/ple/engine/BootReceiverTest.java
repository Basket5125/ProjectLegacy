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

    @Test
    void onlyTheVpnNeedsNoProtection() throws Exception {
        File file = new File(dir, "state.json");
        net.ple.engine.state.EngineState state = net.ple.engine.state.EngineState.load(file);
        state.save();
        assertFalse(BootReceiver.vpnOnly(file));
        state.setCapabilityActive("vpn", true);
        state.save();
        assertTrue(BootReceiver.vpnOnly(file));
        state.setCapabilityActive("root", true);
        state.save();
        assertFalse(BootReceiver.vpnOnly(file));
    }
}
