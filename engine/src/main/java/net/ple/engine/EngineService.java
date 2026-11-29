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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.ple.engine.log.EngineLogImpl;

/**
 * Foreground service hosting the {@link Engine} in process {@code :engine} (prompt §3). IPC with the manager UI via
 * {@link Messenger}: every request carries {@code replyTo}; the answer has the same {@code what}, {@code arg1}=1 for
 * success and a {@link Bundle} with {@code message} (or {@code lines} for STATUS).
 */
public final class EngineService extends Service {

    public static final int MSG_STATUS = 1;
    public static final int MSG_INSTALL_FILE = 2;
    public static final int MSG_ENABLE = 3;
    public static final int MSG_DISABLE = 4;
    public static final int MSG_UNINSTALL = 5;
    /** Subscribe {@code replyTo} to live log entries ({@link #MSG_LOG_ENTRY}). */
    public static final int MSG_SUBSCRIBE_LOG = 6;
    public static final int MSG_UNSUBSCRIBE_LOG = 7;
    public static final int MSG_LOG_ENTRY = 100;

    public static final String KEY_ID = "id";
    public static final String KEY_PATH = "path";
    public static final String KEY_MESSAGE = "message";
    public static final String KEY_LINES = "lines";

    private final List<Messenger> logSubscribers = new CopyOnWriteArrayList<Messenger>();
    private Messenger messenger;
    private Engine engine;
    private final EngineLogImpl.Listener forwarder = new EngineLogImpl.Listener() {
        @Override
        public void onEntry(EngineLogImpl.Entry entry) {
            for (Messenger m : logSubscribers) {
                Message msg = Message.obtain(null, MSG_LOG_ENTRY);
                Bundle b = new Bundle();
                b.putString(KEY_MESSAGE, entry.toString());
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
        startForeground(Notifications.ONGOING_ID,
                Notifications.build(this, "P:Le", "Engine running", true));
        engine.restore(new Engine.Callback() {
            @Override
            public void done(boolean ok, String message) {
                // Logged by the engine; nothing else to do.
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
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
            Bundle data = msg.getData();
            String id = data != null ? data.getString(KEY_ID) : null;
            Engine.Callback cb = new Engine.Callback() {
                @Override
                public void done(boolean ok, String message) {
                    send(reply, what, ok, message, null);
                }
            };
            switch (what) {
                case MSG_STATUS:
                    engine.status(new Engine.StatusCallback() {
                        @Override
                        public void status(List<String> lines) {
                            send(reply, what, true, null, lines);
                        }
                    });
                    break;
                case MSG_INSTALL_FILE:
                    engine.installFile(data != null ? data.getString(KEY_PATH) : null, cb);
                    break;
                case MSG_ENABLE:
                    engine.enable(id, cb);
                    break;
                case MSG_DISABLE:
                    engine.disable(id, cb);
                    break;
                case MSG_UNINSTALL:
                    engine.uninstall(id, cb);
                    break;
                case MSG_SUBSCRIBE_LOG:
                    if (reply != null) {
                        logSubscribers.add(reply);
                    }
                    break;
                case MSG_UNSUBSCRIBE_LOG:
                    logSubscribers.remove(reply);
                    break;
                default:
                    super.handleMessage(msg);
            }
        }
    }

    private static void send(Messenger to, int what, boolean ok, String message, List<String> lines) {
        if (to == null) {
            return;
        }
        Message m = Message.obtain(null, what, ok ? 1 : 0, 0);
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
