package net.ple.gecko;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebView;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/**
 * The phone's maker of WebViews ({@code WebViewFactoryProvider}). In each app it decides once whether the app gets
 * Gecko or the WebView the phone came with.
 */
public final class Factory {
    static final String TAG = "PLe-webview";
    static final String ENGINE = "net.ple.webview";
    /** Written by the tweak: "all" or "listed", then one package per line. */
    private static final String CONFIG = "/system/etc/ple-webview.conf";
    /** Programs that use parts of the old WebView that Gecko cannot stand in for, or draw the phone's own screens. */
    private static final String[] NEVER = {ENGINE, "android", "com.android.browser", "com.sec.android.app.sbrowser",
        "com.android.systemui", "com.android.phone", "com.android.chrome",
        // Signing in to the phone's Google account must not depend on this.
        "com.google.android.gms", "com.google.android.gsf", "com.google.android.gsf.login"};

    private static Field instance;
    private static Object original;
    private static Boolean gecko;

    private Factory() {
    }

    /** In the zygote: takes the place of the factory that WebView keeps in a static field. */
    public static void install() throws Exception {
        Class<?> c = Class.forName("android.webkit.WebViewFactory");
        instance = c.getDeclaredField("sProviderInstance");
        instance.setAccessible(true);
        instance.set(null, ByName.as("android.webkit.WebViewFactoryProvider", new Factory()));
        Log.i(TAG, "installed");
    }

    /** The factory of the phone: made by the phone's own code, with our entry out of the way. */
    private static synchronized Object original() {
        if (original == null) {
            try {
                Object ours = instance.get(null);
                instance.set(null, null);
                try {
                    Method m = Class.forName("android.webkit.WebViewFactory").getDeclaredMethod("getProvider");
                    m.setAccessible(true);
                    original = m.invoke(null);
                } finally {
                    // An app that keeps the phone's WebView talks to that one directly from here on.
                    if (original == null || Boolean.TRUE.equals(gecko)) {
                        instance.set(null, ours);
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException("no WebView", e);
            }
        }
        return original;
    }

    private static Object ask(String name, Class<?>[] types, Object... args) {
        try {
            return Class.forName("android.webkit.WebViewFactoryProvider").getMethod(name, types).invoke(original(), args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException ? new ByName.AppException((RuntimeException) e.getCause())
                    : new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static synchronized boolean gecko() {
        if (gecko == null) {
            Context app = application();
            if (app == null) {
                return false; // Too early to know; asked again next time.
            }
            gecko = wanted(app);
            Log.i(TAG, app.getPackageName() + (gecko ? " uses Gecko" : " keeps the phone's WebView"));
        }
        return gecko;
    }

    private static boolean wanted(Context app) {
        int uid = Process.myUid() % 100000;
        String name = app.getPackageName();
        if (uid < Process.FIRST_APPLICATION_UID || java.util.Arrays.asList(NEVER).contains(name)) {
            return false;
        }
        boolean all = true;
        Set<String> listed = new HashSet<String>();
        try {
            BufferedReader r = new BufferedReader(new FileReader(CONFIG));
            try {
                all = !"listed".equals(r.readLine());
                for (String line; (line = r.readLine()) != null;) {
                    listed.add(line.trim());
                }
            } finally {
                r.close();
            }
        } catch (IOException e) {
            return false; // The tweak is off.
        }
        if (all == listed.contains(name)) {
            return false; // "all" but excepted, or "listed" and not in the list.
        }
        try {
            ApplicationInfo engine = app.getPackageManager().getApplicationInfo(ENGINE, 0);
            return engine.enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static Context application() {
        try {
            return (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- WebViewFactoryProvider ------------------------------------------------------------------------------

    public Object createWebView(WebView view, Object access) throws Exception {
        if (!gecko()) {
            return ask("createWebView", new Class<?>[] {WebView.class, Class.forName("android.webkit.WebView$PrivateAccess")},
                    view, access);
        }
        return ByName.as("android.webkit.WebViewProvider", new GeckoProvider(view, access));
    }

    public Object getStatics() throws Exception {
        return gecko() ? ByName.as("android.webkit.WebViewFactoryProvider$Statics", new Statics())
                : ask("getStatics", new Class<?>[0]);
    }

    public Object getCookieManager() {
        return gecko() ? Holder.COOKIES : ask("getCookieManager", new Class<?>[0]);
    }

    public Object getGeolocationPermissions() {
        return ask("getGeolocationPermissions", new Class<?>[0]);
    }

    public Object getWebIconDatabase() {
        return ask("getWebIconDatabase", new Class<?>[0]);
    }

    public Object getWebStorage() {
        return ask("getWebStorage", new Class<?>[0]);
    }

    public Object getWebViewDatabase(Context context) {
        return ask("getWebViewDatabase", new Class<?>[] {Context.class}, context);
    }

    private static final class Holder {
        static final CookieManager COOKIES = new Cookies();
    }

    /** {@code WebViewFactoryProvider.Statics}. */
    public static final class Statics {
        public String findAddress(String text) {
            return null;
        }

        public String getDefaultUserAgent(Context context) {
            return Settings.defaultUserAgent();
        }
    }
}
