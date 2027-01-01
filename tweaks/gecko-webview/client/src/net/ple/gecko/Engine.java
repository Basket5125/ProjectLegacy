package net.ple.gecko;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The app's connection to the engine app, shared by all its WebViews. Used on the main thread except {@link #call}. */
final class Engine extends Wire implements ServiceConnection {
    private static final Engine ONE = new Engine();
    final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Integer, GeckoProvider> views = new HashMap<Integer, GeckoProvider>();
    private final List<Object[]> waiting = new ArrayList<Object[]>();
    private volatile IBinder remote;
    private boolean bound;
    private int lastId;
    private int crashes;
    private long lastCrash;

    static Engine get() {
        return ONE;
    }

    synchronized int add(GeckoProvider view) {
        views.put(++lastId, view);
        return lastId;
    }

    synchronized void remove(int id) {
        views.remove(id);
    }

    /** 0 when it is not one of ours. */
    synchronized int idOf(android.webkit.WebView w) {
        for (Map.Entry<Integer, GeckoProvider> e : views.entrySet()) {
            if (e.getValue().view() == w) {
                return e.getKey();
            }
        }
        return 0;
    }

    private synchronized GeckoProvider view(int id) {
        return views.get(id);
    }

    boolean connected() {
        return remote != null;
    }

    private void bind() {
        if (bound) {
            return;
        }
        Intent i = new Intent();
        i.setClassName(Factory.ENGINE, Factory.ENGINE + ".EngineService");
        bound = Factory.application().bindService(i, this, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
        if (!bound) {
            Log.w(Factory.TAG, "the engine app does not start");
        }
    }

    /** Sends without waiting; kept until the engine is there. */
    void post(String op, Bundle b) {
        IBinder to;
        synchronized (this) {
            to = remote;
            if (to == null) {
                waiting.add(new Object[] {op, b});
            }
        }
        if (to == null) {
            bind();
            return;
        }
        send(to, op, b);
    }

    private void send(IBinder to, String op, Bundle b) {
        b.putInt("pid", android.os.Process.myPid());
        try {
            Wire.post(to, op, b, "open".equals(op) ? this : null);
        } catch (RemoteException e) {
            Log.w(Factory.TAG, op + " not sent: " + e);
        }
    }

    /** Asks and waits; null when the engine is not there. */
    Bundle call(String op, Bundle b) {
        IBinder to = remote;
        if (to == null) {
            return null;
        }
        b.putInt("pid", android.os.Process.myPid());
        try {
            return Wire.call(to, op, b);
        } catch (RemoteException e) {
            return null;
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        List<Object[]> first;
        synchronized (this) {
            first = new ArrayList<Object[]>(waiting);
            waiting.clear();
            for (Object[] m : first) {
                send(service, (String) m[0], (Bundle) m[1]);
            }
            remote = service;
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        List<GeckoProvider> all;
        synchronized (this) {
            remote = null;
            waiting.clear();
            all = new ArrayList<GeckoProvider>(views.values());
        }
        Log.w(Factory.TAG, "the engine stopped");
        // Android would start it again by itself, but only after a while that grows each time.
        Factory.application().unbindService(this);
        bound = false;
        final long now = android.os.SystemClock.elapsedRealtime();
        crashes = now - lastCrash < 60000 ? crashes + 1 : 1;
        lastCrash = now;
        if (crashes <= 3) { // So that one bad page does not loop for ever.
            for (GeckoProvider v : all) {
                v.reopen();
            }
        }
    }

    @Override
    protected Bundle handle(final String op, final Bundle b, IBinder binder) throws Exception {
        final GeckoProvider view = view(b.getInt("v"));
        if (view == null) {
            return null;
        }
        if ("java".equals(op)) {
            return view.callJava(b); // Like the JavaBridge thread of the phone's WebView: not the main thread.
        }
        if ("file".equals(op)) {
            return view.openFile(b.getString("path"));
        }
        if ("intercept".equals(op)) {
            return view.intercept(b.getString("url")); // Apps expect this, too, on another thread than the main one.
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!view.destroyed()) {
                        view.event(op, b);
                    }
                } catch (ByName.AppException e) {
                    throw (RuntimeException) e.getCause();
                }
            }
        });
        return null;
    }
}
