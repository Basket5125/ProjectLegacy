package net.ple.engine.client;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.EngineService;

/**
 * {@link EngineClient} over the {@link EngineService} Messenger (protocol: see {@link EngineService}). Starts and
 * binds the service, queues requests until the binding is up, matches replies by request id, delivers callbacks on
 * the main thread, and fails a request with "engine not responding" after 60 s. Create on the main thread.
 */
public final class MessengerEngineClient implements EngineClient {

    private static final long TIMEOUT_MS = 60000;

    /** Converts a successful reply payload into the callback value. */
    private interface Decoder<T> {
        T decode(String message) throws IOException;
    }

    private final class Pending {
        final int what;
        final Bundle data;
        final Result<Object> cb;
        final Decoder<?> decoder;
        final Runnable timeout;

        Pending(int what, Bundle data, Result<Object> cb, Decoder<?> decoder, final int id) {
            this.what = what;
            this.data = data;
            this.cb = cb;
            this.decoder = decoder;
            this.timeout = new Runnable() {
                @Override
                public void run() {
                    Pending p = pending.remove(id);
                    if (p != null) {
                        p.cb.error("engine not responding");
                    }
                }
            };
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Integer, Pending> pending = new HashMap<Integer, Pending>();
    private final List<Integer> queued = new ArrayList<Integer>();
    private final List<LogListener> logListeners = new CopyOnWriteArrayList<LogListener>();
    private final Messenger replies;
    private Messenger service;
    private boolean bound;
    private boolean closed;
    private int nextId = 1;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = new Messenger(binder);
            if (!logListeners.isEmpty()) {
                sendRaw(EngineService.MSG_SUBSCRIBE_LOG, 0, new Bundle());
            }
            for (Integer id : new ArrayList<Integer>(queued)) {
                dispatch(id);
            }
            queued.clear();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            // The engine process died; Android rebinds automatically. Requests in flight time out.
            service = null;
        }
    };

    public MessengerEngineClient(Context context) {
        this.context = context.getApplicationContext();
        this.replies = new Messenger(new Handler(Looper.getMainLooper()) {
            @Override
            public void handleMessage(Message msg) {
                onReply(msg);
            }
        });
        EngineService.start(this.context);
        bound = this.context.bindService(new Intent(this.context, EngineService.class), connection,
                Context.BIND_AUTO_CREATE);
    }

    // ---------------------------------------------------------------------------------------------------------
    // EngineClient

    @Override
    public void systemInfo(Result<Model.SystemInfo> cb) {
        request(EngineService.MSG_SYSTEM_INFO, new Bundle(), cb, object(Model.SystemInfo.class));
    }

    @Override
    public void listTweaks(Result<List<Model.TweakInfo>> cb) {
        request(EngineService.MSG_LIST_TWEAKS, new Bundle(), cb, list(Model.TweakInfo.class));
    }

    @Override
    public void inspectFile(String path, Result<Model.InstallPreview> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_PATH, path);
        request(EngineService.MSG_INSPECT_FILE, b, cb, object(Model.InstallPreview.class));
    }

    @Override
    public void installFile(String path, boolean allowAllTraffic, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_PATH, path);
        b.putBoolean(EngineService.KEY_ALLOW_ALL_TRAFFIC, allowAllTraffic);
        request(EngineService.MSG_INSTALL_FILE, b, cb, TEXT);
    }

    @Override
    public void enable(String id, boolean allowAllTraffic, Result<String> cb) {
        request(EngineService.MSG_ENABLE, consent(idBundle(id), allowAllTraffic), cb, TEXT);
    }

    @Override
    public void disable(String id, boolean cascade, Result<String> cb) {
        Bundle b = idBundle(id);
        b.putBoolean(EngineService.KEY_CASCADE, cascade);
        request(EngineService.MSG_DISABLE, b, cb, TEXT);
    }

    @Override
    public void uninstall(String id, boolean cascade, Result<String> cb) {
        Bundle b = idBundle(id);
        b.putBoolean(EngineService.KEY_CASCADE, cascade);
        request(EngineService.MSG_UNINSTALL, b, cb, TEXT);
    }

    @Override
    public void getSettings(String id, Result<List<Model.SettingValue>> cb) {
        request(EngineService.MSG_GET_SETTINGS, idBundle(id), cb, list(Model.SettingValue.class));
    }

    @Override
    public void setSettings(String id, Map<String, String> values, Result<String> cb) {
        Bundle b = idBundle(id);
        b.putString(EngineService.KEY_JSON, ModelJson.writeStringMap(values));
        request(EngineService.MSG_SET_SETTINGS, b, cb, TEXT);
    }

    @Override
    public void logHistory(String tweakId, int max, Result<List<Model.LogEntry>> cb) {
        Bundle b = idBundle(tweakId);
        b.putInt(EngineService.KEY_MAX, max);
        request(EngineService.MSG_LOG_HISTORY, b, cb, list(Model.LogEntry.class));
    }

    @Override
    public void subscribeLog(LogListener listener) {
        boolean first = logListeners.isEmpty();
        logListeners.add(listener);
        if (first && service != null) {
            sendRaw(EngineService.MSG_SUBSCRIBE_LOG, 0, new Bundle());
        }
    }

    @Override
    public void unsubscribeLog(LogListener listener) {
        logListeners.remove(listener);
        if (logListeners.isEmpty() && service != null) {
            sendRaw(EngineService.MSG_UNSUBSCRIBE_LOG, 0, new Bundle());
        }
    }

    @Override
    public void cleanupSystem(Result<String> cb) {
        request(EngineService.MSG_CLEANUP_SYSTEM, new Bundle(), cb, TEXT);
    }

    @Override
    public void regenerateCa(Result<String> cb) {
        request(EngineService.MSG_REGENERATE_CA, new Bundle(), cb, TEXT);
    }

    @Override
    public void exportCaCertificate(Result<String> cb) {
        request(EngineService.MSG_EXPORT_CA, new Bundle(), cb, TEXT);
    }

    @Override
    public void repair(Result<String> cb) {
        request(EngineService.MSG_REPAIR, new Bundle(), cb, TEXT);
    }

    @Override
    public void getPrefs(Result<Model.Prefs> cb) {
        request(EngineService.MSG_GET_PREFS, new Bundle(), cb, object(Model.Prefs.class));
    }

    @Override
    public void setDeveloperMode(boolean enabled, Result<String> cb) {
        Bundle b = new Bundle();
        b.putBoolean(EngineService.KEY_ENABLED, enabled);
        request(EngineService.MSG_SET_DEVELOPER_MODE, b, cb, TEXT);
    }

    @Override
    public void setHideNotification(boolean hidden, Result<String> cb) {
        Bundle b = new Bundle();
        b.putBoolean(EngineService.KEY_ENABLED, hidden);
        request(EngineService.MSG_SET_HIDE_NOTIFICATION, b, cb, TEXT);
    }

    @Override
    public void setPreferVpn(boolean enabled, Result<String> cb) {
        Bundle b = new Bundle();
        b.putBoolean(EngineService.KEY_ENABLED, enabled);
        request(EngineService.MSG_SET_PREFER_VPN, b, cb, TEXT);
    }

    @Override
    public void requestRoot(Result<String> cb) {
        request(EngineService.MSG_REQUEST_ROOT, new Bundle(), cb, TEXT);
    }

    @Override
    public void setFeatureEnabled(String tweakId, String featureId, boolean enabled, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_ID, tweakId);
        b.putString(EngineService.KEY_FEATURE, featureId);
        b.putBoolean(EngineService.KEY_ENABLED, enabled);
        request(EngineService.MSG_SET_FEATURE, b, cb, TEXT);
    }

    @Override
    public void clearCache(String tweakId, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_ID, tweakId);
        request(EngineService.MSG_CLEAR_CACHE, b, cb, TEXT);
    }

    @Override
    public void addTrustedKey(String publicKeyFile, String label, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_KEY_FILE, publicKeyFile);
        b.putString(EngineService.KEY_LABEL, label);
        request(EngineService.MSG_ADD_TRUSTED_KEY, b, cb, TEXT);
    }

    @Override
    public void removeTrustedKey(String keyId, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_KEY_ID, keyId);
        request(EngineService.MSG_REMOVE_TRUSTED_KEY, b, cb, TEXT);
    }

    @Override
    public void listRepos(Result<List<Model.RepoInfo>> cb) {
        request(EngineService.MSG_LIST_REPOS, new Bundle(), cb, list(Model.RepoInfo.class));
    }

    @Override
    public void addRepo(String url, String label, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_URL, url);
        b.putString(EngineService.KEY_LABEL, label);
        request(EngineService.MSG_ADD_REPO, b, cb, TEXT);
    }

    @Override
    public void removeRepo(String url, Result<String> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_URL, url);
        request(EngineService.MSG_REMOVE_REPO, b, cb, TEXT);
    }

    @Override
    public void refreshRepos(Result<String> cb) {
        request(EngineService.MSG_REFRESH_REPOS, new Bundle(), cb, TEXT);
    }

    @Override
    public void browse(String query, Result<List<Model.AvailableTweak>> cb) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_QUERY, query);
        request(EngineService.MSG_BROWSE, b, cb, list(Model.AvailableTweak.class));
    }

    @Override
    public void planInstall(String id, Result<List<String>> cb) {
        request(EngineService.MSG_PLAN_INSTALL, idBundle(id), cb, list(String.class));
    }

    @Override
    public void installFromRepo(String id, boolean allowAllTraffic, Result<String> cb) {
        request(EngineService.MSG_INSTALL_FROM_REPO, consent(idBundle(id), allowAllTraffic), cb, TEXT);
    }

    @Override
    public void checkUpdates(Result<List<Model.AvailableTweak>> cb) {
        request(EngineService.MSG_CHECK_UPDATES, new Bundle(), cb, list(Model.AvailableTweak.class));
    }

    @Override
    public void update(String id, boolean allowAllTraffic, Result<String> cb) {
        request(EngineService.MSG_UPDATE, consent(idBundle(id), allowAllTraffic), cb, TEXT);
    }

    @Override
    public void updateAll(boolean allowAllTraffic, Result<String> cb) {
        request(EngineService.MSG_UPDATE_ALL, consent(new Bundle(), allowAllTraffic), cb, TEXT);
    }

    private static Bundle consent(Bundle b, boolean allowAllTraffic) {
        b.putBoolean(EngineService.KEY_ALLOW_ALL_TRAFFIC, allowAllTraffic);
        return b;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (!logListeners.isEmpty() && service != null) {
            sendRaw(EngineService.MSG_UNSUBSCRIBE_LOG, 0, new Bundle());
        }
        logListeners.clear();
        for (Pending p : new ArrayList<Pending>(pending.values())) {
            main.removeCallbacks(p.timeout);
        }
        pending.clear();
        queued.clear();
        if (bound) {
            context.unbindService(connection);
            bound = false;
        }
        service = null;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Plumbing

    private static final Decoder<String> TEXT = new Decoder<String>() {
        @Override
        public String decode(String message) {
            return message;
        }
    };

    private static <T> Decoder<T> object(final Class<T> type) {
        return new Decoder<T>() {
            @Override
            public T decode(String message) throws IOException {
                return ModelJson.read(message, type);
            }
        };
    }

    private static <T> Decoder<List<T>> list(final Class<T> type) {
        return new Decoder<List<T>>() {
            @Override
            public List<T> decode(String message) throws IOException {
                return ModelJson.readList(message, type);
            }
        };
    }

    private static Bundle idBundle(String id) {
        Bundle b = new Bundle();
        b.putString(EngineService.KEY_ID, id);
        return b;
    }

    @SuppressWarnings("unchecked")
    private <T> void request(int what, Bundle data, Result<T> cb, Decoder<?> decoder) {
        if (closed) {
            cb.error("client closed");
            return;
        }
        int id = nextId++;
        Pending p = new Pending(what, data, (Result<Object>) (Result<?>) cb, decoder, id);
        pending.put(id, p);
        main.postDelayed(p.timeout, TIMEOUT_MS);
        if (service == null) {
            queued.add(id);
        } else {
            dispatch(id);
        }
    }

    private void dispatch(int id) {
        Pending p = pending.get(id);
        if (p != null && !sendRaw(p.what, id, p.data)) {
            pending.remove(id);
            main.removeCallbacks(p.timeout);
            p.cb.error("engine not reachable");
        }
    }

    private boolean sendRaw(int what, int requestId, Bundle data) {
        Messenger s = service;
        if (s == null) {
            return false;
        }
        Message m = Message.obtain(null, what, requestId, 0);
        m.replyTo = replies;
        m.setData(data);
        try {
            s.send(m);
            return true;
        } catch (RemoteException e) {
            return false;
        }
    }

    private void onReply(Message msg) {
        Bundle data = msg.getData();
        String message = data != null ? data.getString(EngineService.KEY_MESSAGE) : null;
        if (msg.what == EngineService.MSG_LOG_ENTRY) {
            if (message == null) {
                return;
            }
            try {
                Model.LogEntry e = ModelJson.read(message, Model.LogEntry.class);
                for (LogListener l : logListeners) {
                    l.onEntry(e);
                }
            } catch (IOException ignored) {
                // malformed entry from a different engine build; skip it
            }
            return;
        }
        Pending p = pending.remove(msg.arg1);
        if (p == null) {
            return; // timed out or closed
        }
        main.removeCallbacks(p.timeout);
        if (msg.arg2 != 1) {
            p.cb.error(message != null ? message : "failed");
            return;
        }
        try {
            p.cb.ok(p.decoder.decode(message));
        } catch (IOException | RuntimeException e) {
            p.cb.error("bad reply from engine: " + e.getMessage());
        }
    }
}
