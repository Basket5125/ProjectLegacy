package net.ple.webviewtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** Goes through its steps one after the other. An address given with "am start -d" is only shown. */
public final class MainActivity extends Activity {
    private final Handler handler = new Handler();
    private WebView web;
    private int step;
    private String base;
    private volatile String lastRequest = "";
    private String closed;
    private int failed;

    public static final class App {
        @JavascriptInterface
        public int add(int a, int b) {
            return a + b;
        }

        @JavascriptInterface
        public String hello(String s) {
            return "hello " + s;
        }
    }

    private void check(String name, Object got, Object wanted) {
        boolean ok = String.valueOf(wanted).equals(String.valueOf(got));
        failed += ok ? 0 : 1;
        Log.i("PLE-TEST", (ok ? "ok    " : "FAIL  ") + name + (ok ? "" : ": " + got + " instead of " + wanted));
    }

    private void js(final String code, final String wanted, final Runnable next) {
        final boolean[] came = {false};
        web.evaluateJavascript(code, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                came[0] = true;
                check(code, v, wanted);
                if (next != null) {
                    next.run();
                }
            }
        });
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!came[0]) {
                    check(code, "no answer", wanted);
                }
            }
        }, 8000);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Only this window, so that a locked phone can be used for the test too.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        String url = getIntent().getDataString();
        if (url != null) {
            web.setWebViewClient(new WebViewClient());
            web.setWebChromeClient(new WebChromeClient());
            web.getSettings().setDomStorageEnabled(true);
            web.loadUrl(url);
            return;
        }
        serve();
        CookieManager.getInstance().removeAllCookie();
        check("no cookies", CookieManager.getInstance().hasCookies(), false);
        web.addJavascriptInterface(new App(), "App");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView v, String u, String m, JsResult r) {
                check("alert", m, "hey");
                r.confirm();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView v, String u, String m, String d, JsPromptResult r) {
                check("prompt", m + d, "namex");
                r.confirm("answer");
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String u, String m, JsResult r) {
                r.cancel();
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String u) {
                check("shouldOverrideUrlLoading", u, "http://example.com/next");
                step(3);
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                Log.i("PLE-TEST", "finished " + step + " " + u);
                finished(u);
            }

            @Override
            public void onReceivedError(WebView v, int code, String text, String u) {
                check("error", code + " " + u, "-6 " + closed);
                check("failures", failed, 0);
                Log.i("PLE-TEST", "done");
            }
        });
        step(1);
    }

    private void step(int n) {
        step = n;
        if (n == 1) {
            web.loadUrl("file:///android_asset/page.html");
        } else if (n == 2) {
            js("document.getElementById('link').click()", "null", null);
        } else if (n == 3) {
            web.loadDataWithBaseURL("file:///android_asset/", "<title>Data</title><p id=p>ąę</p><script src=sub/script.js></script>",
                    "text/html", "utf-8", null);
        } else if (n == 4) {
            CookieManager.getInstance().setCookie(base, "mine=1; path=/");
            check("getCookie before", CookieManager.getInstance().getCookie(base), "mine=1");
            web.loadUrl(base + "/first");
        } else if (n == 5) {
            web.loadUrl(base + "/second");
        } else if (n == 6) {
            web.goBack();
        } else if (n == 7) {
            web.loadData("<title>Plain</title>100%25", "text/html", null);
        } else if (n == 8) {
            web.loadUrl(closed);
        }
    }

    private void next(final int n) {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                step(n);
            }
        }, 700);
    }

    private void finished(String u) {
        if (step == 1) {
            check("address", web.getUrl(), "file:///android_asset/page.html");
            check("title", web.getTitle(), "Asset page");
            js("fromScript", "42", null);
            js("sum", "5", null);
            js("text", "\"hello \\u0105\\\"x\"", null);
            js("getComputedStyle(document.getElementById('h')).color", "\"rgb(1, 2, 3)\"", null);
            js("innerWidth === Math.round(screen.width)", "true", null);
            js("confirm('no') + prompt('name', 'x')", "\"falseanswer\"", null);
            js("alert('hey'); 7", "7", new Runnable() {
                @Override
                public void run() {
                    check("height", web.getContentHeight() > 3000, true);
                    web.scrollTo(0, 500);
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            check("scrolled", web.getScrollY(), 500);
                            js("window.pageYOffset > 100", "true", new Runnable() {
                                @Override
                                public void run() {
                                    step(2);
                                }
                            });
                        }
                    }, 700);
                }
            });
        } else if (step == 3) {
            js("document.getElementById('p').textContent + fromScript", "\"\\u0105\\u011942\"", null);
            js("App.add(1, 1)", "2", null);
            next(4);
        } else if (step == 4 && u.endsWith("/first")) {
            check("cookie sent", lastRequest.contains("mine=1"), true);
            String c = CookieManager.getInstance().getCookie(base);
            check("site's cookie", c != null && c.contains("site=2") && c.contains("mine=1"), true);
            next(5);
        } else if (step == 5) {
            check("both cookies sent", lastRequest.contains("mine=1") && lastRequest.contains("site=2"), true);
            check("canGoBack", web.canGoBack(), true);
            next(6);
        } else if (step == 6) {
            check("back", web.getUrl(), base + "/first");
            check("canGoForward", web.canGoForward(), true);
            next(7);
        } else if (step == 7) {
            js("document.title + document.body.textContent", "\"Plain100%\"", null);
            next(8);
        }
    }

    private void answer(Socket s) throws Exception {
        InputStream in = s.getInputStream();
        byte[] b = new byte[8192];
        int n = in.read(b);
        String request = n < 0 ? "" : new String(b, 0, n, "UTF-8");
        if (n > 0 && !request.contains("favicon")) {
            lastRequest = request;
            Log.i("PLE-TEST", "request " + request.replaceAll("(?s)(\\S+ \\S+).*?(\nCookie: [^\r]*)?\r\n\r\n.*", "$1$2").split("\nUser")[0] + (request.contains("Cookie:") ? request.replaceAll("(?s).*(Cookie: [^\r]*).*", " $1") : " no cookie"));
        }
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nSet-Cookie: site=2; HttpOnly\r\n"
                + "Connection: close\r\n\r\n<title>Site</title>page").getBytes("UTF-8"));
        out.close();
        s.close();
    }

    /** A site for the cookies. */
    private void serve() {
        try {
            final ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            ServerSocket other = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            closed = "http://127.0.0.1:" + other.getLocalPort() + "/"; // Nobody answers there.
            other.close();
            base = "http://127.0.0.1:" + server.getLocalPort();
            new Thread() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            final Socket s = server.accept();
                            new Thread() { // Browsers also open connections that they do not use yet.
                                @Override
                                public void run() {
                                    try {
                                        answer(s);
                                    } catch (Exception e) {
                                        Log.w("PLE-TEST", e);
                                    }
                                }
                            }.start();
                        } catch (Exception e) {
                            Log.w("PLE-TEST", e);
                        }
                    }
                }
            }.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
