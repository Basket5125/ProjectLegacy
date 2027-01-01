package net.ple.manager;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;

import net.ple.engine.client.EngineClient;

/**
 * Has nothing to see of its own. Opened from the notification after a restart: Android 4.x then wants the user to allow
 * the VPN once more. After a yes the engine puts the VPN and the tweaks back.
 */
@TargetApi(14)
public class VpnResumeActivity extends Activity {

    private static final int REQUEST = 1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            return; // The dialog is open already; its answer comes here.
        }
        try {
            Intent i = VpnService.prepare(this);
            if (i != null) {
                startActivityForResult(i, REQUEST);
                return;
            }
            apply(this);
        } catch (RuntimeException e) {
            // Some ROMs drop the system's VPN dialog (ActivityNotFoundException) or fail inside prepare (NPE).
            Ui.toast(this, getString(R.string.vpn_dialog_missing));
        }
        finish();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK) {
            apply(this);
        } else {
            Ui.toast(this, getString(R.string.vpn_denied));
        }
        finish();
    }

    static void apply(final Activity a) {
        Clients.engine(a).repair(new EngineClient.Result<String>() {
            @Override
            public void ok(String value) {
                // The notification of the engine says that it runs.
            }

            @Override
            public void error(final String message) {
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Ui.toast(a, message);
                    }
                });
            }
        });
    }
}
