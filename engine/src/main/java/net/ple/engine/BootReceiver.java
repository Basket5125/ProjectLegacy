package net.ple.engine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.io.File;

/**
 * Restores the engine after a reboot (prompt §3) — only if some tweak was installed, so a fresh install of P:Le
 * does not start a foreground service nobody asked for.
 */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        if (new File(context.getFilesDir(), "ple/state.json").isFile()) {
            EngineService.start(context);
        }
    }
}
