package net.ple.webview;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.ple.gecko.Wire;

/** Takes the messages of the apps' WebViews. Everything but reading them happens on the main thread, in their order. */
public final class EngineService extends Service {
    static final String TAG = "PLe-webview";
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** One process of an app. */
    static final class App {
        String name;
        int pid;
        int uid;
        Context context;
        IBinder back;
        final Map<Integer, Page> pages = new HashMap<>();

        /** Whether the app itself has this permission. */
        boolean may(String permission) {
            return context.checkPermission(permission, pid, uid) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
    }

    private final Map<String, App> apps = new HashMap<>();
    /** What came before the engine was ready. */
    private List<Runnable> waiting = new ArrayList<>();
    private Gecko gecko;

    @Override
    public void onCreate() {
        super.onCreate();
        users++;
        gecko = Gecko.get(this, () -> {
            List<Runnable> first = waiting;
            waiting = null;
            for (Runnable r : first) {
                r.run();
            }
        });
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new Wire() {
            @Override
            protected Bundle handle(String op, Bundle b, IBinder back) throws Exception {
                int uid = getCallingUid();
                int pid = b.getInt("pid"); // Android gives none for messages without an answer.
                String key = uid + ":" + pid; // The first part is certain, so no app gets at another.
                String name = nameOf(EngineService.this, uid);
                if (name == null) {
                    return null;
                }
                b.setClassLoader(EngineService.class.getClassLoader());
                if ("ime".equals(op) || "surfaceGone".equals(op)) {
                    return answerOf(op, b, key);
                }
                MAIN.post(() -> inOrder(() -> take(op, b, key, pid, uid, name, back)));
                return null;
            }
        };
    }

    /** Packages that share a user id also share their data, so one name stands for all of them. */
    static String nameOf(Context context, int uid) {
        String[] names = context.getPackageManager().getPackagesForUid(uid);
        if (names == null || names.length == 0) {
            return null;
        }
        java.util.Arrays.sort(names);
        return names[0];
    }

    /** For messages with an answer. */
    private Bundle answerOf(String op, Bundle b, String key) throws InterruptedException {
        Bundle[] answer = {null};
        CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                if (waiting == null) {
                    answer[0] = answer(op, b, key);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, op + " failed", e);
            } finally {
                done.countDown();
            }
        });
        done.await(3, TimeUnit.SECONDS); // Rather no answer than an app that hangs.
        return answer[0];
    }

    private void inOrder(Runnable r) {
        if (waiting != null) {
            waiting.add(r);
        } else {
            r.run();
        }
    }

    private Bundle answer(String op, Bundle b, String key) {
        App app = apps.get(key);
        Page page = app == null ? null : app.pages.get(b.getInt("v"));
        if (page == null) {
            return null;
        }
        if ("surfaceGone".equals(op)) {
            page.surfaceGone(b.getInt("seq"));
            return null;
        }
        return page.input.handle(b);
    }

    private void take(String op, Bundle b, String key, int pid, int uid, String name, IBinder back) {
        try {
            int v = b.getInt("v");
            App app = apps.get(key);
            if ("open".equals(op)) {
                if (app == null) {
                    app = new App();
                    app.name = name;
                    app.pid = pid;
                    app.uid = uid;
                    app.context = this;
                    app.back = back;
                    apps.put(key, app);
                    back.linkToDeath(() -> MAIN.post(() -> gone(key)), 0);
                }
                app.pages.put(v, new Page(this, gecko, app, v));
                return;
            }
            Page page = app == null ? null : app.pages.get(v);
            if (page == null) {
                return;
            }
            if ("closeView".equals(op)) {
                app.pages.remove(v);
                page.close();
            } else {
                page.take(op, b);
            }
        } catch (android.os.RemoteException | RuntimeException e) {
            Log.w(TAG, op + " failed", e);
        }
    }

    private void gone(String key) {
        App app = apps.remove(key);
        if (app != null) {
            for (Page page : app.pages.values()) {
                page.close();
            }
            gecko.cookies.left(app.name);
        }
    }

    /** For all instances: Android makes a new one of this service whenever an app comes after a pause. */
    private static int users;

    private static final Runnable END = () -> {
        if (users == 0) {
            Gecko.get().cookies.save();
            Process.killProcess(Process.myPid());
        }
    };

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND) {
            END.run();
        }
    }

    @Override
    public void onDestroy() {
        gecko.cookies.save();
        users--;
        // The next app then finds the engine running. Android ends it sooner when it needs the memory.
        MAIN.removeCallbacks(END);
        MAIN.postDelayed(END, 10 * 60000);
        super.onDestroy();
    }
}
