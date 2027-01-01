package net.ple.gecko;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ConsoleMessage;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One WebView drawn by Gecko. The public methods have the names of {@code WebViewProvider}, and those of
 * {@link ViewPart} the names of its {@code ViewDelegate}; see {@link ByName}. What the app asks for goes to the
 * engine as messages, and what it reads (address, title, progress) is kept here from the engine's events.
 */
public final class GeckoProvider {
    private final WebView view;
    private final Access access;
    private final Engine engine = Engine.get();
    private final int id;
    private final Settings settings = new Settings(this);
    private final ViewPart viewPart = new ViewPart();
    private final Object viewDelegate;
    private final Object scrollDelegate;

    private WebViewClient client = new WebViewClient();
    private boolean clientSet;
    private WebChromeClient chrome;
    private DownloadListener downloads;
    private final Map<String, Object> javaObjects = new HashMap<String, Object>();
    private final Map<Integer, ValueCallback<String>> scripts = new HashMap<Integer, ValueCallback<String>>();
    private int lastScript;

    private String url;
    private String originalUrl;
    private String title;
    private int progress = 100;
    private boolean back;
    private boolean forward;
    private JSONArray history = new JSONArray();
    private int historyIndex;
    private int contentHeight;
    private int pageHeight;
    private boolean paused;
    private boolean destroyed;
    private boolean fromEngine; // A scroll that the page made, not the app.
    private WebView.FindListener find;
    private int[] hit = {0};
    private String hitExtra;

    private View screen;
    private Surface surface;
    private int surfaceCount;
    /** The view that a page in full screen draws into; the app shows it. */
    private View full;
    private Surface fullSurface;
    private SslCertificate certificate;
    private final Map<String, String[]> passwords = new HashMap<String, String[]>();
    private boolean passKey;
    private Bundle lastLoad;
    private String lastLoadOp;

    GeckoProvider(WebView view, Object access) throws Exception {
        this.view = view;
        this.access = new Access(view, access);
        viewDelegate = ByName.as("android.webkit.WebViewProvider$ViewDelegate", viewPart);
        scrollDelegate = ByName.as("android.webkit.WebViewProvider$ScrollDelegate", new ScrollPart());
        id = engine.add(this);
        open();
    }

    boolean destroyed() {
        return destroyed;
    }

    WebView view() {
        return view;
    }

    private Bundle b() {
        Bundle b = new Bundle();
        b.putInt("v", id);
        return b;
    }

    private void post(String op, Bundle b) {
        if (!destroyed) {
            engine.post(op, b);
        }
    }

    private void post(String op) {
        post(op, b());
    }

    private void open() {
        engine.post("open", b());
        sendSettings();
    }

    /** The engine was restarted: the same page again. */
    void reopen() {
        if (destroyed) {
            return;
        }
        open();
        for (String name : new ArrayList<String>(javaObjects.keySet())) {
            sendInterface(name);
        }
        if (surface != null) {
            sendSurface();
        }
        sendActive();
        if (url != null && !url.startsWith("about:")) {
            loadUrl(url);
        } else if (lastLoad != null) {
            post(lastLoadOp, lastLoad);
        }
    }

    void sendSettings() {
        Bundle b = b();
        settings.write(b);
        b.putBoolean("console", Handlers.overrides(chrome, WebChromeClient.class, "onConsoleMessage", ConsoleMessage.class)
                || Handlers.overrides(chrome, WebChromeClient.class, "onConsoleMessage", String.class, int.class, String.class));
        b.putBoolean("intercept", interceptor() || resources());
        if (!Handlers.overrides(chrome, WebChromeClient.class, "onCreateWindow", WebView.class, boolean.class, boolean.class,
                Message.class)) {
            b.putBoolean("windows", false); // Then the page opens in this one.
        }
        post("settings", b);
    }

    private boolean interceptor() {
        return Handlers.overrides(client, WebViewClient.class, "shouldInterceptRequest", WebView.class, String.class);
    }

    private boolean resources() {
        return Handlers.overrides(client, WebViewClient.class, "onLoadResource", WebView.class, String.class);
    }

    private void main(Runnable r) {
        if (android.os.Looper.myLooper() == engine.main.getLooper()) {
            r.run();
        } else {
            engine.main.post(r);
        }
    }

    // ---- events of the engine, on the main thread --------------------------------------------------------------

    void event(String op, Bundle b) {
        if ("start".equals(op)) {
            url = b.getString("url");
            originalUrl = url;
            progress = 0;
            final String u = url;
            app(new Runnable() {
                @Override
                public void run() {
                    client.onPageStarted(view, u, null);
                }
            });
        } else if ("progress".equals(op)) {
            progress = b.getInt("n");
            if (chrome != null) {
                app(new Runnable() {
                    @Override
                    public void run() {
                        chrome.onProgressChanged(view, progress);
                    }
                });
            }
        } else if ("stop".equals(op)) {
            progress = 100;
            app(new Runnable() {
                @Override
                public void run() {
                    if (chrome != null) {
                        chrome.onProgressChanged(view, 100);
                    }
                    client.onPageFinished(view, url);
                }
            });
        } else if ("title".equals(op)) {
            title = b.getString("title");
            if (chrome != null) {
                app(new Runnable() {
                    @Override
                    public void run() {
                        chrome.onReceivedTitle(view, title);
                    }
                });
            }
        } else if ("location".equals(op)) {
            final String u = b.getString("url");
            final boolean again = u != null && u.equals(url);
            url = u;
            app(new Runnable() {
                @Override
                public void run() {
                    client.doUpdateVisitedHistory(view, u, again);
                }
            });
        } else if ("nav".equals(op)) {
            back = b.getBoolean("back");
            forward = b.getBoolean("forward");
        } else if ("history".equals(op)) {
            try {
                history = new JSONArray(b.getString("list"));
                historyIndex = b.getInt("index");
            } catch (JSONException e) {
                Log.w(Factory.TAG, "history not read", e);
            }
        } else if ("scroll".equals(op)) {
            fromEngine = true;
            try {
                int x = b.getInt("x");
                int y = b.getInt("y");
                if (screen != null) {
                    screen.setTranslationX(x);
                    screen.setTranslationY(y);
                }
                access.scrollTo(x, y);
            } finally {
                fromEngine = false;
            }
        } else if ("size".equals(op)) {
            pageHeight = b.getInt("h");
            if (contentHeight != pageHeight) {
                contentHeight = pageHeight;
                ViewGroup.LayoutParams p = view.getLayoutParams();
                if (p != null && p.height == ViewGroup.LayoutParams.WRAP_CONTENT) {
                    view.requestLayout();
                }
            }
        } else if ("request".equals(op)) {
            request(b);
        } else if ("dialog".equals(op)) {
            dialog(b);
        } else if ("script".equals(op)) {
            ValueCallback<String> done = scripts.remove(b.getInt("script"));
            if (done != null) {
                done.onReceiveValue(b.getString("result"));
            }
        } else if ("error".equals(op)) {
            final Bundle e = b;
            app(new Runnable() {
                @Override
                public void run() {
                    client.onReceivedError(view, e.getInt("code"), e.getString("text"), e.getString("url"));
                }
            });
        } else if ("download".equals(op)) {
            if (downloads != null) {
                final Bundle d = b;
                app(new Runnable() {
                    @Override
                    public void run() {
                        downloads.onDownloadStart(d.getString("url"), settings.getUserAgentString(), d.getString("disposition"),
                                d.getString("type"), d.getLong("length", -1));
                    }
                });
            }
        } else if ("context".equals(op)) {
            hit = new int[] {b.getInt("type")};
            hitExtra = b.getString("extra");
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            view.performLongClick();
        } else if ("find".equals(op)) {
            if (find != null) {
                find.onFindResultReceived(b.getInt("index"), b.getInt("count"), true);
            }
        } else if ("close".equals(op)) {
            if (chrome != null) {
                chrome.onCloseWindow(view);
            }
        } else if ("full".equals(op)) {
            full(b.getBoolean("on"));
        } else if ("cert".equals(op)) {
            certificate = certificate(b);
        } else if ("console".equals(op)) {
            console(b);
        } else if ("window".equals(op)) {
            window(reply(b));
        } else if ("choose".equals(op)) {
            file(b, reply(b));
        } else if ("auth".equals(op)) {
            auth(b, reply(b));
        } else if ("ssl".equals(op)) {
            ssl(b, reply(b));
        } else if ("geo".equals(op)) {
            place(b, reply(b));
        } else if ("keyboard".equals(op)) {
            keyboard(b);
        } else if ("painted".equals(op)) {
            view.invalidate();
        }
    }

    /** Runs code of the app. Its exceptions go on as they are, like with the phone's own WebView. */
    private static void app(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            throw new ByName.AppException(e);
        }
    }

    private void request(final Bundle b) {
        final boolean[] own = {false};
        try {
            final String u = b.getString("url");
            if (clientSet) {
                app(new Runnable() {
                    @Override
                    public void run() {
                        own[0] = client.shouldOverrideUrlLoading(view, u);
                    }
                });
            } else if (!u.startsWith("http") && !u.startsWith("file:") && !u.startsWith("about:") && !u.startsWith("data:")) {
                own[0] = true; // tel:, market: and so on: nothing in Gecko can show them.
            }
        } finally {
            Bundle r = b();
            r.putInt("req", b.getInt("req"));
            r.putBoolean("allow", !own[0]);
            post("answer", r);
        }
    }

    // ---- questions of the page that the app answers, or the phone's WebView would have said no -----------------

    private Handlers.Answer reply(Bundle question) {
        final int n = question.getInt("req");
        return new Handlers.Answer() {
            private boolean done;

            @Override
            public synchronized void answer(Bundle b) {
                if (!done) {
                    done = true;
                    b.putInt("v", id);
                    b.putInt("req", n);
                    post("answer", b);
                }
            }
        };
    }

    private void no(Handlers.Answer to) {
        to.answer(new Bundle());
    }

    private void file(final Bundle b, final Handlers.Answer to) {
        final boolean[] asked = {false};
        app(new Runnable() {
            @Override
            public void run() {
                asked[0] = chrome != null && Chooser.ask(chrome, new ValueCallback<Uri>() {
                    @Override
                    public void onReceiveValue(Uri uri) {
                        Chooser.send(view.getContext(), uri, to);
                    }
                }, b.getString("types"), b.getString("capture"));
            }
        });
        if (!asked[0]) {
            no(to);
        }
    }

    private void auth(final Bundle b, final Handlers.Answer to) {
        final HttpAuthHandler h;
        try {
            h = Handlers.auth(b.getBoolean("again"), to);
        } catch (Exception e) {
            Log.w(Factory.TAG, "the app is not asked for the password", e);
            no(to);
            return;
        }
        app(new Runnable() {
            @Override
            public void run() {
                client.onReceivedHttpAuthRequest(view, h, b.getString("host"), b.getString("realm"));
            }
        });
    }

    private static SslCertificate certificate(Bundle b) {
        byte[] der = b.getByteArray("cert");
        if (der == null) {
            return null;
        }
        try {
            return new SslCertificate((X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(der)));
        } catch (java.security.cert.CertificateException e) {
            Log.w(Factory.TAG, "certificate", e);
            return null;
        }
    }

    private void ssl(Bundle b, final Handlers.Answer to) {
        final SslErrorHandler h;
        final SslError error;
        try {
            h = Handlers.ssl(to);
            error = new SslError(b.getInt("error"), certificate(b), b.getString("url"));
        } catch (Exception e) {
            Log.w(Factory.TAG, "the app is not asked about the certificate", e);
            no(to);
            return;
        }
        app(new Runnable() {
            @Override
            public void run() {
                client.onReceivedSslError(view, h, error);
            }
        });
    }

    private void place(final Bundle b, final Handlers.Answer to) {
        if (!Handlers.overrides(chrome, WebChromeClient.class, "onGeolocationPermissionsShowPrompt", String.class,
                GeolocationPermissions.Callback.class)) {
            no(to);
            return;
        }
        app(new Runnable() {
            @Override
            public void run() {
                chrome.onGeolocationPermissionsShowPrompt(b.getString("origin"), new GeolocationPermissions.Callback() {
                    @Override
                    public void invoke(String origin, boolean allow, boolean retain) {
                        Bundle a = new Bundle();
                        a.putBoolean("allow", allow);
                        a.putBoolean("retain", retain);
                        to.answer(a);
                    }
                });
            }
        });
    }

    private void window(final Handlers.Answer to) {
        final WebView.WebViewTransport transport = view.new WebViewTransport();
        final Message message = new Handler(engine.main.getLooper()) {
            @Override
            public void handleMessage(Message m) {
                WebView w = transport.getWebView();
                Bundle a = new Bundle();
                a.putInt("view", w == null ? 0 : engine.idOf(w));
                a.putBoolean("allow", a.getInt("view") != 0);
                to.answer(a);
            }
        }.obtainMessage(0, transport);
        final boolean[] own = {false};
        app(new Runnable() {
            @Override
            public void run() {
                own[0] = chrome != null && chrome.onCreateWindow(view, false, true, message);
            }
        });
        if (!own[0]) {
            no(to);
        }
    }

    private void console(final Bundle b) {
        if (chrome == null) {
            return;
        }
        String l = b.getString("level");
        final ConsoleMessage.MessageLevel level = "error".equals(l) ? ConsoleMessage.MessageLevel.ERROR
                : "warn".equals(l) ? ConsoleMessage.MessageLevel.WARNING : "debug".equals(l) ? ConsoleMessage.MessageLevel.DEBUG
                : ConsoleMessage.MessageLevel.LOG;
        app(new Runnable() {
            @Override
            public void run() {
                chrome.onConsoleMessage(new ConsoleMessage(b.getString("text"), b.getString("source"), b.getInt("line"), level));
            }
        });
    }

    /** What the app gives instead of something from the network; null when it gives nothing. Not on the main thread. */
    private WebResourceResponse own(final String u) {
        if (resources()) {
            engine.main.post(new Runnable() {
                @Override
                public void run() {
                    client.onLoadResource(view, u);
                }
            });
        }
        return interceptor() ? client.shouldInterceptRequest(view, u) : null;
    }

    Bundle intercept(String u) throws IOException {
        WebResourceResponse r = own(u);
        if (r == null) {
            return null;
        }
        Bundle b = new Bundle();
        b.putBoolean("own", true);
        String type = r.getMimeType() == null ? "application/octet-stream" : r.getMimeType();
        b.putString("type", r.getEncoding() == null || type.contains("charset") ? type : type + "; charset=" + r.getEncoding());
        if (r.getData() != null) {
            b.putParcelable("fd", pipe(r.getData()));
        }
        return b;
    }

    // ---- full screen -------------------------------------------------------------------------------------------

    private void full(boolean on) {
        if (!on) {
            if (full != null) {
                dropFull();
                full = null;
                app(new Runnable() {
                    @Override
                    public void run() {
                        if (chrome != null) {
                            chrome.onHideCustomView();
                        }
                    }
                });
                sendSurface();
                sendActive();
            }
            return;
        }
        if (full != null || !Handlers.overrides(chrome, WebChromeClient.class, "onShowCustomView", View.class,
                WebChromeClient.CustomViewCallback.class)) {
            post("exitFull");
            return;
        }
        full = screen(new Drawn() {
            @Override
            public void on(Surface s) {
                fullSurface = s;
                sendSurface();
            }

            @Override
            public void off() {
                dropFull();
            }
        });
        full.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                return viewPart.onTouchEvent(e);
            }
        });
        app(new Runnable() {
            @Override
            public void run() {
                chrome.onShowCustomView(full, new WebChromeClient.CustomViewCallback() {
                    @Override
                    public void onCustomViewHidden() {
                        post("exitFull");
                    }
                });
            }
        });
        sendActive();
    }

    private void dropFull() {
        if (fullSurface != null) {
            fullSurface = null;
            gone();
            sendSurface(); // Back to the usual place, if that is still there.
        }
    }

    private void dialog(final Bundle b) {
        final String kind = b.getString("kind");
        final String text = b.getString("text");
        final Dialogs.Answer answer = new Dialogs.Answer() {
            private boolean done;

            @Override
            public void answer(boolean ok, String value) {
                if (!done) {
                    done = true;
                    Bundle r = b();
                    r.putInt("req", b.getInt("req"));
                    r.putBoolean("allow", ok);
                    r.putString("value", value);
                    post("answer", r);
                }
            }
        };
        if (chrome != null && !"choice".equals(kind) && !"date".equals(kind)) {
            try {
                final Object result = Dialogs.result(kind, answer);
                final boolean[] own = {false};
                app(new Runnable() {
                    @Override
                    public void run() {
                        if ("alert".equals(kind)) {
                            own[0] = chrome.onJsAlert(view, url, text, (android.webkit.JsResult) result);
                        } else if ("confirm".equals(kind)) {
                            own[0] = chrome.onJsConfirm(view, url, text, (android.webkit.JsResult) result);
                        } else if ("unload".equals(kind)) {
                            own[0] = chrome.onJsBeforeUnload(view, url, text, (android.webkit.JsResult) result);
                        } else {
                            own[0] = chrome.onJsPrompt(view, url, text, b.getString("default"),
                                    (android.webkit.JsPromptResult) result);
                        }
                    }
                });
                if (own[0]) {
                    return;
                }
            } catch (ByName.AppException e) {
                answer.answer(false, null);
                throw e;
            } catch (Exception e) {
                Log.w(Factory.TAG, "the app is not asked about this dialog", e);
            }
        }
        Dialogs.show(view.getContext(), kind, text, b, answer);
    }

    // ---- objects of the app for the page -----------------------------------------------------------------------

    public void addJavascriptInterface(Object object, String name) {
        if (object == null || name == null) {
            return;
        }
        synchronized (javaObjects) {
            javaObjects.put(name, object);
        }
        sendInterface(name);
    }

    public void removeJavascriptInterface(String name) {
        synchronized (javaObjects) {
            javaObjects.remove(name);
        }
        Bundle b = b();
        b.putString("name", name);
        post("java", b);
    }

    private void sendInterface(String name) {
        ArrayList<String> names = new ArrayList<String>();
        for (Method m : javaObjects.get(name).getClass().getMethods()) {
            if (callable(m) && !names.contains(m.getName())) {
                names.add(m.getName());
            }
        }
        Bundle b = b();
        b.putString("name", name);
        b.putStringArrayList("methods", names);
        post("java", b);
    }

    /** From target SDK 17 on only methods marked with {@code @JavascriptInterface}, like in the phone's WebView. */
    private boolean callable(Method m) {
        if (m.getDeclaringClass() == Object.class) {
            return false;
        }
        return view.getContext().getApplicationInfo().targetSdkVersion < 17 || android.os.Build.VERSION.SDK_INT < 17
                || m.isAnnotationPresent(android.webkit.JavascriptInterface.class);
    }

    Bundle callJava(Bundle b) throws Exception {
        Object o;
        synchronized (javaObjects) {
            o = javaObjects.get(b.getString("name"));
        }
        JSONArray args = new JSONArray(b.getString("args"));
        Bundle r = new Bundle();
        if (o != null) {
            for (Method m : o.getClass().getMethods()) {
                Class<?>[] types = m.getParameterTypes();
                if (!m.getName().equals(b.getString("method")) || types.length != args.length() || !callable(m)) {
                    continue;
                }
                Object[] values = new Object[types.length];
                for (int i = 0; i < values.length; i++) {
                    values[i] = toJava(args.opt(i), types[i]);
                }
                try {
                    m.setAccessible(true);
                    Object result = m.invoke(o, values);
                    r.putString("result", result == null ? "null" : result instanceof Number || result instanceof Boolean
                            ? result.toString() : JSONObject.quote(result.toString()));
                } catch (InvocationTargetException e) {
                    Log.w(Factory.TAG, "the app's method " + m.getName() + " threw", e.getCause());
                    r.putString("error", "Java exception was raised during method invocation");
                }
                return r;
            }
        }
        r.putString("error", "Method not found");
        return r;
    }

    private static Object toJava(Object v, Class<?> type) {
        boolean none = v == null || v == JSONObject.NULL;
        if (type == String.class || type == CharSequence.class || type == Object.class) {
            return none ? null : v.toString();
        }
        if (type == boolean.class || type == Boolean.class) {
            return !none && (v instanceof Boolean ? (Boolean) v : false);
        }
        Number n = v instanceof Number ? (Number) v : 0;
        if (type == int.class || type == Integer.class) {
            return n.intValue();
        } else if (type == long.class || type == Long.class) {
            return n.longValue();
        } else if (type == double.class || type == Double.class) {
            return n.doubleValue();
        } else if (type == float.class || type == Float.class) {
            return n.floatValue();
        } else if (type == short.class) {
            return n.shortValue();
        } else if (type == byte.class) {
            return n.byteValue();
        } else if (type == char.class) {
            return (char) n.intValue();
        }
        return null;
    }

    /** The app's own files, which the engine may not read itself: file:///android_asset/..., file:///android_res/..., others. */
    Bundle openFile(String path) throws Exception {
        Bundle r = new Bundle();
        Context c = view.getContext();
        WebResourceResponse given = own("file://" + path);
        if (given != null) {
            if (given.getData() != null) {
                r.putParcelable("fd", pipe(given.getData()));
            }
            return r;
        }
        if (!path.startsWith("/android_asset/") && !path.startsWith("/android_res/")) {
            if (settings.getAllowFileAccess()) {
                r.putParcelable("fd", ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY));
            }
            return r;
        }
        final InputStream in;
        if (path.startsWith("/android_asset/")) {
            in = c.getAssets().open(path.substring(15));
        } else {
            String[] p = path.substring(13).split("/", 2);
            int dot = p[1].indexOf('.');
            int res = c.getResources().getIdentifier(dot < 0 ? p[1] : p[1].substring(0, dot), p[0].split("-")[0], c.getPackageName());
            in = c.getResources().openRawResource(res);
        }
        r.putParcelable("fd", pipe(in));
        return r;
    }

    static ParcelFileDescriptor pipe(final InputStream in) throws IOException {
        final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        new Thread("ple-webview-file") {
            @Override
            public void run() {
                FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
                try {
                    byte[] buffer = new byte[16384];
                    for (int n; (n = in.read(buffer)) > 0;) {
                        out.write(buffer, 0, n);
                    }
                } catch (IOException e) {
                    Log.d(Factory.TAG, "file not sent: " + e);
                } finally {
                    try {
                        out.close();
                        in.close();
                    } catch (IOException e) {
                        Log.d(Factory.TAG, "close: " + e);
                    }
                }
            }
        }.start();
        return pipe[0];
    }

    // ---- WebViewProvider: pages --------------------------------------------------------------------------------

    public void init(Map<String, Object> javaScriptInterfaces, boolean privateBrowsing) {
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setClickable(true);
        view.setLongClickable(true);
        view.setWillNotDraw(false);
        if (javaScriptInterfaces != null) {
            for (Map.Entry<String, Object> e : javaScriptInterfaces.entrySet()) {
                addJavascriptInterface(e.getValue(), e.getKey());
            }
        }
    }

    public void loadUrl(String address) {
        loadUrl(address, null);
    }

    public void loadUrl(String address, Map<String, String> headers) {
        if (address == null) {
            return;
        }
        if (address.regionMatches(true, 0, "javascript:", 0, 11)) {
            evaluateJavaScript(android.net.Uri.decode(address.substring(11)), null);
            return;
        }
        Bundle b = b();
        b.putString("url", address);
        if (headers != null) {
            Bundle h = new Bundle();
            for (Map.Entry<String, String> e : headers.entrySet()) {
                h.putString(e.getKey(), e.getValue());
            }
            b.putBundle("headers", h);
        }
        load("load", b, address);
    }

    private void load(final String op, final Bundle b, String address) {
        url = address;
        lastLoad = b;
        lastLoadOp = op;
        post(op, b);
    }

    public void postUrl(String address, byte[] data) {
        Bundle b = b();
        b.putString("url", address);
        b.putByteArray("data", data);
        load("postUrl", b, address);
    }

    public void loadData(String data, String mime, String encoding) {
        boolean base64 = "base64".equals(encoding);
        loadData(null, base64 ? data : android.net.Uri.decode(data == null ? "" : data.replace("+", "%2B")), mime, base64, null);
    }

    public void loadDataWithBaseURL(String base, String data, String mime, String encoding, String historyUrl) {
        loadData(base, data, mime, false, historyUrl);
    }

    private void loadData(String base, String data, String mime, boolean base64, String historyUrl) {
        Bundle b = b();
        byte[] bytes;
        try {
            bytes = base64 ? android.util.Base64.decode(data, 0) : (data == null ? "" : data).getBytes("UTF-8");
        } catch (Exception e) {
            bytes = new byte[0];
        }
        String shown = historyUrl != null ? historyUrl : base != null ? base : "about:blank";
        b.putString("base", base);
        b.putString("type", mime == null ? "text/html" : mime);
        b.putBoolean("text", !base64);
        b.putString("shown", shown);
        // A message may not be larger than about 1 MB, so the text goes through a pipe.
        b.putParcelable("fd", pipe(bytes));
        load("data", b, shown);
        lastLoad = null; // The pipe is read once.
    }

    private static ParcelFileDescriptor pipe(final byte[] bytes) {
        try {
            final ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe();
            new Thread("ple-webview-data") {
                @Override
                public void run() {
                    try {
                        FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(p[1]);
                        out.write(bytes);
                        out.close();
                    } catch (IOException e) {
                        Log.d(Factory.TAG, "data not sent: " + e);
                    }
                }
            }.start();
            return p[0];
        } catch (IOException e) {
            return null;
        }
    }

    public void evaluateJavaScript(String code, ValueCallback<String> done) {
        final Bundle b = b();
        b.putString("code", code);
        b.putInt("script", ++lastScript);
        if (done != null) {
            scripts.put(lastScript, done);
        }
        post("script", b);
    }

    public void stopLoading() {
        post("stopLoading");
    }

    public void reload() {
        post("reload");
    }

    public boolean canGoBack() {
        return back;
    }

    public boolean canGoForward() {
        return forward;
    }

    public boolean canGoBackOrForward(int steps) {
        int to = historyIndex + steps;
        return steps == 0 || steps == -1 && back || steps == 1 && forward || to >= 0 && to < history.length();
    }

    public void goBack() {
        post("back");
    }

    public void goForward() {
        post("forward");
    }

    public void goBackOrForward(int steps) {
        if (canGoBackOrForward(steps)) {
            Bundle b = b();
            b.putInt("index", historyIndex + steps);
            post("go", b);
        }
    }

    public void clearHistory() {
        back = false;
        forward = false;
        post("clearHistory");
    }

    public void clearCache(boolean files) {
        post("clearCache");
    }

    public String getUrl() {
        return url;
    }

    public String getOriginalUrl() {
        return originalUrl;
    }

    public String getTitle() {
        return title == null && url != null ? url : title;
    }

    public int getProgress() {
        return progress;
    }

    public int getContentHeight() {
        return (int) (contentHeight / density());
    }

    public int getContentWidth() {
        return (int) (view.getWidth() / density());
    }

    public float getScale() {
        return density();
    }

    private float density() {
        return view.getResources().getDisplayMetrics().density;
    }

    public Bitmap getFavicon() {
        return null;
    }

    public SslCertificate getCertificate() {
        return certificate;
    }

    public void setHttpAuthUsernamePassword(String host, String realm, String name, String password) {
        passwords.put(host + "\n" + realm, new String[] {name, password});
    }

    public String[] getHttpAuthUsernamePassword(String host, String realm) {
        return passwords.get(host + "\n" + realm);
    }

    /** What is on the screen now, null when nothing is. */
    private Bitmap picture() {
        return screen instanceof TextureView && surface != null ? ((TextureView) screen).getBitmap() : null;
    }

    /** Only the part on the screen: Gecko draws no more than that. */
    public Picture capturePicture() {
        Picture p = new Picture();
        Bitmap b = picture();
        if (b != null) {
            p.beginRecording(b.getWidth(), b.getHeight()).drawBitmap(b, 0, 0, null);
            p.endRecording();
        }
        return p;
    }

    public WebBackForwardList copyBackForwardList() {
        return History.list(history, historyIndex, url, title);
    }

    public WebBackForwardList saveState(Bundle out) {
        if (out != null && url != null) {
            out.putString("net.ple.gecko.url", url);
        }
        return copyBackForwardList();
    }

    public WebBackForwardList restoreState(Bundle in) {
        String u = in == null ? null : in.getString("net.ple.gecko.url");
        if (u == null) {
            return null;
        }
        loadUrl(u);
        return copyBackForwardList();
    }

    public WebView.HitTestResult getHitTestResult() {
        return Access.hit(hit[0], hitExtra);
    }

    public WebSettings getSettings() {
        return settings;
    }

    public void setWebViewClient(WebViewClient c) {
        clientSet = c != null;
        client = c == null ? new WebViewClient() : c;
        sendSettings();
    }

    public void setWebChromeClient(WebChromeClient c) {
        chrome = c;
        sendSettings();
    }

    public void setDownloadListener(DownloadListener l) {
        downloads = l;
    }

    public void setFindListener(WebView.FindListener l) {
        find = l;
    }

    public void findAllAsync(String text) {
        find(text, true);
    }

    public int findAll(String text) {
        find(text, true);
        return 0;
    }

    public void findNext(boolean down) {
        find(null, down);
    }

    public void clearMatches() {
        find("", true);
    }

    private void find(String text, boolean down) {
        Bundle b = b();
        b.putString("text", text);
        b.putBoolean("down", down);
        post("find", b);
    }

    public boolean pageDown(boolean end) {
        scrollBy(0, end ? 1 << 24 : view.getHeight() * 9 / 10);
        return true;
    }

    public boolean pageUp(boolean top) {
        scrollBy(0, top ? -(1 << 24) : -view.getHeight() * 9 / 10);
        return true;
    }

    public void flingScroll(int x, int y) {
        scrollBy(x / 4, y / 4);
    }

    private void scrollBy(int x, int y) {
        Bundle b = b();
        b.putInt("x", x);
        b.putInt("y", y);
        post("scrollBy", b);
    }

    public boolean zoomIn() {
        return false;
    }

    public void documentHasImages(Message response) {
        response.arg1 = 1;
        response.sendToTarget();
    }

    public void onPause() {
        paused = true;
        sendActive();
    }

    public void onResume() {
        paused = false;
        sendActive();
    }

    public boolean isPaused() {
        return paused;
    }

    public void destroy() {
        if (destroyed) {
            return;
        }
        post("closeView");
        destroyed = true;
        engine.remove(id);
        scripts.clear();
    }

    private void sendActive() {
        Bundle b = b();
        b.putBoolean("active", !paused && (full != null || view.getWindowVisibility() == View.VISIBLE && view.isShown()));
        post("active", b);
    }

    public Object getViewDelegate() {
        return viewDelegate;
    }

    public Object getScrollDelegate() {
        return scrollDelegate;
    }

    // ---- drawing -----------------------------------------------------------------------------------------------

    /** When there is something to draw into, and when no longer. */
    private interface Drawn {
        void on(Surface s);

        void off();
    }

    private void addScreen() {
        if (screen != null) {
            return;
        }
        screen = screen(new Drawn() {
            @Override
            public void on(Surface s) {
                surface = s;
                sendSurface();
            }

            @Override
            public void off() {
                dropSurface();
            }
        });
        screen.setFocusable(false);
        view.addView(screen, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The window decides how: with hardware drawing the page is a texture, without it a surface behind a hole. */
    private View screen(final Drawn to) {
        Context c = view.getContext();
        if (view.isHardwareAccelerated()) {
            TextureView t = new TextureView(c);
            t.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
                    to.on(new Surface(texture));
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
                    sendSurface();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                    to.off();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                }
            });
            t.setOpaque(false);
            return t;
        } else {
            SurfaceView s = new SurfaceView(c);
            s.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                }

                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
                    to.on(holder.getSurface());
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {
                    to.off();
                }
            });
            return s;
        }
    }

    private void sendSurface() {
        Surface to = full != null ? fullSurface : surface;
        View shown = full != null ? full : view;
        int w = shown.getWidth();
        int h = shown.getHeight();
        if (to == null || w <= 0 || h <= 0) {
            return;
        }
        Bundle b = b();
        b.putParcelable("surface", to);
        b.putInt("w", w);
        b.putInt("h", h);
        int[] at = new int[2];
        shown.getLocationOnScreen(at);
        b.putInt("seq", ++surfaceCount);
        b.putInt("left", at[0]);
        b.putInt("top", at[1]);
        post("surface", b);
    }

    /** Waits, because the engine may not draw into a surface that Android has already taken back. */
    private void dropSurface() {
        if (surface != null) {
            surface = null;
            if (fullSurface == null) {
                gone();
            }
        }
    }

    private void gone() {
        Bundle b = b();
        b.putInt("seq", ++surfaceCount); // A waiting call can overtake messages sent before it.
        engine.call("surfaceGone", b);
    }

    // ---- keyboard ----------------------------------------------------------------------------------------------

    private void keyboard(Bundle b) {
        InputMethodManager imm = (InputMethodManager) view.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        String what = b.getString("what");
        if ("restart".equals(what)) {
            imm.restartInput(view);
        } else if ("show".equals(what)) {
            view.requestFocus();
            imm.showSoftInput(view, 0);
        } else if ("hide".equals(what)) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        } else if ("selection".equals(what)) {
            imm.updateSelection(view, b.getInt("start"), b.getInt("end"), b.getInt("cStart"), b.getInt("cEnd"));
        }
    }

    Bundle ime(String op, Bundle b) {
        b.putInt("v", id);
        b.putString("ime", op);
        return engine.call("ime", b);
    }

    // ---- WebViewProvider.ScrollDelegate ------------------------------------------------------------------------

    /** Scroll bars. */
    public final class ScrollPart {
        public int computeVerticalScrollRange() {
            return Math.max(pageHeight, view.getHeight());
        }

        public int computeVerticalScrollOffset() {
            return view.getScrollY();
        }

        public int computeVerticalScrollExtent() {
            return view.getHeight();
        }

        public int computeHorizontalScrollRange() {
            return view.getWidth();
        }

        public int computeHorizontalScrollOffset() {
            return view.getScrollX();
        }
    }

    // ---- WebViewProvider.ViewDelegate --------------------------------------------------------------------------

    /** What the WebView passes on as a view. */
    public final class ViewPart {
        public void onAttachedToWindow() {
            // The first layout comes later; only now is it known how the window draws.
            addScreen();
            sendActive();
        }

        public void onDetachedFromWindow() {
            dropSurface();
            sendActive();
        }

        public void onMeasure(int w, int h) {
            int width = View.MeasureSpec.getSize(w);
            int height = View.MeasureSpec.getSize(h);
            if (View.MeasureSpec.getMode(h) != View.MeasureSpec.EXACTLY) {
                int wanted = Math.max(contentHeight, 1);
                height = View.MeasureSpec.getMode(h) == View.MeasureSpec.AT_MOST ? Math.min(wanted, height) : wanted;
            }
            access.setMeasuredDimension(width, height);
            if (screen != null) {
                screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            }
        }

        public void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (screen != null) {
                engine.main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (screen != null && surface != null) {
                            sendSurface();
                        }
                    }
                });
            }
        }

        public void onConfigurationChanged(Configuration c) {
        }

        public void onScrollChanged(int l, int t, int oldL, int oldT) {
            if (!fromEngine) {
                if (screen != null) {
                    screen.setTranslationX(l);
                    screen.setTranslationY(t);
                }
                Bundle b = b();
                b.putInt("x", l);
                b.putInt("y", t);
                post("scrollTo", b);
            }
        }

        public void onVisibilityChanged(View changed, int visibility) {
            sendActive();
        }

        public void onWindowVisibilityChanged(int visibility) {
            sendActive();
        }

        public void onWindowFocusChanged(boolean has) {
            focus(has && view.hasFocus());
        }

        public void onFocusChanged(boolean focused, int direction, Rect from) {
            focus(focused && view.hasWindowFocus());
        }

        private void focus(boolean on) {
            Bundle b = b();
            b.putBoolean("on", on);
            post("focus", b);
        }

        public boolean requestFocus(int direction, Rect from) {
            return access.requestFocus(direction, from);
        }

        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && !view.hasFocus()) {
                view.requestFocus();
            }
            Bundle b = b();
            b.putParcelable("event", MotionEvent.obtain(e));
            post("touch", b);
            return true;
        }

        public boolean onGenericMotionEvent(MotionEvent e) {
            Bundle b = b();
            b.putParcelable("event", MotionEvent.obtain(e));
            post("motion", b);
            return true;
        }

        public boolean onHoverEvent(MotionEvent e) {
            return onGenericMotionEvent(e);
        }

        public boolean dispatchKeyEvent(KeyEvent e) {
            passKey = client.shouldOverrideKeyEvent(view, e); // The page does not get it then.
            try {
                return access.dispatchKeyEvent(e);
            } finally {
                passKey = false;
            }
        }

        /** Gecko draws into a view of its own. That one cannot draw into a picture, for which apps call draw() themselves. */
        public void onDraw(Canvas canvas) {
            if (!canvas.isHardwareAccelerated()) {
                Bitmap b = picture();
                if (b != null) {
                    canvas.drawBitmap(b, view.getScrollX(), view.getScrollY(), null);
                }
            }
        }

        public boolean onKeyDown(int code, KeyEvent e) {
            return key(e);
        }

        public boolean onKeyUp(int code, KeyEvent e) {
            return key(e);
        }

        private boolean key(KeyEvent e) {
            int c = e.getKeyCode();
            if (passKey || c == KeyEvent.KEYCODE_BACK || c == KeyEvent.KEYCODE_MENU || c == KeyEvent.KEYCODE_HOME || e.isSystem()) {
                return false;
            }
            Bundle b = b();
            b.putParcelable("event", e);
            post("key", b);
            return true;
        }

        public InputConnection onCreateInputConnection(EditorInfo info) {
            return RemoteInput.create(GeckoProvider.this, info);
        }

        public boolean performLongClick() {
            return access.performLongClick();
        }

        public boolean setFrame(int l, int t, int r, int b) {
            return access.setFrame(l, t, r, b);
        }

        public void setLayoutParams(ViewGroup.LayoutParams p) {
            access.setLayoutParams(p);
        }

        public void setBackgroundColor(int color) {
            Bundle b = b();
            b.putInt("color", color);
            post("background", b);
        }

        public boolean shouldDelayChildPressedState() {
            return true;
        }

        public void onOverScrolled(int x, int y, boolean cx, boolean cy) {
            access.scrollTo(x, y);
        }

        public void setScrollBarStyle(int style) {
        }
    }
}
