package net.ple.engine;

import android.content.Context;
import android.content.SharedPreferences;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Checks GitHub for a newer PLE release and shows a notification that opens the release APK. One anonymous GET to
 * the public GitHub API, through the engine's upstream stack; nothing about the device is sent. Each release is
 * announced once.
 */
final class AppUpdate {

    static final String REPO = "Basket5125/ProjectLegacy";
    static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String SRC = "app-update";
    private static final long MAX_BYTES = 256 * 1024;

    private AppUpdate() {
    }

    /** Never throws; failures are logged as warnings. */
    static void check(Context context, UpstreamStack upstream, EngineLogImpl log) {
        try {
            String installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            OkHttpClient client = upstream.client();
            Request req = new Request.Builder().url(LATEST)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "PLE")
                    .get().build();
            Response response = client.newCall(req).execute();
            String json;
            try {
                if (response.code() == 404) {
                    return; // no release published yet
                }
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null) {
                    throw new java.io.IOException("HTTP " + response.code());
                }
                if (body.contentLength() > MAX_BYTES) {
                    throw new java.io.IOException("response too large");
                }
                json = body.string();
            } finally {
                response.close();
            }
            JSONObject release = new JSONObject(json);
            String tag = release.optString("tag_name", "");
            if (tag.length() == 0 || compare(tag, installed) <= 0) {
                return;
            }
            SharedPreferences prefs = context.getSharedPreferences("ple-app-update", Context.MODE_PRIVATE);
            if (tag.equals(prefs.getString("notified", null))) {
                return;
            }
            String url = apkUrl(release.optJSONArray("assets"));
            if (url == null) {
                url = release.optString("html_url", "https://github.com/" + REPO + "/releases/latest");
            }
            Notifications.appUpdate(context, "PLE " + plain(tag) + " available",
                    "You have " + plain(installed) + ". Tap to download the APK.", url);
            prefs.edit().putString("notified", tag).commit();
            log.info(SRC, "PLE " + tag + " is available (installed " + installed + ")");
        } catch (Throwable e) {
            log.warn(SRC, "PLE update check failed: " + e, null);
        }
    }

    /** The download URL of the release's APK, preferring a non-debug build. */
    static String apkUrl(JSONArray assets) {
        if (assets == null) {
            return null;
        }
        String fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) {
                continue;
            }
            String name = a.optString("name", "").toLowerCase(java.util.Locale.US);
            String url = a.optString("browser_download_url", "");
            if (!name.endsWith(".apk") || !url.startsWith("https://")) {
                continue;
            }
            if (!name.contains("debug")) {
                return url;
            }
            if (fallback == null) {
                fallback = url;
            }
        }
        return fallback;
    }

    /** Compares dotted versions ("v0.2.0" vs "0.1.10"), ignoring a leading "v" and any "-suffix". */
    static int compare(String a, String b) {
        String[] x = plain(a).split("[.]");
        String[] y = plain(b).split("[.]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int c = number(i < x.length ? x[i] : "0") - number(i < y.length ? y[i] : "0");
            if (c != 0) {
                return c < 0 ? -1 : 1;
            }
        }
        return 0;
    }

    static String plain(String v) {
        String s = v == null ? "" : v.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int dash = s.indexOf('-');
        return dash >= 0 ? s.substring(0, dash) : s;
    }

    private static int number(String part) {
        int n = 0;
        for (int i = 0; i < part.length() && Character.isDigit(part.charAt(i)) && n < 100000; i++) {
            n = n * 10 + (part.charAt(i) - '0');
        }
        return n;
    }
}
