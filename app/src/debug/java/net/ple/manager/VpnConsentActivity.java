package net.ple.manager;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.util.Log;

/**
 * DEBUG BUILDS ONLY (scripts/e2e.sh --no-root): opens the system VPN consent dialog for P:Le so the E2E script can
 * accept it with input events. VpnService.prepare() must be called by an activity of the app itself.
 */
@TargetApi(14)
public final class VpnConsentActivity extends Activity {

    private static final String TAG = "PLE_TEST";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent i = VpnService.prepare(this);
        if (i == null) {
            Log.i(TAG, "PLE_TEST vpn-consent already-granted");
            finish();
            return;
        }
        startActivityForResult(i, 1);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        Log.i(TAG, "PLE_TEST vpn-consent " + (resultCode == RESULT_OK ? "granted" : "denied"));
        finish();
    }
}
