package net.ple.manager;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

/**
 * Phase 0 placeholder screen: proves the APK installs and starts on API 9+.
 * Shows app version, platform version and ABI so smoke tests can assert on logcat.
 */
public final class MainActivity extends Activity {

    private static final String TAG = "PLe";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        String versionName = readVersionName();
        String status = getString(R.string.status_format,
                getString(R.string.app_name), versionName,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT, primaryAbi());

        TextView view = (TextView) findViewById(R.id.status);
        view.setText(status);

        // Smoke tests (scripts/emu-smoke.sh) wait for this exact marker.
        Log.i(TAG, "PLE_SMOKE_OK sdk=" + Build.VERSION.SDK_INT + " version=" + versionName);
    }

    private String readVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            // Cannot happen for our own package; log instead of crashing the placeholder UI.
            Log.w(TAG, "Own package not found", e);
            return "?";
        }
    }

    @SuppressWarnings("deprecation") // Build.CPU_ABI is the only option below API 21.
    private static String primaryAbi() {
        if (Build.VERSION.SDK_INT >= 21) {
            String[] abis = Build.SUPPORTED_ABIS;
            if (abis != null && abis.length > 0) {
                return abis[0];
            }
        }
        return Build.CPU_ABI;
    }
}
