package net.ple.webview;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.gecko.Wire;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoDisplay;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.PromptDelegate;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.ScreenLength;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

/** One WebView of an app: a session of the engine that draws into the app's surface. */
final class Page implements GeckoSession.NavigationDelegate, GeckoSession.ProgressDelegate, GeckoSession.ContentDelegate,
        GeckoSession.HistoryDelegate, GeckoSession.ScrollDelegate, PromptDelegate, WebExtension.MessageDelegate,
        WebExtension.PortDelegate {
    private static final boolean DEBUG = BuildConfig.DEBUG && Log.isLoggable(EngineService.TAG, Log.VERBOSE);
    private static final String ASK = "ple-webview:";
    private static final ExecutorService WORKERS = Executors.newCachedThreadPool();

    final EngineService.App app;
    final int id;
    /** As the app has set them, see Settings.write. */
    Bundle settings = new Bundle();
    GeckoSession session;
    Input input;
    private final Gecko gecko;
    private final Files.Site site;
    private GeckoDisplay display;
    private Bundle lastSurface;
    private final Map<String, List<String>> java = new HashMap<>();
    private final Map<Integer, GeckoResult<AllowOrDeny>> requests = new HashMap<>();
    private final Map<Integer, Answer> dialogs = new HashMap<>();
    private final Map<Integer, Reply> replies = new HashMap<>();
    private final List<JSONObject> scripts = new ArrayList<>();
    private int lastRequest;
    private WebExtension.Port port;
    private String shown = "about:blank"; // What the app takes the address of a page given as text for.
    /** The first page the app asked for, until it starts: every session begins with an empty one the app knows nothing of. */
    private String first;
    private boolean begun;
    private boolean loading;
    /**
     * Gecko says that a page starts before the app has allowed it, and that it stops when the app has not. Apps know
     * neither, so the start waits here for the app's answer.
     */
    private String held;
    private String direct;
    private boolean clearHistory;
    private int surfaceSeq;
    private Surface surface;
    private boolean closed;
    /** The address of the page that sends a form for postUrl. */
    private String form;

    /** The app's answer to something that it was asked. */
    interface Reply {
        void take(Bundle b);
    }

    interface Redirect {
        void to(String url);
    }

    private interface Answer {
        PromptResponse from(boolean ok, String value);
    }

    private static final class Dialog implements Answer {
        final GeckoResult<PromptResponse> result = new GeckoResult<>();
        final Answer make;

        Dialog(Answer make) {
            this.make = make;
        }

        @Override
        public PromptResponse from(boolean ok, String value) {
            PromptResponse r = make.from(ok, value);
            result.complete(r);
            return r;
        }
    }

    Page(Context context, Gecko gecko, EngineService.App app, int id) {
        this.app = app;
        this.id = id;
        this.gecko = gecko;
        site = gecko.files.add(this);
        create();
        session.open(gecko.runtime);
        display = session.acquireDisplay();
    }

    private void create() {
        session = new GeckoSession(new GeckoSessionSettings.Builder().contextId(app.name).suspendMediaWhenInactive(false).build());
        session.setNavigationDelegate(this);
        session.setProgressDelegate(this);
        session.setContentDelegate(this);
        session.setHistoryDelegate(this);
        session.setScrollDelegate(this);
        session.setPromptDelegate(this);
        session.getWebExtensionController().setMessageDelegate(gecko.bridge, this, "ple");
        session.setPermissionDelegate(new Permissions(this));
        input = new Input(this, new View(app.context));
    }

    /** For a window that a page opens: Gecko opens the session itself, and it must be new. */
    private GeckoSession fresh() {
        if (surface != null) {
            display.surfaceDestroyed();
        }
        session.releaseDisplay(display);
        session.close();
        port = null;
        first = "";
        begun = false;
        create();
        display = session.acquireDisplay();
        settings(settings);
        if (surface != null) {
            show();
        }
        return session;
    }

    void close() {
        closed = true;
        gecko.files.remove(site);
        surfaceGone(Integer.MAX_VALUE);
        session.releaseDisplay(display);
        session.close();
    }

    void send(String op, Bundle b) {
        b.putInt("v", id);
        if (DEBUG) {
            Log.d(EngineService.TAG, op + " " + b);
        }
        try {
            Wire.post(app.back, op, b, null);
        } catch (RemoteException e) {
            Log.d(EngineService.TAG, "the app is gone");
        }
    }

    private void send(String op) {
        send(op, new Bundle());
    }

    // ---- from the app ------------------------------------------------------------------------------------------

    void take(String op, Bundle b) {
        if (DEBUG) {
            b.size(); // Unpacks it, so that it can be read in the log.
            Log.d(EngineService.TAG, "< " + op + " " + b);
        }
        switch (op) {
            case "load": load(inside(b.getString("url")), b.getBundle("headers")); break;
            case "data": data(b); break;
            case "postUrl": postUrl(b); break;
            case "exitFull": session.exitFullScreen(); break;
            case "script": script(b); break;
            case "java": java(b); break;
            case "settings": settings(b); break;
            case "surface": surface(b); break;
            case "touch": session.getPanZoomController().onTouchEvent(b.<MotionEvent>getParcelable("event")); break;
            case "motion": session.getPanZoomController().onMotionEvent(b.<MotionEvent>getParcelable("event")); break;
            case "key": key(b.<KeyEvent>getParcelable("event")); break;
            case "focus": session.setFocused(b.getBoolean("on")); break;
            case "active": session.setActive(b.getBoolean("active")); break;
            case "scrollTo": session.getPanZoomController().scrollTo(pixels(b, "x"), pixels(b, "y"), 1); break;
            case "scrollBy": session.getPanZoomController().scrollBy(pixels(b, "x"), pixels(b, "y")); break;
            case "stopLoading": session.stop(); break;
            case "reload": session.reload(); break;
            case "back": session.goBack(false); break;
            case "forward": session.goForward(false); break;
            case "go": session.gotoHistoryIndex(b.getInt("index")); break;
            case "clearHistory": clearHistory = true; session.purgeHistory(); break;
            case "clearCache": gecko.runtime.getStorageController()
                    .clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES); break;
            case "find": find(b); break;
            case "answer": answer(b); break;
            default: break;
        }
    }

    private static ScreenLength pixels(Bundle b, String name) {
        return ScreenLength.fromPixels(b.getInt(name));
    }

    private void load(String url, Bundle headers) {
        Map<String, String> all = new HashMap<>();
        if (headers != null) {
            for (String k : headers.keySet()) {
                all.put(k, headers.getString(k));
            }
        }
        if (url.startsWith("http") && (!url.startsWith(site.root) || url.startsWith(site.root + "/i/"))) {
            all.put("X-Ple-View", gecko.cookies.mark(app.name, flags())); // For background.js, which takes it out.
        }
        if (!begun) {
            first = url;
        }
        session.load(new GeckoSession.Loader().uri(url).additionalHeaders(all)
                .flags(settings.getInt("cache") == 2 ? GeckoSession.LOAD_FLAGS_BYPASS_CACHE : GeckoSession.LOAD_FLAGS_NONE)
                .headerFilter(GeckoSession.HEADER_FILTER_UNRESTRICTED_UNSAFE));
    }

    /**
     * Gecko can only load with GET, so a page of ours sends the data as a form. Nobody hears of that page: see onPageStart.
     */
    private void postUrl(Bundle b) {
        byte[] data = b.getByteArray("data");
        StringBuilder s = new StringBuilder("<!DOCTYPE html><meta charset=utf-8><meta name=referrer content=no-referrer>"
                + "<form method=post action=\"" + escape(b.getString("url")) + "\">");
        try {
            for (String pair : new String(data == null ? new byte[0] : data, "UTF-8").split("&")) {
                int is = pair.indexOf('=');
                if (!pair.isEmpty()) {
                    s.append("<input type=hidden name=\"").append(escape(decode(is < 0 ? pair : pair.substring(0, is))))
                            .append("\" value=\"").append(escape(is < 0 ? "" : decode(pair.substring(is + 1)))).append("\">");
                }
            }
            // submit() of the prototype: a field of the form may have that name.
            s.append("</form><script>HTMLFormElement.prototype.submit.call(document.forms[0])</script>");
            Files.Answer a = new Files.Answer(b.getString("url"), "text/html; charset=utf-8");
            a.body = s.toString().getBytes("UTF-8");
            form = site.add(a, true);
            session.getSettings().setAllowJavascript(true); // For this page; see onLoadRequest.
            load(form, null);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String decode(String s) throws java.io.UnsupportedEncodingException {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace("\n", "&#10;").replace("\r", "&#13;");
    }

    /** A page given as text, which the phone's own little server then hands to Gecko. */
    private void data(Bundle b) {
        ParcelFileDescriptor fd = b.getParcelable("fd");
        String base = b.getString("base");
        String type = b.getString("type");
        int number = ++site.number;
        shown = b.getString("shown");
        WORKERS.execute(() -> {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
                Files.copy(in, all);
                byte[] body = all.toByteArray();
                String t = type;
                if (b.getBoolean("text")) {
                    t = type.split(";")[0] + "; charset=utf-8";
                    String s = all.toString("UTF-8");
                    if (type.contains("html") && base != null && !base.startsWith("about:") && !base.startsWith("data:")) {
                        s = withBase(s, inside(base));
                    }
                    body = s.replace("file:///", site.root + "/f/").getBytes("UTF-8");
                }
                site.type = t;
                site.data = body;
            } catch (IOException e) {
                Log.w(EngineService.TAG, "page not read", e);
            }
            EngineService.MAIN.post(() -> {
                if (!closed && number == site.number) {
                    load(site.root + "/d/" + number, null);
                }
            });
        });
    }

    /** The base goes after the doctype and the opening tags, or the page would be drawn by other rules. */
    private static String withBase(String html, String base) {
        Matcher m = Pattern.compile("(?is)^\\s*(<!doctype[^>]*>)?\\s*(<html[^>]*>)?\\s*(<head[^>]*>)?")
                .matcher(html);
        int at = m.find() ? m.end() : 0;
        return html.substring(0, at) + "<base href=\"" + base.replace("\"", "%22") + "\">" + html.substring(at);
    }

    /** The address in Gecko of what the app calls {@code url}. */
    private String inside(String url) {
        if (url.startsWith("file://")) {
            return site.root + "/f" + url.substring(7);
        }
        return url.contains(":") ? url : "http://" + url;
    }

    /** And back. */
    private String outside(String url) {
        if (url != null && url.startsWith(site.root)) {
            String rest = url.substring(site.root.length());
            String own = rest.startsWith("/i/") ? site.urlOf(rest.substring(3)) : null;
            return own != null ? own : rest.startsWith("/f/") ? "file://" + rest.substring(2) : shown;
        }
        return url;
    }

    private void script(Bundle b) {
        try {
            JSONObject o = new JSONObject().put("op", "script").put("script", b.getInt("script")).put("code", b.getString("code"));
            if (port != null) {
                port.postMessage(o);
            } else if (scripts.size() < 100) {
                scripts.add(o);
            }
        } catch (JSONException e) {
            Log.w(EngineService.TAG, "script", e);
        }
    }

    /** For the pages that come; what is there already does not get it, as in the phone's WebView. */
    private void java(Bundle b) {
        List<String> methods = b.getStringArrayList("methods");
        if (methods == null) {
            java.remove(b.getString("name"));
        } else {
            java.put(b.getString("name"), methods);
        }
    }

    private void settings(Bundle b) {
        settings = b;
        GeckoSessionSettings s = session.getSettings();
        s.setUserAgentOverride(b.getString("userAgent"));
        s.setAllowJavascript(b.getBoolean("javaScript"));
        if (port != null) {
            try {
                port.postMessage(new JSONObject().put("op", "flags").put("flags", flags()));
            } catch (JSONException e) {
                Log.w(EngineService.TAG, "settings", e);
            }
        }
    }

    /** What the bridge has to know of the app and its settings. */
    private JSONObject flags() {
        try {
            return new JSONObject().put("app", app.name).put("key", site.key).put("root", site.root)
                    .put("wide", settings.getBoolean("wide")).put("console", settings.getBoolean("console"))
                    .put("zoom", settings.getInt("textZoom", 100)).put("noImages", settings.getBoolean("noImages"))
                    .put("intercept", settings.getBoolean("intercept"));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void surface(Bundle b) {
        Surface s = b.getParcelable("surface");
        if (b.getInt("seq") < surfaceSeq) {
            return; // Already taken back.
        }
        surfaceSeq = b.getInt("seq");
        surface = s;
        lastSurface = b;
        show();
    }

    private void show() {
        Bundle b = lastSurface;
        display.surfaceChanged(new GeckoDisplay.SurfaceInfo.Builder(surface).size(b.getInt("w"), b.getInt("h")).build());
        display.screenOriginChanged(b.getInt("left"), b.getInt("top"));
    }

    void surfaceGone(int seq) {
        if (seq >= surfaceSeq) {
            surfaceSeq = seq;
            if (surface != null) {
                display.surfaceDestroyed();
                surface.release();
                surface = null;
            }
        }
    }

    private void key(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            session.getTextInput().onKeyDown(e.getKeyCode(), e);
        } else {
            session.getTextInput().onKeyUp(e.getKeyCode(), e);
        }
    }

    private void find(Bundle b) {
        String text = b.getString("text");
        if (text != null && text.isEmpty()) {
            session.getFinder().clear();
            return;
        }
        session.getFinder().setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL);
        session.getFinder().find(text, b.getBoolean("down") ? 0 : GeckoSession.FINDER_FIND_BACKWARDS).accept(r -> {
            if (r != null) {
                Bundle a = new Bundle();
                a.putInt("index", Math.max(0, r.current - 1));
                a.putInt("count", r.total);
                send("find", a);
            }
        });
    }

    private void answer(Bundle b) {
        int n = b.getInt("req");
        Reply reply = replies.remove(n);
        if (reply != null) {
            reply.take(b);
            return;
        }
        GeckoResult<AllowOrDeny> request = requests.remove(n);
        if (request != null) {
            if (b.getBoolean("allow")) {
                start();
            } else {
                held = null;
            }
            request.complete(b.getBoolean("allow") ? AllowOrDeny.ALLOW : AllowOrDeny.DENY);
        }
        Answer dialog = dialogs.remove(n);
        if (dialog != null) {
            dialog.from(b.getBoolean("allow"), b.getString("value"));
        }
    }

    void ask(String op, Bundle b, Reply reply) {
        int n = ++lastRequest;
        replies.put(n, reply);
        b.putInt("req", n);
        send(op, b);
    }

    /** Asks the app's shouldInterceptRequest. */
    void intercept(String url, boolean isPage, Redirect done) {
        WORKERS.execute(() -> {
            String to = null;
            Bundle b = new Bundle();
            b.putInt("v", id);
            b.putString("url", url);
            try {
                Bundle r = Wire.call(app.back, "intercept", b);
                if (r != null && r.getBoolean("own")) {
                    Files.Answer a = new Files.Answer(url, r.getString("type"));
                    ParcelFileDescriptor fd = r.getParcelable("fd");
                    java.io.InputStream in = fd == null ? new java.io.ByteArrayInputStream(new byte[0])
                            : new ParcelFileDescriptor.AutoCloseInputStream(fd);
                    if (isPage) {
                        ByteArrayOutputStream all = new ByteArrayOutputStream();
                        Files.copy(in, all);
                        in.close();
                        // One byte for each character: only the tag goes in, the rest stays as it is.
                        a.body = a.type.contains("html") ? withBase(all.toString("ISO-8859-1"), url).getBytes("ISO-8859-1")
                                : all.toByteArray();
                    } else {
                        a.stream = in;
                    }
                    to = site.add(a, isPage);
                }
            } catch (RemoteException | IOException e) {
                Log.d(EngineService.TAG, "not intercepted: " + e);
            }
            done.to(to);
        });
    }

    // ---- from the page's side of the bridge ----------------------------------------------------------------------

    @Override
    public void onConnect(WebExtension.Port p) {
        port = p;
        p.setDelegate(this);
        for (JSONObject o : scripts) {
            p.postMessage(o);
        }
        scripts.clear();
    }

    @Override
    public void onDisconnect(WebExtension.Port p) {
        if (port == p) {
            port = null;
        }
    }

    @Override
    public void onPortMessage(Object message, WebExtension.Port p) {
        JSONObject m = (JSONObject) message;
        Bundle b = new Bundle();
        switch (m.optString("op")) {
            case "size":
                b.putInt("h", m.optInt("h"));
                send("size", b);
                break;
            case "script":
                b.putInt("script", m.optInt("script"));
                b.putString("result", m.optString("result"));
                send("script", b);
                break;
            case "console":
                b.putString("level", m.optString("level"));
                b.putString("text", m.optString("text"));
                b.putString("source", outside(m.optString("source")));
                b.putInt("line", m.optInt("line"));
                send("console", b);
                break;
            case "cookies":
                gecko.cookies.fromPage(app.name, m.optString("url"), m.optString("value"));
                break;
            default:
                break;
        }
    }

    /** page.js asks with window.prompt, the only call of a page that can wait for an answer. */
    private GeckoResult<PromptResponse> ask(TextPrompt prompt) throws JSONException {
        JSONObject m = new JSONObject(prompt.message.substring(ASK.length()));
        if ("hello".equals(m.getString("op"))) {
            JSONObject all = new JSONObject();
            for (Map.Entry<String, List<String>> e : java.entrySet()) {
                all.put(e.getKey(), new JSONArray(e.getValue()));
            }
            return GeckoResult.fromValue(prompt.confirm(new JSONObject().put("java", all).put("flags", flags()).toString()));
        }
        Bundle b = new Bundle();
        b.putInt("v", id);
        b.putString("name", m.getString("name"));
        b.putString("method", m.getString("method"));
        b.putString("args", m.getJSONArray("args").toString());
        GeckoResult<PromptResponse> result = new GeckoResult<>();
        WORKERS.execute(() -> {
            JSONObject answer = new JSONObject();
            try {
                Bundle r = Wire.call(app.back, "java", b);
                answer.put("result", r == null ? null : r.getString("result"));
                answer.put("error", r == null ? "Java is not there" : r.getString("error"));
            } catch (RemoteException | JSONException e) {
                Log.d(EngineService.TAG, "no answer from the app");
            }
            EngineService.MAIN.post(() -> result.complete(prompt.confirm(answer.toString())));
        });
        return result;
    }

    // ---- what Gecko reports --------------------------------------------------------------------------------------

    private void sendUrl(String op, String url) {
        Bundle b = new Bundle();
        b.putString("url", outside(url));
        send(op, b);
    }

    private void sendFlag(String name, boolean back, boolean forward) {
        Bundle b = new Bundle();
        b.putBoolean("back", back);
        b.putBoolean("forward", forward);
        send("nav", b);
    }

    private boolean canBack;
    private boolean canForward;

    @Override
    public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean gesture) {
        if (begun && !url.equals(form)) {
            start(); // Back, forward and the like ask nobody.
            sendUrl("location", url);
        }
    }

    @Override
    public void onCanGoBack(GeckoSession s, boolean can) {
        canBack = can;
        sendFlag("nav", canBack, canForward);
    }

    @Override
    public void onCanGoForward(GeckoSession s, boolean can) {
        canForward = can;
        sendFlag("nav", canBack, canForward);
    }

    @Override
    public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest r) {
        if (DEBUG) {
            Log.d(EngineService.TAG, "onLoadRequest " + r);
        }
        boolean sent = form != null && form.equals(r.triggerUri);
        if (sent) {
            form = null;
            session.getSettings().setAllowJavascript(settings.getBoolean("javaScript"));
        }
        if (r.isRedirect && r.uri.startsWith(site.root + "/i/")) {
            return GeckoResult.allow(); // The app's own answer, see intercept.
        }
        // Apps wait for the address that a login page leads back to, so they hear of redirects also after loadUrl.
        if (sent || !r.isRedirect && (r.isDirectNavigation || r.triggerUri == null)) {
            if (!r.uri.equals(repeated)) {
                loading = false; // What stops now is the page before.
            }
            repeated = null;
            direct = r.uri;
            return GeckoResult.allow();
        }
        if (r.uri.startsWith("about:") || r.uri.startsWith("javascript:")) {
            return GeckoResult.allow();
        }
        boolean window = r.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW;
        if (window && settings.getBoolean("windows")) {
            return GeckoResult.allow(); // onNewSession asks.
        }
        GeckoResult<AllowOrDeny> result = new GeckoResult<>();
        int n = ++lastRequest;
        requests.put(n, result);
        Bundle b = new Bundle();
        b.putInt("req", n);
        b.putString("url", outside(r.uri));
        send("request", b);
        if (!window) {
            return result;
        }
        // No second window: like a WebView without onCreateWindow, the page opens here.
        return result.then(a -> {
            if (a == AllowOrDeny.ALLOW) {
                EngineService.MAIN.post(() -> load(r.uri, null));
            }
            return GeckoResult.deny();
        });
    }

    @Override
    public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
        if (!settings.getBoolean("windows")) {
            return null;
        }
        GeckoResult<GeckoSession> result = new GeckoResult<>();
        ask("window", new Bundle(), a -> {
            Page page = a.getBoolean("allow") ? app.pages.get(a.getInt("view")) : null;
            result.complete(page == null || page == this ? null : page.fresh());
        });
        return result;
    }

    /**
     * Shown instead of a page with a bad certificate. Only such a page can read that certificate and let it through; it
     * asks with a prompt, which onTextPrompt takes.
     */
    private static final String CERTIFICATE = "data:text/html;charset=utf-8," + Uri.encode("<!DOCTYPE html><meta charset=utf-8>"
            + "<script>let c = ''; try { c = document.getFailedCertSecurityInfo().certChainStrings[0] } catch (e) { }"
            + "if (prompt(c) === 'yes') document.addCertException(true).then(() => location.reload())</script>");

    /** The address whose certificate is being asked about. */
    private String doubtful;
    /** The app said yes, and the page is loaded once more. Nobody hears of that either. */
    private boolean again;
    /** The address of that; its onLoadRequest may come after its start. */
    private String repeated;

    private GeckoResult<String> badCertificate(String url) {
        doubtful = url;
        session.getSettings().setAllowJavascript(true); // For the page above.
        return GeckoResult.fromValue(CERTIFICATE);
    }

    private GeckoResult<PromptResponse> askCertificate(TextPrompt p) {
        String url = doubtful;
        GeckoResult<PromptResponse> result = new GeckoResult<>();
        askCertificate(url, p.message, yes -> {
            if (!yes) {
                if (url.equals(doubtful)) {
                    doubtful = null;
                }
                result.complete(p.dismiss());
                session.getSettings().setAllowJavascript(settings.getBoolean("javaScript"));
                onPageStop(session, false);
                return;
            }
            gecko.cookies.trust(app.name, url, p.message, () -> {
                if (url.equals(doubtful)) {
                    doubtful = null;
                    again = true;
                    repeated = url;
                }
                result.complete(p.confirm("yes"));
            });
        });
        return result;
    }

    interface Decision {
        void take(boolean yes);
    }

    void askCertificate(String url, String base64, Decision done) {
        Bundle b = new Bundle();
        b.putString("url", url);
        int kind = 3; // SslError.SSL_UNTRUSTED
        try {
            byte[] der = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(der));
            b.putByteArray("cert", der);
            java.util.Date now = new java.util.Date();
            if (now.before(c.getNotBefore())) {
                kind = 0;
            } else if (now.after(c.getNotAfter())) {
                kind = 1;
            } else if (!names(c, Uri.parse(url).getHost())) {
                kind = 2;
            }
        } catch (CertificateException | RuntimeException x) {
            Log.w(EngineService.TAG, "certificate", x);
        }
        b.putInt("error", kind);
        ask("ssl", b, a -> done.take(a.getBoolean("allow")));
    }

    /** Whether the certificate is for this host; only to tell the app what is wrong with it. */
    private static boolean names(X509Certificate c, String host) throws CertificateException {
        if (host == null || c.getSubjectAlternativeNames() == null) {
            return false;
        }
        for (List<?> n : c.getSubjectAlternativeNames()) {
            String name = String.valueOf(n.get(1));
            int dot = host.indexOf('.');
            if (name.equalsIgnoreCase(host) || name.startsWith("*.") && dot > 0 && name.substring(1).equalsIgnoreCase(host.substring(dot))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onSecurityChange(GeckoSession s, SecurityInformation i) {
        Bundle b = new Bundle();
        try {
            if (i.certificate != null) {
                b.putByteArray("cert", i.certificate.getEncoded());
            }
        } catch (CertificateException e) {
            Log.w(EngineService.TAG, "certificate", e);
        }
        send("cert", b);
    }

    @Override
    public void onFullScreen(GeckoSession s, boolean on) {
        Bundle b = new Bundle();
        b.putBoolean("on", on);
        send("full", b);
    }

    @Override
    public GeckoResult<String> onLoadError(GeckoSession s, String url, WebRequestError e) {
        if (e.code == WebRequestError.ERROR_SECURITY_BAD_CERT && url != null) {
            return badCertificate(url);
        }
        Bundle b = new Bundle();
        b.putString("url", outside(url));
        b.putInt("code", code(e.code));
        b.putString("text", "net::ERR_" + e.code);
        send("error", b);
        return null;
    }

    /** The numbers of WebViewClient. */
    private static int code(int c) {
        switch (c) {
            case WebRequestError.ERROR_UNKNOWN_HOST: return -2;
            case WebRequestError.ERROR_CONNECTION_REFUSED:
            case WebRequestError.ERROR_OFFLINE: return -6;
            case WebRequestError.ERROR_NET_TIMEOUT: return -8;
            case WebRequestError.ERROR_REDIRECT_LOOP: return -9;
            case WebRequestError.ERROR_UNKNOWN_PROTOCOL: return -10;
            case WebRequestError.ERROR_SECURITY_SSL:
            case WebRequestError.ERROR_SECURITY_BAD_CERT: return -11;
            case WebRequestError.ERROR_MALFORMED_URI: return -12;
            case WebRequestError.ERROR_FILE_NOT_FOUND: return -14;
            default: return -1;
        }
    }

    @Override
    public void onPageStart(GeckoSession s, String url) {
        if (url.equals(form) || url.equals(CERTIFICATE)) {
            return;
        }
        if (again) {
            again = false;
            loading = true;
            session.getSettings().setAllowJavascript(settings.getBoolean("javaScript"));
            return;
        }
        doubtful = null;
        if (!begun && (first == null || url.startsWith("about:") && !url.equals(first))) {
            return;
        }
        begun = true;
        held = url;
        if (url.equals(direct)) {
            start();
        }
    }

    private void start() {
        if (held != null) {
            loading = true;
            sendUrl("start", held);
            held = null;
            direct = null;
        }
    }

    @Override
    public void onPageStop(GeckoSession s, boolean ok) {
        if (doubtful != null || again) {
            return; // Not the end: the certificate comes first.
        }
        if (clearHistory) {
            clearHistory = false;
            session.purgeHistory(); // Asked for while the page was loading.
        }
        if (loading) {
            loading = false;
            send("stop");
        }
    }

    @Override
    public void onProgressChange(GeckoSession s, int progress) {
        if (loading && progress < 100) {
            Bundle b = new Bundle();
            b.putInt("n", progress);
            send("progress", b);
        }
    }

    @Override
    public void onTitleChange(GeckoSession s, String title) {
        if (begun && title != null && !title.isEmpty()) {
            Bundle b = new Bundle();
            b.putString("title", title);
            send("title", b);
        }
    }

    @Override
    public void onCloseRequest(GeckoSession s) {
        send("close");
    }

    @Override
    public void onFirstComposite(GeckoSession s) {
        send("painted");
    }

    @Override
    public void onContextMenu(GeckoSession s, int x, int y, ContextElement e) {
        Bundle b = new Bundle();
        boolean image = e.type == ContextElement.TYPE_IMAGE;
        b.putInt("type", image ? e.linkUri != null ? 8 : 5 : e.linkUri != null ? 7 : 0); // As in HitTestResult.
        b.putString("extra", outside(image ? e.srcUri : e.linkUri));
        send("context", b);
    }

    @Override
    public void onExternalResponse(GeckoSession s, WebResponse r) {
        Bundle b = new Bundle();
        b.putString("url", outside(r.uri));
        b.putString("disposition", header(r, "content-disposition"));
        b.putString("type", header(r, "content-type"));
        try {
            b.putLong("length", Long.parseLong(header(r, "content-length")));
        } catch (NumberFormatException e) {
            b.putLong("length", -1);
        }
        send("download", b);
        if (r.body != null) {
            WORKERS.execute(() -> {
                try {
                    r.body.close(); // The app loads it itself.
                } catch (IOException e) {
                    Log.d(EngineService.TAG, "close: " + e);
                }
            });
        }
    }

    private static String header(WebResponse r, String name) {
        for (Map.Entry<String, String> e : r.headers.entrySet()) {
            if (name.equalsIgnoreCase(e.getKey())) {
                return e.getValue();
            }
        }
        return "";
    }

    @Override
    public void onCrash(GeckoSession s) {
        again();
    }

    @Override
    public void onKill(GeckoSession s) {
        again();
    }

    /** The process with the page is gone, usually for lack of memory. */
    private void again() {
        port = null;
        EngineService.MAIN.post(() -> {
            if (!closed) {
                session.open(gecko.runtime);
                session.reload();
            }
        });
    }

    @Override
    public void onHistoryStateChange(GeckoSession s, HistoryList list) {
        JSONArray all = new JSONArray();
        try {
            for (HistoryItem i : list) {
                all.put(new JSONObject().put("url", outside(i.getUri())).put("title", i.getTitle()));
            }
        } catch (JSONException e) {
            Log.w(EngineService.TAG, "history", e);
        }
        Bundle b = new Bundle();
        b.putString("list", all.toString());
        b.putInt("index", list.getCurrentIndex());
        send("history", b);
    }

    @Override
    public void onScrollChanged(GeckoSession s, int x, int y) {
        Bundle b = new Bundle();
        b.putInt("x", x);
        b.putInt("y", y);
        send("scroll", b);
    }

    // ---- dialogs -------------------------------------------------------------------------------------------------

    private GeckoResult<PromptResponse> dialog(String kind, String text, Bundle b, Answer answer) {
        int n = ++lastRequest;
        Dialog d = new Dialog(answer);
        dialogs.put(n, d);
        b.putInt("req", n);
        b.putString("kind", kind);
        b.putString("text", text);
        send("dialog", b);
        return d.result;
    }

    @Override
    public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s, AlertPrompt p) {
        return dialog("alert", p.message, new Bundle(), (ok, value) -> p.dismiss());
    }

    @Override
    public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s, ButtonPrompt p) {
        return dialog("confirm", p.message, new Bundle(),
                (ok, value) -> p.confirm(ok ? ButtonPrompt.Type.POSITIVE : ButtonPrompt.Type.NEGATIVE));
    }

    @Override
    public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s, TextPrompt p) {
        if (doubtful != null && (p.message == null || !p.message.startsWith(ASK))) {
            return askCertificate(p);
        }
        if (p.message != null && p.message.startsWith(ASK)) {
            try {
                return ask(p);
            } catch (JSONException e) {
                return GeckoResult.fromValue(p.dismiss());
            }
        }
        Bundle b = new Bundle();
        b.putString("default", p.defaultValue);
        return dialog("prompt", p.message, b, (ok, value) -> ok ? p.confirm(value == null ? "" : value) : p.dismiss());
    }

    @Override
    public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s, ChoicePrompt p) {
        List<ChoicePrompt.Choice> all = new ArrayList<>();
        flatten(p.choices, all);
        String[] labels = new String[all.size()];
        boolean[] chosen = new boolean[labels.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = all.get(i).label;
            chosen[i] = all.get(i).selected;
        }
        Bundle b = new Bundle();
        b.putStringArray("labels", labels);
        b.putBooleanArray("chosen", chosen);
        b.putBoolean("many", p.type == ChoicePrompt.Type.MULTIPLE);
        return dialog("choice", p.title, b, (ok, value) -> {
            if (!ok || value == null) {
                return p.dismiss();
            }
            List<String> ids = new ArrayList<>();
            for (String n : value.split(",")) {
                if (!n.isEmpty()) {
                    ids.add(all.get(Integer.parseInt(n)).id);
                }
            }
            return p.confirm(ids.toArray(new String[0]));
        });
    }

    @Override
    public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
        return dialog("unload", "Leave this page?", new Bundle(),
                (ok, value) -> p.confirm(ok ? AllowOrDeny.ALLOW : AllowOrDeny.DENY));
    }

    @Override
    public GeckoResult<PromptResponse> onPopupPrompt(GeckoSession s, PopupPrompt p) {
        return GeckoResult.fromValue(p.confirm(settings.getBoolean("popups") ? AllowOrDeny.ALLOW : AllowOrDeny.DENY));
    }

    @Override
    public GeckoResult<PromptResponse> onDateTimePrompt(GeckoSession s, DateTimePrompt p) {
        Bundle b = new Bundle();
        b.putString("default", p.defaultValue);
        b.putInt("type", p.type); // 1 date, 2 month, 3 week, 4 time, 5 date and time
        return dialog("date", "", b, (ok, value) -> ok && value != null ? p.confirm(value) : p.dismiss());
    }

    @Override
    public GeckoResult<PromptResponse> onAuthPrompt(GeckoSession s, AuthPrompt p) {
        Bundle b = new Bundle();
        String host = p.authOptions.uri == null ? null : Uri.parse(p.authOptions.uri).getHost();
        b.putString("host", host == null ? "" : host);
        // Gecko puts the realm into a sentence, between quotation marks.
        Matcher m = Pattern.compile("[\u201c\"](.*)[\u201d\"]").matcher(p.message == null ? "" : p.message);
        b.putString("realm", m.find() ? m.group(1) : "");
        b.putBoolean("again", (p.authOptions.flags & AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED) != 0);
        GeckoResult<PromptResponse> result = new GeckoResult<>();
        ask("auth", b, a -> {
            String name = a.getString("name");
            String password = a.getString("password");
            boolean only = (p.authOptions.flags & AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0;
            result.complete(!a.getBoolean("allow") ? p.dismiss() : only ? p.confirm(password) : p.confirm(name, password));
        });
        return result;
    }

    @Override
    public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s, FilePrompt p) {
        Bundle b = new Bundle();
        StringBuilder types = new StringBuilder();
        for (String t : p.mimeTypes == null ? new String[0] : p.mimeTypes) {
            types.append(types.length() == 0 ? "" : ",").append(t);
        }
        b.putString("types", types.toString());
        b.putString("capture", p.capture == FilePrompt.Capture.NONE ? "" : "camera");
        GeckoResult<PromptResponse> result = new GeckoResult<>();
        ask("choose", b, a -> WORKERS.execute(() -> {
            Uri[] files = Uploads.copy(app.context, a);
            EngineService.MAIN.post(() -> result.complete(files == null ? p.dismiss()
                    : p.type == FilePrompt.Type.MULTIPLE ? p.confirm(app.context, files) : p.confirm(app.context, files[0])));
        }));
        return result;
    }

    private static void flatten(ChoicePrompt.Choice[] from, List<ChoicePrompt.Choice> to) {
        for (ChoicePrompt.Choice c : from) {
            if (c.items != null) {
                flatten(c.items, to);
            } else if (!c.separator && !c.disabled) {
                to.add(c);
            }
        }
    }
}
