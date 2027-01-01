package net.ple.webview;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.WebExtension;

/**
 * What {@code CookieManager} shows an app. Gecko keeps the real cookies, one jar per app, but cannot be asked for them.
 * So this is a copy from the traffic (see background.js), kept on disk. Cookies set by the app travel the other way.
 */
final class Cookies implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private static final class Cookie {
        String name;
        String value;
        String host;
        boolean exact; // Only this host, not those below it.
        String path = "/";
        boolean secure;
        long expires; // 0: until the app says that the session is over.

        boolean fits(String toHost, String toPath, boolean https) {
            return (toHost.equals(host) || !exact && toHost.endsWith("." + host)) && toPath.startsWith(path)
                    && (!secure || https) && !old();
        }

        boolean old() {
            return expires != 0 && expires < System.currentTimeMillis();
        }
    }

    private final File directory;
    private GeckoRuntime runtime;
    private final Map<String, List<Cookie>> jars = new HashMap<>();
    /** Set by an app and not yet given to the bridge. */
    private final Map<String, JSONArray> fresh = new HashMap<>();
    private final java.util.Set<String> changed = new java.util.HashSet<>();
    private final Runnable save = this::save;
    private final java.util.Set<String> toClear = new java.util.HashSet<>();
    private WebExtension.Port port;

    private static Cookies one;

    /** Also there before the engine runs: apps often ask for a cookie before they show a page. */
    static synchronized Cookies get(Context context) {
        if (one == null) {
            one = new Cookies(context.getApplicationContext());
        }
        return one;
    }

    private Cookies(Context context) {
        directory = new File(context.getFilesDir(), "cookies");
        directory.mkdirs();
    }

    synchronized void runtime(GeckoRuntime r) {
        runtime = r;
        for (String app : toClear) {
            r.getStorageController().clearDataForSessionContext(app);
        }
        toClear.clear();
    }

    // ---- the apps ----------------------------------------------------------------------------------------------

    synchronized Bundle ask(String app, Bundle b) {
        Bundle r = new Bundle();
        String what = b.getString("what");
        if ("get".equals(what)) {
            r.putString("value", get(app, b.getString("url")));
        } else if ("has".equals(what)) {
            r.putBoolean("has", !jar(app).isEmpty());
        } else if ("set".equals(what)) {
            setByApp(app, b.getString("url"), b.getString("value"));
        } else if ("removeAll".equals(what)) {
            jar(app).clear();
            fresh.remove(app);
            withNext.remove(app);
            EngineService.MAIN.post(() -> clear(app));
            send(app, "clear", null, null);
            changed(app);
        } else if ("removeSession".equals(what)) {
            for (Cookie c : new ArrayList<>(jar(app))) {
                if (c.expires == 0) {
                    setByApp(app, (c.secure ? "https://" : "http://") + c.host + "/", c.name + "=; path=" + c.path
                            + (c.exact ? "" : "; domain=" + c.host) + "; max-age=0");
                }
            }
        }
        return r;
    }

    private synchronized void clear(String app) {
        if (runtime == null) {
            toClear.add(app);
        } else {
            runtime.getStorageController().clearDataForSessionContext(app);
        }
    }

    private void setByApp(String app, String url, String value) {
        if (url == null || value == null) {
            return;
        }
        if (!url.contains("://")) { // Apps also pass only a domain.
            url = "http://" + (url.startsWith(".") ? url.substring(1) : url);
        }
        put(app, url, value);
        if (port != null) {
            send(app, "set", url, value);
        } else {
            try {
                JSONArray list = fresh.get(app);
                if (list == null) {
                    fresh.put(app, list = new JSONArray());
                }
                list.put(new JSONObject().put("url", url).put("value", value));
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "cookie", e);
            }
        }
        recent(app, url, value);
    }

    /** The last ones also travel with the next page that the app opens: that way they cannot come too late. */
    private final Map<String, JSONArray> withNext = new HashMap<>();

    private void recent(String app, String url, String value) {
        try {
            JSONArray list = withNext.get(app);
            if (list == null) {
                withNext.put(app, list = new JSONArray());
            }
            list.put(new JSONObject().put("url", url).put("value", value));
        } catch (JSONException e) {
            Log.w(EngineService.TAG, "cookie", e);
        }
    }

    /** The value of the header X-Ple-View. */
    synchronized String mark(String app, JSONObject view) {
        JSONArray list = withNext.remove(app);
        try {
            return Uri.encode(new JSONObject().put("app", app)
                    .put("cookies", list == null ? new JSONArray() : list).put("view", view).toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void send(String app, String op, String url, String value) {
        WebExtension.Port to = port;
        if (to != null) {
            try {
                JSONObject m = new JSONObject().put("op", op).put("app", app).put("url", url).put("value", value);
                EngineService.MAIN.post(() -> to.postMessage(m));
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "cookie", e);
            }
        }
    }

    private String get(String app, String url) {
        if (url == null) {
            return null;
        }
        Uri u = Uri.parse(url.contains("://") ? url : "http://" + url);
        if (u.getHost() == null) {
            return null;
        }
        String host = u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getPath() == null || u.getPath().isEmpty() ? "/" : u.getPath();
        StringBuilder s = new StringBuilder();
        for (Cookie c : jar(app)) {
            if (c.fits(host, path, "https".equals(u.getScheme()))) {
                s.append(s.length() == 0 ? "" : "; ").append(c.name).append('=').append(c.value);
            }
        }
        return s.length() == 0 ? null : s.toString();
    }

    // ---- the jar -----------------------------------------------------------------------------------------------

    private void put(String app, String url, String text) {
        Uri u = Uri.parse(url);
        if (u.getHost() == null) {
            return;
        }
        Cookie c = new Cookie();
        c.host = u.getHost().toLowerCase(Locale.ROOT);
        c.exact = true;
        String[] parts = text.split(";");
        int is = parts[0].indexOf('=');
        c.name = is < 0 ? "" : parts[0].substring(0, is).trim();
        c.value = parts[0].substring(is + 1).trim();
        boolean age = false;
        for (int i = 1; i < parts.length; i++) {
            String[] p = parts[i].trim().split("=", 2);
            String key = p[0].trim().toLowerCase(Locale.ROOT);
            String value = p.length < 2 ? "" : p[1].trim();
            if (key.equals("domain") && !value.isEmpty()) {
                String domain = (value.startsWith(".") ? value.substring(1) : value).toLowerCase(Locale.ROOT);
                if (!c.host.equals(domain) && !c.host.endsWith("." + domain)) {
                    return;
                }
                c.host = domain;
                c.exact = false;
            } else if (key.equals("path") && value.startsWith("/")) {
                c.path = value;
            } else if (key.equals("secure")) {
                c.secure = true;
            } else if (key.equals("max-age")) {
                try {
                    age = true;
                    c.expires = Math.max(1, System.currentTimeMillis() + 1000 * Long.parseLong(value));
                } catch (NumberFormatException e) {
                    Log.d(EngineService.TAG, "max-age not read");
                }
            } else if (key.equals("expires") && !age) {
                c.expires = date(value);
            }
        }
        put(app, c);
    }

    @SuppressWarnings("deprecation")
    private static long date(String text) {
        try {
            return Math.max(1, Date.parse(text.replace('-', ' ')));
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    private void put(String app, Cookie c) {
        List<Cookie> jar = jar(app);
        for (Iterator<Cookie> i = jar.iterator(); i.hasNext();) {
            Cookie o = i.next();
            if (o.name.equals(c.name) && o.host.equals(c.host) && o.path.equals(c.path)) {
                i.remove();
            }
        }
        if (!c.old()) {
            jar.add(c);
        }
        changed(app);
    }

    private void changed(String app) {
        changed.add(app);
        EngineService.MAIN.removeCallbacks(save);
        EngineService.MAIN.postDelayed(save, 2000);
    }

    private List<Cookie> jar(String app) {
        List<Cookie> jar = jars.get(app);
        if (jar == null) {
            jars.put(app, jar = new ArrayList<>());
            String text = read(new File(directory, app));
            try {
                JSONArray list = text.isEmpty() ? new JSONArray() : new JSONArray(text);
                for (int i = 0; i < list.length(); i++) {
                    JSONObject o = list.getJSONObject(i);
                    Cookie c = new Cookie();
                    c.name = o.getString("name");
                    c.value = o.getString("value");
                    c.host = o.getString("host");
                    c.exact = o.getBoolean("exact");
                    c.path = o.getString("path");
                    c.secure = o.getBoolean("secure");
                    c.expires = o.getLong("expires");
                    if (!c.old()) {
                        jar.add(c);
                    }
                }
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "cookies not read", e);
            }
        }
        return jar;
    }

    synchronized void save() {
        for (String app : changed) {
            JSONArray list = new JSONArray();
            try {
                for (Cookie c : jar(app)) {
                    if (c.expires != 0) { // Gecko forgets those of a session as well.
                        list.put(new JSONObject().put("name", c.name).put("value", c.value).put("host", c.host)
                                .put("exact", c.exact).put("path", c.path).put("secure", c.secure).put("expires", c.expires));
                    }
                }
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "cookies not saved", e);
            }
            write(new File(directory, app), list.toString());
        }
        changed.clear();
    }

    static String read(File f) {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0;) {
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    static void write(File f, String text) {
        File part = new File(f.getPath() + ".new");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(text.getBytes("UTF-8"));
        } catch (IOException e) {
            Log.w(EngineService.TAG, "not written: " + f.getName(), e);
            return;
        }
        part.renameTo(f);
    }

    // ---- the bridge --------------------------------------------------------------------------------------------

    @Override
    public synchronized void onConnect(WebExtension.Port p) {
        port = p;
        p.setDelegate(this);
        for (Map.Entry<String, JSONArray> e : fresh.entrySet()) {
            for (int i = 0; i < e.getValue().length(); i++) {
                JSONObject o = e.getValue().optJSONObject(i);
                send(e.getKey(), "set", o.optString("url"), o.optString("value"));
            }
        }
        fresh.clear();
    }

    @Override
    public synchronized void onPortMessage(Object message, WebExtension.Port p) {
        JSONObject m = (JSONObject) message;
        if ("ask".equals(m.optString("op"))) {
            Page page = Gecko.get().files.page(m.optString("view"));
            if (page == null) {
                answered(m.optInt("id"), null);
            } else {
                page.intercept(m.optString("url"), m.optBoolean("main"), url -> answered(m.optInt("id"), url));
            }
            return;
        }
        if ("certificate".equals(m.optString("op"))) {
            Page page = Gecko.get().files.page(m.optString("view"));
            if (page == null) {
                answered(m.optInt("id"), null);
            } else {
                page.askCertificate(m.optString("url"), m.optString("cert"), yes -> answered(m.optInt("id"), yes ? "yes" : null));
            }
            return;
        }
        if ("trusted".equals(m.optString("op"))) {
            Runnable next = trusting.remove(m.optString("app") + " " + m.optString("url"));
            if (next != null) {
                next.run();
            }
            return;
        }
        JSONArray values = m.optJSONArray("values");
        for (int i = 0; values != null && i < values.length(); i++) {
            put(m.optString("app"), m.optString("url"), values.optString(i));
        }
    }

    /** Waiting for the bridge to know about a certificate. */
    private final Map<String, Runnable> trusting = new HashMap<>();

    /** The app lets this certificate through. First the bridge has to know, so that it stays with this app. */
    synchronized void trust(String app, String url, String certificate, Runnable next) {
        trusting.put(app + " " + url, next);
        send(app, "trust", url, certificate);
    }

    /** The app has ended, and with it what it let through. */
    synchronized void left(String app) {
        send(app, "left", null, null);
    }

    /** Where a request goes instead; null: where it wanted to. */
    private synchronized void answered(int id, String url) {
        WebExtension.Port to = port;
        if (to != null) {
            try {
                JSONObject m = new JSONObject().put("op", "answer").put("id", id).put("url", url);
                EngineService.MAIN.post(() -> to.postMessage(m));
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "answer", e);
            }
        }
    }

    /** What a page's own scripts can see, among it what they have set. */
    synchronized void fromPage(String app, String url, String text) {
        Uri u = Uri.parse(url);
        if (u.getHost() == null) {
            return;
        }
        String known = "; " + get(app, url) + ";";
        for (String pair : text.split("; ")) {
            if (!known.contains("; " + pair + ";")) {
                put(app, url, pair);
            }
        }
    }

    @Override
    public synchronized void onDisconnect(WebExtension.Port p) {
        if (port == p) {
            port = null;
        }
    }
}
