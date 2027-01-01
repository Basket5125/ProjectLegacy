package net.ple.gecko;

import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebView;

/** The app's own cookies, which the engine keeps apart from those of other apps. */
final class Cookies extends CookieManager {
    private volatile boolean accept = true;

    private static final Uri PROVIDER = Uri.parse("content://" + Factory.ENGINE + ".cookies");

    private static Bundle ask(Bundle b) {
        try {
            return Factory.application().getContentResolver().call(PROVIDER, "cookies", null, b);
        } catch (RuntimeException e) {
            Log.w(Factory.TAG, "cookies", e);
            return null;
        }
    }

    private static void send(String what) {
        Bundle b = new Bundle();
        b.putString("what", what);
        ask(b);
    }

    private static void done(ValueCallback<Boolean> callback) {
        if (callback != null) {
            callback.onReceiveValue(true);
        }
    }

    @Override
    public void setAcceptCookie(boolean on) {
        accept = on;
    }

    @Override
    public boolean acceptCookie() {
        return accept;
    }

    @Override
    public void setAcceptThirdPartyCookies(WebView view, boolean on) {
    }

    @Override
    public boolean acceptThirdPartyCookies(WebView view) {
        return true;
    }

    @Override
    public void setCookie(String url, String value) {
        Bundle b = new Bundle();
        b.putString("what", "set");
        b.putString("url", url);
        b.putString("value", value);
        ask(b);
    }

    @Override
    public void setCookie(String url, String value, ValueCallback<Boolean> callback) {
        setCookie(url, value);
        done(callback);
    }

    @Override
    public String getCookie(String url) {
        Bundle b = new Bundle();
        b.putString("what", "get");
        b.putString("url", url);
        Bundle r = ask(b);
        return r == null ? null : r.getString("value");
    }

    public String getCookie(String url, boolean privateBrowsing) {
        return getCookie(url);
    }

    @Override
    public void removeSessionCookie() {
        send("removeSession");
    }

    @Override
    public void removeSessionCookies(ValueCallback<Boolean> callback) {
        removeSessionCookie();
        done(callback);
    }

    @Override
    public void removeAllCookie() {
        send("removeAll");
    }

    @Override
    public void removeAllCookies(ValueCallback<Boolean> callback) {
        removeAllCookie();
        done(callback);
    }

    @Override
    public boolean hasCookies() {
        Bundle b = new Bundle();
        b.putString("what", "has");
        Bundle r = ask(b);
        return r != null && r.getBoolean("has");
    }

    public boolean hasCookies(boolean privateBrowsing) {
        return hasCookies();
    }

    @Override
    public void removeExpiredCookie() {
    }

    @Override
    public void flush() {
    }

    public void flushCookieStore() {
    }

    protected boolean allowFileSchemeCookiesImpl() {
        return false;
    }

    protected void setAcceptFileSchemeCookiesImpl(boolean on) {
    }
}
