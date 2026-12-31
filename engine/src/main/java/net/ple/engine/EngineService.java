package net.ple.engine;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.client.ModelJson;
import net.ple.engine.log.EngineLogImpl;

/**
 * Foreground service hosting the {@link Engine} in process {@code :engine} (prompt §3). IPC with the manager UI via
 * {@link Messenger}:
 * <ul>
 *   <li>request: {@code what} = one of the {@code MSG_*} codes, {@code arg1} = caller's request id, {@code replyTo}
 *       set, parameters in the data {@link Bundle} ({@code KEY_*});</li>
 *   <li>reply: same {@code what}, {@code arg1} = request id, {@code arg2} = 1 on success / 0 on failure,
 *       {@link #KEY_MESSAGE} = human-readable text, or JSON ({@code ModelJson}) for data requests;
 *       {@link #KEY_LINES} for {@link #MSG_STATUS};</li>
 *   <li>live log: after {@link #MSG_SUBSCRIBE_LOG}, {@link #MSG_LOG_ENTRY} messages with {@link #KEY_MESSAGE} =
 *       a {@code Model.LogEntry} as JSON.</li>
 * </ul>
 * The client side is {@code net.ple.engine.client.MessengerEngineClient}.
 */
public final class EngineService extends Service {

    public static final int MSG_STATUS = 1;
    public static final int MSG_INSTALL_FILE = 2;
    public static final int MSG_ENABLE = 3;
    /** Param {@link #KEY_CASCADE}. */
    public static final int MSG_DISABLE = 4;
    /** Param {@link #KEY_CASCADE}. */
    public static final int MSG_UNINSTALL = 5;
    /** Subscribe {@code replyTo} to live log entries ({@link #MSG_LOG_ENTRY}). */
    public static final int MSG_SUBSCRIBE_LOG = 6;
    public static final int MSG_UNSUBSCRIBE_LOG = 7;
    /** Reply: {@code Model.SystemInfo}. */
    public static final int MSG_SYSTEM_INFO = 8;
    /** Reply: list of {@code Model.TweakInfo}. */
    public static final int MSG_LIST_TWEAKS = 9;
    /** Param {@link #KEY_PATH}; reply: {@code Model.InstallPreview}. */
    public static final int MSG_INSPECT_FILE = 10;
    /** Reply: list of {@code Model.SettingValue}. */
    public static final int MSG_GET_SETTINGS = 11;
    /** Param {@link #KEY_JSON}: object of setting key to value. */
    public static final int MSG_SET_SETTINGS = 12;
    /** Params {@link #KEY_ID} (optional), {@link #KEY_MAX}; reply: list of {@code Model.LogEntry}. */
    public static final int MSG_LOG_HISTORY = 13;
    public static final int MSG_CLEANUP_SYSTEM = 14;
    public static final int MSG_REGENERATE_CA = 15;
    /** Reply message: path of the exported PEM file. */
    public static final int MSG_EXPORT_CA = 16;
    public static final int MSG_REPAIR = 17;
    /** Reply: {@code Model.Prefs}. */
    public static final int MSG_GET_PREFS = 18;
    /** Param {@link #KEY_ENABLED}. */
    public static final int MSG_SET_DEVELOPER_MODE = 19;
    /** Params {@link #KEY_KEY_FILE}, {@link #KEY_LABEL}. */
    public static final int MSG_ADD_TRUSTED_KEY = 20;
    /** Param {@link #KEY_KEY_ID}. */
    public static final int MSG_REMOVE_TRUSTED_KEY = 21;
    /** Reply: list of {@code Model.RepoInfo}. */
    public static final int MSG_LIST_REPOS = 22;
    /** Params {@link #KEY_URL}, {@link #KEY_LABEL}. */
    public static final int MSG_ADD_REPO = 23;
    /** Param {@link #KEY_URL}. */
    public static final int MSG_REMOVE_REPO = 24;
    public static final int MSG_REFRESH_REPOS = 25;
    /** Param {@link #KEY_QUERY}; reply: list of {@code Model.AvailableTweak}. */
    public static final int MSG_BROWSE = 26;
    /** Param {@link #KEY_ID}; reply: JSON list of plan lines. */
    public static final int MSG_PLAN_INSTALL = 27;
    /** Param {@link #KEY_ID}. */
    public static final int MSG_INSTALL_FROM_REPO = 28;
    /** Reply: list of {@code Model.AvailableTweak}. */
    public static final int MSG_CHECK_UPDATES = 29;
    /** Param {@link #KEY_ID}. */
    public static final int MSG_UPDATE = 30;
    public static final int MSG_UPDATE_ALL = 31;
    public static final int MSG_SET_PREFER_VPN = 32;
    public static final int MSG_REQUEST_ROOT = 33;
    /** Params {@link #KEY_ID}, {@link #KEY_FEATURE}, {@link #KEY_ENABLED} (ADR-0015). */
    public static final int MSG_SET_FEATURE = 34;
    public static final int MSG_CLEAR_CACHE = 35;
    /** Param {@link #KEY_ENABLED} (true = hide the ongoing notification); reply: text. */
    public static final int MSG_SET_HIDE_NOTIFICATION = 36;

    /** Re-applies the ongoing notification after the "hide notification" setting changed. */
    static final String ACTION_APPLY_NOTIFICATION = "net.ple.engine.APPLY_NOTIFICATION";
    public static final String KEY_FEATURE = "feature";
    public static final int MSG_LOG_ENTRY = 100;

    public static final String KEY_ID = "id";
    public static final String KEY_PATH = "path";
    public static final String KEY_MESSAGE = "message";
    public static final String KEY_LINES = "lines";
    public static final String KEY_CASCADE = "cascade";
    public static final String KEY_JSON = "json";
    public static final String KEY_MAX = "max";
    public static final String KEY_ENABLED = "enabled";
    /** Explicit user consent for tweaks that see all traffic (ADR-0016); absent = false. */
    public static final String KEY_ALLOW_ALL_TRAFFIC = "allowAllTraffic";
    public static final String KEY_KEY_FILE = "keyFile";
    public static final String KEY_LABEL = "label";
    public static final String KEY_KEY_ID = "keyId";
    public static final String KEY_URL = "url";
    public static final String KEY_QUERY = "query";

    private final List<Messenger> logSubscribers = new CopyOnWriteArrayList<Messenger>();
    private Messenger messenger;
    private Engine engine;
    private final EngineLogImpl.Listener forwarder = new EngineLogImpl.Listener() {
        @Override
        public void onEntry(EngineLogImpl.Entry entry) {
            if (logSubscribers.isEmpty()) {
                return;
            }
            String json = ModelJson.write(Engine.toModel(entry));
            for (Messenger m : logSubscribers) {
                Message msg = Message.obtain(null, MSG_LOG_ENTRY);
                Bundle b = new Bundle();
                b.putString(KEY_MESSAGE, json);
                msg.setData(b);
                try {
                    m.send(msg);
                } catch (RemoteException e) {
                    logSubscribers.remove(m);
                }
            }
        }
    };

    /** Starts (or keeps alive) the engine service. */
    public static void start(Context context) {
        context.startService(new Intent(context, EngineService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        engine = Engine.get(this);
        engine.log().addListener(forwarder);
        messenger = new Messenger(new IncomingHandler(Looper.getMainLooper()));
        Notifications.applyOngoing(this, "Engine running");
        final java.io.File bootMarker = BootReceiver.marker(getFilesDir());
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                bootMarker.delete();
            }
        }, BootReceiver.SETTLED_MS);
        engine.restore(new Engine.Callback() {
            @Override
            public void done(boolean ok, String message) {
                // Logged by the engine; nothing else to do.
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_APPLY_NOTIFICATION.equals(intent.getAction())) {
            Notifications.applyOngoing(this, "Engine running");
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    @Override
    public void onDestroy() {
        engine.log().removeListener(forwarder);
        super.onDestroy();
    }

    private final class IncomingHandler extends Handler {
        IncomingHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            final Messenger reply = msg.replyTo;
            final int what = msg.what;
            final int requestId = msg.arg1;
            Bundle data = msg.getData();
            if (data == null) {
                data = new Bundle();
            }
            String id = data.getString(KEY_ID);
            boolean cascade = data.getBoolean(KEY_CASCADE, false);
            Engine.Callback cb = new Engine.Callback() {
                @Override
                public void done(boolean ok, String message) {
                    send(reply, what, requestId, ok, message, null);
                }
            };
            switch (what) {
                case MSG_STATUS:
                    engine.status(new Engine.StatusCallback() {
                        @Override
                        public void status(List<String> lines) {
                            send(reply, what, requestId, true, null, lines);
                        }
                    });
                    break;
                case MSG_INSTALL_FILE:
                    engine.installFile(data.getString(KEY_PATH), data.getBoolean(KEY_ALLOW_ALL_TRAFFIC), cb);
                    break;
                case MSG_ENABLE:
                    engine.enable(id, data.getBoolean(KEY_ALLOW_ALL_TRAFFIC), cb);
                    break;
                case MSG_DISABLE:
                    engine.disable(id, cascade, cb);
                    break;
                case MSG_UNINSTALL:
                    engine.uninstall(id, cascade, cb);
                    break;
                case MSG_SUBSCRIBE_LOG:
                    if (reply != null && !logSubscribers.contains(reply)) {
                        logSubscribers.add(reply);
                    }
                    break;
                case MSG_UNSUBSCRIBE_LOG:
                    logSubscribers.remove(reply);
                    break;
                case MSG_SYSTEM_INFO:
                    engine.systemInfo(cb);
                    break;
                case MSG_LIST_TWEAKS:
                    engine.listTweaks(cb);
                    break;
                case MSG_INSPECT_FILE:
                    engine.inspectFile(data.getString(KEY_PATH), cb);
                    break;
                case MSG_GET_SETTINGS:
                    engine.getSettings(id, cb);
                    break;
                case MSG_SET_SETTINGS:
                    try {
                        engine.setSettings(id, ModelJson.readStringMap(data.getString(KEY_JSON)), cb);
                    } catch (IOException | RuntimeException e) {
                        cb.done(false, "bad settings payload: " + e.getMessage());
                    }
                    break;
                case MSG_LOG_HISTORY:
                    engine.logHistory(id, data.getInt(KEY_MAX, 0), cb);
                    break;
                case MSG_CLEANUP_SYSTEM:
                    engine.cleanupSystem(cb);
                    break;
                case MSG_REGENERATE_CA:
                    engine.regenerateCa(cb);
                    break;
                case MSG_EXPORT_CA:
                    engine.exportCaCertificate(cb);
                    break;
                case MSG_REPAIR:
                    engine.repair(cb);
                    break;
                case MSG_GET_PREFS:
                    engine.getPrefs(cb);
                    break;
                case MSG_SET_DEVELOPER_MODE:
                    engine.setDeveloperMode(data.getBoolean(KEY_ENABLED, false), cb);
                    break;
                case MSG_SET_HIDE_NOTIFICATION:
                    engine.setHideNotification(data.getBoolean(KEY_ENABLED, false), cb);
                    break;
                case MSG_SET_PREFER_VPN:
                    engine.setPreferVpn(data.getBoolean(KEY_ENABLED, false), cb);
                    break;
                case MSG_REQUEST_ROOT:
                    engine.requestRoot(cb);
                    break;
                case MSG_SET_FEATURE:
                    engine.setFeatureEnabled(id, data.getString(KEY_FEATURE), data.getBoolean(KEY_ENABLED), cb);
                    break;
                case MSG_CLEAR_CACHE:
                    engine.clearCache(id, cb);
                    break;
                case MSG_ADD_TRUSTED_KEY:
                    engine.addTrustedKey(data.getString(KEY_KEY_FILE), data.getString(KEY_LABEL), cb);
                    break;
                case MSG_REMOVE_TRUSTED_KEY:
                    engine.removeTrustedKey(data.getString(KEY_KEY_ID), cb);
                    break;
                case MSG_LIST_REPOS:
                    engine.listRepos(cb);
                    break;
                case MSG_ADD_REPO:
                    engine.addRepo(data.getString(KEY_URL), data.getString(KEY_LABEL), cb);
                    break;
                case MSG_REMOVE_REPO:
                    engine.removeRepo(data.getString(KEY_URL), cb);
                    break;
                case MSG_REFRESH_REPOS:
                    engine.refreshRepos(cb);
                    break;
                case MSG_BROWSE:
                    engine.browse(data.getString(KEY_QUERY), cb);
                    break;
                case MSG_PLAN_INSTALL:
                    engine.planInstall(id, cb);
                    break;
                case MSG_INSTALL_FROM_REPO:
                    engine.installFromRepo(id, data.getBoolean(KEY_ALLOW_ALL_TRAFFIC), cb);
                    break;
                case MSG_CHECK_UPDATES:
                    engine.checkUpdates(cb);
                    break;
                case MSG_UPDATE:
                    engine.update(id, data.getBoolean(KEY_ALLOW_ALL_TRAFFIC), cb);
                    break;
                case MSG_UPDATE_ALL:
                    engine.updateAll(data.getBoolean(KEY_ALLOW_ALL_TRAFFIC), cb);
                    break;
                default:
                    cb.done(false, "unknown request " + what);
            }
        }
    }

    private static void send(Messenger to, int what, int requestId, boolean ok, String message, List<String> lines) {
        if (to == null) {
            return;
        }
        Message m = Message.obtain(null, what, requestId, ok ? 1 : 0);
        Bundle b = new Bundle();
        if (message != null) {
            b.putString(KEY_MESSAGE, message);
        }
        if (lines != null) {
            b.putStringArrayList(KEY_LINES, new ArrayList<String>(lines));
        }
        m.setData(b);
        try {
            to.send(m);
        } catch (RemoteException ignored) {
            // client went away
        }
    }
}
