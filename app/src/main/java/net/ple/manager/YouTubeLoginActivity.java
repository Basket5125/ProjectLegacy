package net.ple.manager;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.CookieSyncManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.HashMap;
import java.util.Map;

import net.ple.engine.client.EngineClient;

/**
 * Signs in to YouTube the way a browser does, for tweaks that declare the {@code youtube_session} secret setting
 * (youtube-gdata): Google's own sign-in page in a WebView, then the youtube.com session cookies it leaves are handed
 * to the tweak as that setting. YouTube's servers refuse video streams to signed-out old clients
 * ({@code LOGIN_REQUIRED}), and the phone's Google account cannot mint a token for the 2014 apps, so this one-time
 * web sign-in is the way in. No password passes through PLE: the page is Google's, and only the session cookies are
 * read once the sign-in has finished. They are stored as a secret setting (masked in logs) and never logged.
 */
public class YouTubeLoginActivity extends Activity {

    static final String EXTRA_TWEAK = "tweak";
    static final String SETTING = "youtube_session";

    /** Google's light sign-in for YouTube, coming back to youtube.com so its session cookies get set. */
    private static final String SIGN_IN_URL = "https://accounts.google.com/ServiceLogin"
            + "?service=youtube&uilel=3&passive=true"
            + "&continue=https://m.youtube.com/ytscframe&app=m&next=%2F&flowName=WebLiteSignIn";

    /** The cookies a signed-in youtube.com request carries; everything else stays in the WebView. */
    private static final String[] COOKIES = {"SID", "HSID", "SSID", "APISID", "SAPISID",
            "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID",
            "SIDCC", "__Secure-1PSIDCC", "__Secure-3PSIDCC", "LOGIN_INFO"};

    private String tweakId;
    private boolean finishing;

    /** Named: older dexers fail on anonymous classes that capture. */
    private static final class Client extends WebViewClient {
        private final YouTubeLoginActivity activity;

        Client(YouTubeLoginActivity activity) {
            this.activity = activity;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            activity.checkCookies();
        }
    }

    private static final class Saved implements EngineClient.Result<String> {
        private final YouTubeLoginActivity activity;

        Saved(YouTubeLoginActivity activity) {
            this.activity = activity;
        }

        @Override
        public void ok(String value) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Ui.toast(activity, activity.getString(R.string.youtube_signed_in));
                    activity.setResult(RESULT_OK);
                    activity.finish();
                }
            });
        }

        @Override
        public void error(final String message) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Ui.toast(activity, message);
                    activity.finishing = false;
                }
            });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tweakId = getIntent().getStringExtra(EXTRA_TWEAK);
        if (tweakId == null) {
            finish();
            return;
        }
        setTitle(R.string.youtube_sign_in);
        CookieSyncManager.createInstance(this);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        // A clean start, so a previous account's cookies are not mixed into the new session.
        cookies.removeAllCookie();
        WebView web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSavePassword(false);
        web.setWebViewClient(new Client(this));
        setContentView(web);
        web.loadUrl(SIGN_IN_URL);
    }

    /** Once youtube.com holds a signed-in session, its cookies go to the tweak and the WebView's copy is dropped. */
    void checkCookies() {
        if (finishing) {
            return;
        }
        CookieSyncManager.getInstance().sync();
        CookieManager manager = CookieManager.getInstance();
        String session = filter(join(manager.getCookie("https://www.youtube.com"),
                manager.getCookie("https://m.youtube.com")));
        if (session == null) {
            return;
        }
        finishing = true;
        manager.removeAllCookie();
        Map<String, String> values = new HashMap<String, String>();
        values.put(SETTING, session);
        Clients.engine(this).setSettings(tweakId, values, new Saved(this));
    }

    /** The wanted cookies as "a=b; c=d", or null while there is no signed-in session (no SID / SAPISID). */
    static String filter(String cookies) {
        if (cookies == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        boolean sid = false;
        boolean sapisid = false;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (String part : cookies.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = part.substring(0, eq).trim();
            if (seen.contains(name)) {
                continue;
            }
            for (String wanted : COOKIES) {
                if (wanted.equals(name)) {
                    seen.add(name);
                    if (out.length() > 0) {
                        out.append("; ");
                    }
                    out.append(name).append('=').append(part.substring(eq + 1).trim());
                    sid |= "SID".equals(name);
                    sapisid |= "SAPISID".equals(name) || "__Secure-3PAPISID".equals(name);
                }
            }
        }
        return sid && sapisid ? out.toString() : null;
    }

    private static String join(String a, String b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a + "; " + b;
    }
}
