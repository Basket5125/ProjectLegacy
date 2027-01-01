package net.ple.engine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.io.IOException;
import net.ple.engine.caps.RootCapability;
import net.ple.engine.caps.VpnCapability;
import net.ple.engine.state.EngineState;

/**
 * Restores the engine after a reboot (prompt §3) — only if some tweak was installed, so a fresh install of PLE
 * does not start a foreground service nobody asked for. If the phone went down again soon after the previous
 * start at boot (some locked phones restart when {@code /system} is written), this start is skipped, so PLE
 * can never keep the phone in a boot loop.
 */
public final class BootReceiver extends BroadcastReceiver {

    /** How long the engine must have run after a boot before the boot counts as good. */
    static final long SETTLED_MS = 3 * 60 * 1000;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        File state = new File(context.getFilesDir(), "ple/state.json");
        if (!state.isFile()) {
            return;
        }
        if (!vpnOnly(state) && !claimStart(marker(context.getFilesDir()))) {
            Notifications.alert(context, "PLE did not start",
                    "The phone restarted right after PLE started last time. Open PLE and turn on \"Use VPN mode even"
                            + " with root\" in Settings.");
            return;
        }
        EngineService.start(context);
    }

    /** Nothing but the VPN was in use: then PLE changes no system file, and no start of it can restart the phone. */
    static boolean vpnOnly(File state) {
        try {
            java.util.Collection<String> active = EngineState.load(state).activeCapabilities();
            return active.contains(VpnCapability.ID) && !active.contains(RootCapability.ID);
        } catch (IOException e) {
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static File marker(File filesDir) {
        return new File(filesDir, "ple/boot-started");
    }

    /**
     * Notes that a start at boot begins. False if the note of the previous boot is still there: that start did not
     * last {@link #SETTLED_MS}. The note is removed then, so the boot after this one tries again.
     */
    static boolean claimStart(File marker) {
        if (marker.exists()) {
            marker.delete();
            return false;
        }
        try {
            marker.createNewFile();
        } catch (IOException e) {
            // Without the note this boot is simply not guarded.
        }
        return true;
    }
}
