package net.ple.engine.test;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import java.util.List;
import net.ple.engine.Engine;
import net.ple.engine.EngineService;

/**
 * DEBUG BUILDS ONLY (ADR-0012 §2): drives the engine from {@code scripts/e2e.sh} without UI. Protected by
 * {@code android.permission.DUMP} (granted to adb shell, not to apps). Contract: see the header of scripts/e2e.sh —
 * accept with result code 1, then log exactly one {@code PLE_TEST result ...} line per request.
 */
public final class TestControlReceiver extends BroadcastReceiver {

    private static final String TAG = "PLE_TEST";
    private static final String PREFIX = "net.ple.engine.test.";

    @Override
    public void onReceive(Context context, Intent intent) {
        String full = intent.getAction();
        if (full == null || !full.startsWith(PREFIX)) {
            return;
        }
        final String action = full.substring(PREFIX.length());
        final String id = intent.getStringExtra("id");
        setResultCode(1);
        setResultData("accepted");
        EngineService.start(context);
        Engine engine = Engine.get(context);
        Engine.Callback cb = new Engine.Callback() {
            @Override
            public void done(boolean ok, String message) {
                result(action, id, ok, message);
            }
        };
        if (action.equals("INSTALL_FILE")) {
            engine.installFile(intent.getStringExtra("path"), cb);
        } else if (action.equals("ENABLE")) {
            engine.enable(id, cb);
        } else if (action.equals("DISABLE")) {
            engine.disable(id, cb);
        } else if (action.equals("UNINSTALL")) {
            engine.uninstall(id, cb);
        } else if (action.equals("UPSTREAM_GET")) {
            engine.upstreamGet(intent.getStringExtra("url"), cb);
        } else if (action.equals("STATUS")) {
            engine.status(new Engine.StatusCallback() {
                @Override
                public void status(List<String> lines) {
                    for (String l : lines) {
                        Log.i(TAG, "PLE_TEST status " + l);
                    }
                    result(action, id, true, lines.size() + " line(s)");
                }
            });
        } else {
            result(action, id, false, "unknown action");
        }
    }

    private static void result(String action, String id, boolean ok, String message) {
        String line = "PLE_TEST result action=" + action + " id=" + (id != null ? id : "-") + " status="
                + (ok ? "ok" : "error") + " message=" + String.valueOf(message).replace('\n', ' ');
        if (ok) {
            Log.i(TAG, line);
        } else {
            Log.e(TAG, line);
        }
    }
}
