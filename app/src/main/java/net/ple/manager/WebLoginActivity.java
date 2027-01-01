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
 * Signs in to a site the way a browser does, for tweaks that need the site's session: the {@code youtube_session}
 * secret of youtube-gdata and the {@code session_cookie} secret of instagram.
 *
 * <p>Instagram: its own sign-in page, then the {@code sessionid} cookie goes to the tweak. The page needs a current
 * browser engine, which on Android 4.x means the Gecko WebView tweak.
 *
 * <p>YouTube: Google's own sign-in page in a WebView, then the youtube.com session cookies it leaves are handed
 * to the tweak as that setting. YouTube's servers refuse video streams to signed-out old clients
 * ({@code LOGIN_REQUIRED}), and the phone's Google account cannot mint a token for the 2014 apps, so this one-time
 * web sign-in is the way in. No password passes through PLE: the page is Google's, and only the session cookies are
 * read once the sign-in has finished. They are stored as a secret setting (masked in logs) and never logged.
 */
public class WebLoginActivity extends Activity {

    static final String EXTRA_TWEAK = "tweak";
    static final String EXTRA_SETTING = "setting";
    static final String YOUTUBE = "youtube_session";
    static final String INSTAGRAM = "session_cookie";

    /** Whether the value of this setting comes from a page, not from typing. */
    static boolean handles(String tweak, String setting) {
        return YOUTUBE.equals(setting) || INSTAGRAM.equals(setting) && "net.ple.instagram".equals(tweak);
    }

    private static final String INSTAGRAM_URL = "https://www.instagram.com/accounts/login/";

    /** Google's light sign-in for YouTube, coming back to youtube.com so its session cookies get set. */
    private static final String SIGN_IN_URL = "https://accounts.google.com/ServiceLogin"
            + "?service=youtube&uilel=3&passive=true"
            + "&continue=https://m.youtube.com/ytscframe&app=m&next=%2F&flowName=WebLiteSignIn";

    /** The cookies a signed-in youtube.com request carries; everything else stays in the WebView. */
    private static final String[] COOKIES = {"SID", "HSID", "SSID", "APISID", "SAPISID",
            "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID",
            "SIDCC", "__Secure-1PSIDCC", "__Secure-3PSIDCC", "LOGIN_INFO"};

    private String tweakId;
    private boolean instagram;
    private WebView web;
    private boolean finishing;

    /** Named: older dexers fail on anonymous classes that capture. */
    private static final class Client extends WebViewClient {
        private final WebLoginActivity activity;

        Client(WebLoginActivity activity) {
            this.activity = activity;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            activity.checkCookies();
        }
    }

    private static final class Saved implements EngineClient.Result<String> {
        private final WebLoginActivity activity;

        Saved(WebLoginActivity activity) {
            this.activity = activity;
        }

        @Override
        public void ok(String value) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Ui.toast(activity, activity.getString(activity.instagram ? R.string.instagram_signed_in
                            : R.string.youtube_signed_in));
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
        instagram = INSTAGRAM.equals(getIntent().getStringExtra(EXTRA_SETTING));
        setTitle(instagram ? R.string.instagram_sign_in : R.string.youtube_sign_in);
        CookieSyncManager.createInstance(this);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        // A clean start, so a previous account's cookies are not mixed into the new session.
        cookies.removeAllCookie();
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSavePassword(false);
        web.setWebViewClient(new Client(this));
        setContentView(web);
        if (instagram && android.os.Build.VERSION.SDK_INT < 21 && !settings.getUserAgentString().contains("Gecko/")) {
            Ui.error(this, getString(R.string.instagram_needs_gecko));
        }
        web.loadUrl(instagram ? INSTAGRAM_URL : SIGN_IN_URL);
        web.postDelayed(new Look(this), 2000);
    }

    /** Instagram's page signs in without loading another one, so the cookies are also looked at now and then. */
    private static final class Look implements Runnable {
        private final WebLoginActivity activity;

        Look(WebLoginActivity activity) {
            this.activity = activity;
        }

        @Override
        public void run() {
            if (!activity.isFinishing()) {
                activity.checkCookies();
                activity.web.postDelayed(this, 2000);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (web != null) {
            setContentView(new android.view.View(this));
            web.destroy();
        }
    }

    /** The value of Instagram's cookie, or null before the sign-in. */
    static String sessionId(String cookies) {
        for (String part : cookies == null ? new String[0] : cookies.split(";")) {
            String c = part.trim();
            if (c.startsWith("sessionid=") && c.length() > "sessionid=".length() + 10) {
                return c.substring("sessionid=".length());
            }
        }
        return null;
    }

    /** Once the site holds a signed-in session, its cookies go to the tweak and the WebView's copy is dropped. */
    void checkCookies() {
        if (finishing) {
            return;
        }
        CookieSyncManager.getInstance().sync();
        CookieManager manager = CookieManager.getInstance();
        String session = instagram ? sessionId(manager.getCookie("https://www.instagram.com/")) : filter(join(manager.getCookie("https://www.youtube.com"),
                manager.getCookie("https://m.youtube.com")));
        if (session == null) {
            return;
        }
        finishing = true;
        manager.removeAllCookie();
        Map<String, String> values = new HashMap<String, String>();
        values.put(instagram ? INSTAGRAM : YOUTUBE, session);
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
