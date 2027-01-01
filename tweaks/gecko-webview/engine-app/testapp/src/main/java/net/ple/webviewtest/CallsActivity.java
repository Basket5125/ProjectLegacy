package net.ple.webviewtest;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.JsResult;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The calls that go from the page to the app, and the rarer ones the other way. */
public final class CallsActivity extends Activity {
    private final Handler handler = new Handler();
    private FrameLayout frame;
    private WebView web;
    private WebView child;
    private String base;
    private volatile String finished = "";
    private volatile String console = "";
    private volatile String resources = "";
    private volatile String requests = "";
    private volatile String asked = "";
    private volatile boolean accept;
    private volatile boolean deny;
    private volatile View full;
    private volatile WebChromeClient.CustomViewCallback fullCallback;
    private int failed;
    private volatile ValueCallback<String> back;

    public final class Back {
        @android.webkit.JavascriptInterface
        public void got(String v) {
            back.onReceiveValue(v);
        }
    }


    private void check(String name, Object got, Object wanted) {
        boolean ok = String.valueOf(wanted).equals(String.valueOf(got));
        failed += ok ? 0 : 1;
        Log.i("PLE-TEST", (ok ? "ok    " : "FAIL  ") + name + (ok ? "" : ": " + got + " instead of " + wanted));
    }

    private <T> T ui(final Callable<T> c) throws Exception {
        final Object[] r = new Object[1];
        final CountDownLatch l = new CountDownLatch(1);
        handler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    r[0] = c.call();
                } catch (Exception e) {
                    Log.w("PLE-TEST", e);
                }
                l.countDown();
            }
        });
        l.await(10, TimeUnit.SECONDS);
        @SuppressWarnings("unchecked")
        T t = (T) r[0];
        return t;
    }

    private String js(final WebView w, final String code) throws Exception {
        final String[] r = {"no answer"};
        final CountDownLatch l = new CountDownLatch(1);
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (android.os.Build.VERSION.SDK_INT < 19) { // No evaluateJavascript yet.
                    back = new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String v) {
                            StringBuilder ascii = new StringBuilder();
                            for (char c : String.valueOf(v).toCharArray()) {
                                ascii.append(c < 128 ? String.valueOf(c) : String.format("\\u%04x", (int) c));
                            }
                            r[0] = ascii.toString();
                            l.countDown();
                        }
                    };
                    w.loadUrl("javascript:Back.got(JSON.stringify(eval(" + org.json.JSONObject.quote(code) + ")))");
                    return;
                }
                w.evaluateJavascript(code, new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        r[0] = v;
                        l.countDown();
                    }
                });
            }
        });
        l.await(8, TimeUnit.SECONDS);
        return r[0];
    }

    private String js(String code) throws Exception {
        return js(web, code);
    }

    private boolean until(Callable<Boolean> c) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (c.call()) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }

    private boolean untilJs(final String code, final String wanted) throws Exception {
        return until(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                return wanted.equalsIgnoreCase(js(code));
            }
        });
    }

    private void load(final String u) throws Exception {
        finished = "";
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.loadUrl(u);
                return null;
            }
        });
        wait(u);
    }

    private void wait(final String u) throws Exception {
        boolean ok = until(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return finished.equals(u);
            }
        });
        if (!ok) {
            check("finished", finished, u);
        }
    }

    /** A finger on the element, in the view that shows the page now. */
    private void tap(final View v, String id) throws Exception {
        Thread.sleep(1000); // "Finished" comes before the page is on the screen.
        String at = js("(r => Math.round((r.left + r.width / 2) * devicePixelRatio) + ' ' + Math.round((r.top + r.height / 2) "
                + "* devicePixelRatio))(document.getElementById('" + id + "').getBoundingClientRect())").replace("\"", "");
        final float x = Float.parseFloat(at.split(" ")[0]);
        final float y = Float.parseFloat(at.split(" ")[1]);
        final long t = SystemClock.uptimeMillis();
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
                return null;
            }
        });
        Thread.sleep(60);
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                v.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0));
                return null;
            }
        });
    }

    private final class Client extends WebViewClient {
        @Override
        public void onPageFinished(WebView v, String u) {
            Log.i("PLE-TEST", "finished " + u);
            if (v == web) {
                finished = u;
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, String u) {
            asked = u;
            return deny;
        }

        @Override
        public void onLoadResource(WebView v, String u) {
            resources += u + "\n";
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, String u) {
            try {
                if (u.endsWith("/own.js")) {
                    return new WebResourceResponse("text/javascript", "utf-8", stream("window.own = 'from the app \u0105'"));
                } else if (u.endsWith("/own.html")) {
                    return new WebResourceResponse("text/html", "utf-8",
                            stream("<!DOCTYPE html><title>Own \u0105</title><p id=p>x</p><script src=own.js></script>"));
                }
            } catch (Exception e) {
                Log.w("PLE-TEST", e);
            }
            return null;
        }

        @Override
        public void onReceivedHttpAuthRequest(WebView v, HttpAuthHandler h, String host, String realm) {
            asked = host + "|" + realm + "|" + h.useHttpAuthUsernamePassword();
            h.proceed("me", "pass w");
        }

        @Override
        public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
            asked = e.getPrimaryError() + "|" + (e.getCertificate() != null) + "|" + e.getUrl();
            if (accept) {
                h.proceed();
            } else {
                h.cancel();
            }
        }

        @Override
        public void onReceivedError(WebView v, int code, String text, String u) {
            Log.i("PLE-TEST", "error " + code + " " + u);
        }

        @Override
        public boolean shouldOverrideKeyEvent(WebView v, KeyEvent e) {
            return e.getKeyCode() == KeyEvent.KEYCODE_A;
        }
    }

    private static InputStream stream(String s) throws Exception {
        return new ByteArrayInputStream(s.getBytes("UTF-8"));
    }

    public final class Chrome extends WebChromeClient {
        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            console += m.messageLevel() + " " + m.message() + " " + m.sourceId() + ":" + m.lineNumber() + "\n";
            return true;
        }

        @Override
        public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message m) {
            child = new WebView(CallsActivity.this);
            child.getSettings().setJavaScriptEnabled(true);
            child.addJavascriptInterface(new Back(), "Back");
            child.setWebViewClient(new Client());
            child.setWebChromeClient(new WebChromeClient());
            frame.addView(child, new FrameLayout.LayoutParams(200, 200));
            ((WebView.WebViewTransport) m.obj).setWebView(child);
            m.sendToTarget();
            return true;
        }

        public void openFileChooser(ValueCallback<Uri> done, String types, String capture) {
            asked = types;
            try {
                File f = new File(getCacheDir(), "za\u017c\u00f3\u0142\u0107.txt");
                FileOutputStream out = new FileOutputStream(f);
                out.write("file body".getBytes("UTF-8"));
                out.close();
                done.onReceiveValue(Uri.fromFile(f));
            } catch (Exception e) {
                Log.w("PLE-TEST", e);
            }
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback c) {
            asked = origin;
            c.invoke(origin, false, false);
        }

        @Override
        public void onShowCustomView(View v, CustomViewCallback c) {
            full = v;
            fullCallback = c;
            addContentView(v, new ViewGroup.LayoutParams(-1, -1));
        }

        @Override
        public void onHideCustomView() {
            ((ViewGroup) full.getParent()).removeView(full);
            full = null;
        }

        @Override
        public boolean onJsBeforeUnload(WebView v, String u, String m, JsResult r) {
            asked = "unload";
            r.confirm();
            return true;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.addJavascriptInterface(new Back(), "Back");
        frame = new FrameLayout(this);
        frame.addView(web);
        setContentView(frame);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setSupportMultipleWindows(true);
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        new Thread("test") {
            @Override
            public void run() {
                try {
                    serve();
                    String only = getIntent().getStringExtra("only");
                    for (java.lang.reflect.Method m : CallsActivity.class.getDeclaredMethods()) {
                        if (m.getName().startsWith("test") && (only == null || m.getName().equals("test" + only))) {
                            Log.i("PLE-TEST", "-- " + m.getName());
                            try {
                                m.invoke(CallsActivity.this);
                            } catch (Exception e) {
                                failed++;
                                Log.w("PLE-TEST", "FAIL  " + m.getName(), e);
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.w("PLE-TEST", e);
                }
                check("failures", failed, 0);
                Log.i("PLE-TEST", "done");
            }
        }.start();
    }

    void testConsole() throws Exception {
        console = "";
        load(base + "/console");
        Thread.sleep(500);
        check("console.log", console.contains("LOG one 2 " + base + "/console:2"), true);
        check("console.error", console.contains("ERROR bad "), true);
        check("uncaught", console.contains("Uncaught"), true);
        if (failed > 0) {
            Log.i("PLE-TEST", console);
        }
    }

    void testIntercept() throws Exception {
        resources = "";
        load(base + "/intercept");
        check("own script", js("own"), "\"from the app \\u0105\"");
        check("onLoadResource", resources.contains(base + "/own.js"), true);
        load(base + "/own.html");
        check("own page", js("document.title + own"), "\"Own \\u0105from the app \\u0105\"");
        check("its address", ui(new Callable<String>() {
            @Override
            public String call() {
                return web.getUrl();
            }
        }), base + "/own.html");
    }

    void testRedirect() throws Exception {
        asked = "";
        finished = "";
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.loadUrl(base + "/redirect");
                return null;
            }
        });
        wait(base + "/console");
        check("redirect asked", asked, base + "/console");
        asked = "";
        deny = true;
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.loadUrl(base + "/redirect");
                return null;
            }
        });
        Thread.sleep(1500);
        deny = false;
        check("redirect asked again", asked, base + "/console");
        load(base + "/page");
    }

    void testPost() throws Exception {
        finished = "";
        ui(new Callable<Void>() {
            @Override
            public Void call() throws Exception {
                web.postUrl(base + "/post", "a=1%202&b=%C4%85&submit=x".getBytes("UTF-8"));
                return null;
            }
        });
        wait(base + "/post");
        check("posted", js("document.body.textContent"), "\"POST a=1+2&b=%C4%85&submit=x\"");
    }

    void testAuth() throws Exception {
        asked = "";
        load(base + "/auth");
        check("auth asked", asked, "127.0.0.1|The realm|true");
        check("auth", js("document.body.textContent"), "\"Basic bWU6cGFzcyB3\"");
    }

    void testWindow() throws Exception {
        load(base + "/page");
        tap(web, "window");
        check("window", until(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                return child != null && "\"/child\"".equals(js(child, "location.pathname"));
            }
        }), true);
        check("opener", child == null ? null : js(child, "opener !== null"), "true");
        check("old page stays", js("location.pathname"), "\"/page\"");
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                if (child != null) {
                    frame.removeView(child);
                    child.destroy();
                }
                return null;
            }
        });
    }

    void testFile() throws Exception {
        load(base + "/page");
        tap(web, "file");
        check("file", untilJs("window.chosen", "\"za\\u017c\\u00f3\\u0142\\u0107.txt file body\""), true);
        Log.i("PLE-TEST", "chosen " + js("window.chosen") + " " + js("file.files.length"));
        check("types", asked, "text/plain");
    }

    void testPlace() throws Exception {
        load(base + "/page");
        asked = "";
        js("navigator.geolocation.getCurrentPosition(() => window.place = 'yes', e => window.place = e.code); 1");
        check("place refused", untilJs("window.place", "1"), true);
        Log.i("PLE-TEST", "asked for the place: " + asked);
    }

    void testZoom() throws Exception {
        load(base + "/page");
        final String size = "getComputedStyle(document.getElementById('p')).fontSize";
        check("size", js(size), "\"20px\"");
        zoom(150);
        check("bigger", untilJs(size, "\"30px\""), true);
        check("later text", js("(e => {e.id = 'late'; e.textContent = 'x'; document.getElementById('p').append(e)})"
                + "(document.createElement('b')); 1"), "1");
        check("later size", untilJs("getComputedStyle(document.getElementById('late')).fontSize", "\"30px\""), true);
        zoom(100);
        check("back", untilJs(size, "\"20px\""), true);
    }

    private void zoom(final int n) throws Exception {
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.getSettings().setTextZoom(n);
                return null;
            }
        });
    }

    private void images(final boolean on) throws Exception {
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.getSettings().setLoadsImagesAutomatically(on);
                return null;
            }
        });
    }

    void testImages() throws Exception {
        images(false);
        requests = "";
        load(base + "/page");
        Thread.sleep(300);
        check("no image", js("document.images[0].naturalWidth"), "0");
        check("not asked for", requests.contains("/image"), false);
        images(true);
        check("image", untilJs("document.images[0].naturalWidth", "1"), true);
    }

    void testFull() throws Exception {
        load(base + "/page");
        tap(web, "full");
        check("full screen", until(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return full != null && full.getWidth() > 0;
            }
        }), true);
        Thread.sleep(1500);
        check("the page knows", js("document.fullscreenElement !== null"), "true");
        js("document.getElementById('box').onclick = () => window.touched = 1; 1");
        if (full != null) {
            tap(full, "box");
            check("touch", untilJs("window.touched", "1"), true);
            Thread.sleep(getIntent().getIntExtra("hold", 0));
            fullCallback.onCustomViewHidden();
        }
        check("closed", until(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return full == null;
            }
        }), true);
        check("the page knows that", untilJs("document.fullscreenElement === null", "true"), true);
    }

    void testDraw() throws Exception {
        load(base + "/red");
        Thread.sleep(1000);
        int[] colors = ui(new Callable<int[]>() {
            @Override
            public int[] call() {
                Bitmap b = Bitmap.createBitmap(web.getWidth(), web.getHeight(), Bitmap.Config.ARGB_8888);
                web.draw(new Canvas(b));
                Bitmap p = Bitmap.createBitmap(web.getWidth(), web.getHeight(), Bitmap.Config.ARGB_8888);
                new Canvas(p).drawPicture(web.capturePicture());
                return new int[] {b.getPixel(50, 50), p.getPixel(50, 50)};
            }
        });
        check("draw", Integer.toHexString(colors[0]), "ffff0000");
        check("capturePicture", Integer.toHexString(colors[1]), "ffff0000");
    }

    void testKeys() throws Exception {
        load(base + "/page");
        Boolean used = ui(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A));
            }
        });
        check("key left to the app", used, false);
    }

    void testUnload() throws Exception {
        load(base + "/page");
        js("addEventListener('beforeunload', e => e.preventDefault()); 1");
        tap(web, "p"); // Without a touch no browser asks.
        Thread.sleep(700);
        asked = "";
        load(base + "/console");
        check("unload", asked, "unload");
    }

    void testSsl() throws Exception {
        asked = "";
        accept = false;
        final String u = "https://self-signed.badssl.com/";
        finished = "";
        ui(new Callable<Void>() {
            @Override
            public Void call() {
                web.loadUrl(u);
                return null;
            }
        });
        until(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return asked.length() > 0;
            }
        });
        Thread.sleep(1500);
        check("ssl asked", asked.endsWith("|true|" + u), true);
        Log.i("PLE-TEST", "ssl " + asked);
        check("refused", js("document.title").contains("badssl"), false);
        accept = true;
        load(u);
        check("accepted", js("document.title"), "\"self-signed.badssl.com\"");
        check("certificate", ui(new Callable<String>() {
            @Override
            public String call() {
                return web.getCertificate() == null ? "none" : web.getCertificate().getIssuedTo().getCName();
            }
        }), "*.badssl.com");
    }

    private void answer(Socket s) throws Exception {
        InputStream in = s.getInputStream();
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        String request = "";
        while (true) {
            int n = in.read(b);
            if (n < 0) {
                break;
            }
            all.write(b, 0, n);
            request = all.toString("UTF-8");
            int end = request.indexOf("\r\n\r\n");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(request);
            if (end >= 0 && (!m.find() || request.length() >= end + 4 + Integer.parseInt(m.group(1)))) {
                break;
            }
        }
        if (request.length() == 0) {
            s.close();
            return;
        }
        String path = request.split(" ")[1];
        requests += path + "\n";
        String status = "200 OK";
        String type = "text/html; charset=utf-8";
        String more = "";
        String body = "<!DOCTYPE html><title>x</title>";
        if (path.equals("/console")) {
            body += "<script>\nconsole.log('one', 2);\nconsole.error('bad');\nsetTimeout(() => nothing(), 0);</script>";
        } else if (path.equals("/intercept")) {
            body += "<script src=own.js></script>";
        } else if (path.equals("/post")) {
            body = request.split(" ")[0] + " " + request.substring(request.indexOf("\r\n\r\n") + 4).replace("&", "&amp;");
        } else if (path.equals("/auth")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)authorization: ([^\r]*)").matcher(request);
            if (m.find()) {
                body = m.group(1);
            } else {
                status = "401 Unauthorized";
                more = "WWW-Authenticate: Basic realm=\"The realm\"\r\n";
            }
        } else if (path.equals("/page")) {
            body += "<meta name=viewport content='width=device-width'><p id=p style='font-size:20px'>text</p><img src=/image>"
                    + "<p><a id=window href=/child target=_blank rel=opener>window</a>"
                    + "<p><input type=file id=file accept=text/plain>"
                    + "<p><button id=full onclick='box.requestFullscreen()'>full</button><div id=box style='background:#0a0'>box</div>"
                    + "<script>file.onchange = async () => window.chosen = file.files[0].name + ' ' + await file.files[0].text()</script>";
        } else if (path.equals("/redirect")) {
            status = "302 Found";
            more = "Location: /console\r\n";
        } else if (path.equals("/red")) {
            body += "<body style='background:#f00'>";
        } else if (path.equals("/image")) {
            type = "image/svg+xml";
            body = "<svg xmlns='http://www.w3.org/2000/svg' width='1' height='1'/>";
        }
        s.getOutputStream().write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\n" + more
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n" + body).getBytes("UTF-8"));
        s.getOutputStream().close();
        s.close();
    }

    private void serve() throws Exception {
        final ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        base = "http://127.0.0.1:" + server.getLocalPort();
        new Thread() {
            @Override
            public void run() {
                while (true) {
                    try {
                        final Socket s = server.accept();
                        new Thread() {
                            @Override
                            public void run() {
                                try {
                                    answer(s);
                                } catch (Exception e) {
                                    Log.w("PLE-TEST", "server: " + e);
                                }
                            }
                        }.start();
                    } catch (Exception e) {
                        Log.w("PLE-TEST", e);
                        return;
                    }
                }
            }
        }.start();
    }
}
