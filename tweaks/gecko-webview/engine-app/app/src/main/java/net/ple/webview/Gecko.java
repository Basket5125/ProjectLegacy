package net.ple.webview;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.WebExtension;

/** The one engine for all apps, with the values that Gecko Browser found good for old phones. */
final class Gecko {
    private static Gecko one;

    final GeckoRuntime runtime;
    final Cookies cookies;
    final Files files;
    WebExtension bridge;

    private Gecko(Context context) {
        writePrefs(context);
        EngineCompat.codecs(context);
        runtime = GeckoRuntime.create(context, new GeckoRuntimeSettings.Builder()
                .consoleOutput(new File(context.getFilesDir(), "extra-prefs.js").exists())
                .extensionsProcessEnabled(false)
                .aboutConfigEnabled(false)
                .build());
        cookies = Cookies.get(context);
        cookies.runtime(runtime);
        files = new Files();
        Uploads.clear(context);
    }

    static Gecko get(Context context, Runnable ready) {
        if (one != null) {
            EngineService.MAIN.post(ready);
            return one;
        }
        Gecko g = new Gecko(context.getApplicationContext());
        one = g;
        g.runtime.getWebExtensionController()
                .ensureBuiltIn("resource://android/assets/bridge/", "bridge@webview.ple.net")
                .accept(extension -> {
                    g.bridge = extension;
                    extension.setMessageDelegate(g.cookies, "ple.back");
                    ready.run();
                }, e -> Log.e(EngineService.TAG, "the bridge is not installed", e));
        return one;
    }

    static Gecko get() {
        return one;
    }

    private static long memory(Context context) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(info);
        return info.totalMem;
    }

    /** The user's choice. Without it the CPU draws: old drivers, such as that of the Galaxy S4, get small icons wrong. */
    private static boolean gpu() {
        return Build.VERSION.SDK_INT >= 21 || new File("/system/etc/ple-webview.gpu").exists();
    }

    /** GeckoView reads no settings file below Android 5, so they go into the profile. */
    private static void writePrefs(Context context) {
        Map<String, String> p = new LinkedHashMap<>();
        boolean gpu = gpu();
        p.put("gfx.webrender.software", String.valueOf(!gpu));
        p.put("gfx.webrender.all", String.valueOf(gpu));
        p.put("gfx.webrender.dithering", "false");
        p.put("network.lna.skip-domains", "\"" + HostsRedirects.names() + "\"");
        // The bridge asks with prompt(): never offer to silence the page's dialogs because of that.
        p.put("dom.successive_dialog_time_limit", "0");
        p.put("security.fileuri.strict_origin_policy", "true");
        p.put("browser.translations.enable", "false");
        p.put("browser.ml.enable", "false");
        p.put("extensions.ml.enabled", "false");
        if (Build.VERSION.SDK_INT < 21) {
            p.put("layers.gpu-process.enabled", "false"); // Touch scrolling does not work with it on 4.4.
        }
        long memory = memory(context);
        if (Build.VERSION.SDK_INT < 21 || memory < 3000L << 20) {
            p.put("fission.autostart", "false");
            p.put("dom.ipc.processCount", "1");
            p.put("dom.ipc.processPrelaunch.enabled", "false");
            p.put("javascript.options.mem.nursery.max_kb", "4096");
            p.put("javascript.options.mem.gc_high_frequency_small_heap_growth", "150");
            p.put("javascript.options.mem.gc_low_frequency_heap_growth", "120");
            p.put("javascript.options.mem.gc_allocation_threshold_mb", "12");
            p.put("javascript.options.mem.gc_malloc_threshold_base_mb", "16");
            p.put("javascript.options.mem.gc_min_empty_chunk_count", "0");
            p.put("image.mem.surfacecache.max_size_kb", "65536");
            p.put("image.mem.surfacecache.min_expiration_ms", "15000");
            p.put("browser.cache.memory.capacity", "8192");
            p.put("browser.sessionhistory.max_total_viewers", "0");
            p.put("browser.sessionhistory.max_entries", "25");
            p.put("apz.y_stationary_size_multiplier", "\"2.0\"");
            p.put("apz.y_skate_size_multiplier", "\"2.5\"");
            p.put("network.http.http3.enable", "false");
        }
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, String> e : p.entrySet()) {
            s.append("user_pref(\"").append(e.getKey()).append("\", ").append(e.getValue()).append(");\n");
        }
        s.append(Cookies.read(new File(context.getFilesDir(), "extra-prefs.js"))); // For looking into problems.
        File mozilla = new File(context.getFilesDir(), "mozilla");
        File profile = new File(mozilla, "webview.default");
        profile.mkdirs();
        Cookies.write(new File(mozilla, "profiles.ini"), "[Profile0]\nName=default\nIsRelative=1\nPath=webview.default\n"
                + "Default=1\n\n[General]\nStartWithLastProfile=1\nVersion=2\n");
        Cookies.write(new File(profile, "user.js"), s.toString());
    }
}
