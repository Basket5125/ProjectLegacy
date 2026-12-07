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
            engine.installFile(intent.getStringExtra("path"), intent.getBooleanExtra("allowAllTraffic", false), cb);
        } else if (action.equals("ENABLE")) {
            engine.enable(id, intent.getBooleanExtra("allowAllTraffic", false), cb);
        } else if (action.equals("DISABLE")) {
            engine.disable(id, cb);
        } else if (action.equals("UNINSTALL")) {
            engine.uninstall(id, cb);
        } else if (action.equals("UPSTREAM_GET")) {
            engine.upstreamGet(intent.getStringExtra("url"), cb);
        } else if (action.equals("REPO_ADD")) {
            engine.addRepo(intent.getStringExtra("url"), intent.getStringExtra("label"), cb);
        } else if (action.equals("REPO_REMOVE")) {
            engine.removeRepo(intent.getStringExtra("url"), cb);
        } else if (action.equals("REPO_REFRESH")) {
            engine.refreshRepos(cb);
        } else if (action.equals("REPO_BROWSE")) {
            engine.browse(intent.getStringExtra("query"), cb);
        } else if (action.equals("REPO_INSTALL")) {
            engine.installFromRepo(id, intent.getBooleanExtra("allowAllTraffic", false), cb);
        } else if (action.equals("REPO_UPDATES")) {
            engine.checkUpdates(cb);
        } else if (action.equals("REPO_UPDATE_ALL")) {
            engine.updateAll(intent.getBooleanExtra("allowAllTraffic", false), cb);
        } else if (action.equals("UNINSTALL_CASCADE")) {
            engine.uninstall(id, true, cb);
        } else if (action.equals("CLIENT_CHECK")) {
            clientCheck(context, intent.getStringExtra("path"));
        } else if (action.equals("EXPORT_CA")) {
            engine.exportCaCertificate(cb);
        } else if (action.equals("SET_PREFER_VPN")) {
            engine.setPreferVpn(intent.getBooleanExtra("enabled", true), cb);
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

    /**
     * Exercises the real IPC path (MessengerEngineClient to EngineService) the manager UI uses: inspect (if a path is
     * given), systemInfo, listTweaks, getPrefs and logHistory; one PLE_TEST result line each, then closes the client.
     */
    private static void clientCheck(Context context, String path) {
        final net.ple.engine.client.MessengerEngineClient client =
                new net.ple.engine.client.MessengerEngineClient(context);
        final int[] remaining = {path != null ? 5 : 4};
        final Runnable maybeClose = new Runnable() {
            @Override
            public void run() {
                if (--remaining[0] == 0) {
                    client.close();
                }
            }
        };
        if (path != null) {
            client.inspectFile(path, json("CLIENT_INSPECT", maybeClose));
        }
        client.systemInfo(json("CLIENT_SYSTEM_INFO", maybeClose));
        client.listTweaks(json("CLIENT_LIST_TWEAKS", maybeClose));
        client.getPrefs(json("CLIENT_PREFS", maybeClose));
        client.logHistory(null, 3, json("CLIENT_LOG_HISTORY", maybeClose));
    }

    private static <T> net.ple.engine.client.EngineClient.Result<T> json(final String action, final Runnable after) {
        return new net.ple.engine.client.EngineClient.Result<T>() {
            @Override
            public void ok(T value) {
                result(action, null, true, net.ple.engine.client.ModelJson.write(value));
                after.run();
            }

            @Override
            public void error(String message) {
                result(action, null, false, message);
                after.run();
            }
        };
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
