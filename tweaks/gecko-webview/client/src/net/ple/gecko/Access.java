package net.ple.gecko;

import android.graphics.Rect;
import android.util.Log;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.webkit.WebView;
import java.lang.reflect.Method;

/** {@code WebView.PrivateAccess}: what the WebView lets only its provider do. */
final class Access {
    private final WebView view;
    private final Object access;

    Access(WebView view, Object access) {
        this.view = view;
        this.access = access;
    }

    private Object call(String name, Class<?>[] types, Object... args) {
        try {
            Method m = access.getClass().getMethod(name, types);
            m.setAccessible(true);
            return m.invoke(access, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException) {
                throw new ByName.AppException((RuntimeException) e.getCause());
            }
            Log.w(Factory.TAG, name, e.getCause());
        } catch (Exception e) {
            Log.w(Factory.TAG, name, e);
        }
        return null;
    }

    void scrollTo(int x, int y) {
        call("super_scrollTo", new Class<?>[] {int.class, int.class}, x, y);
    }

    void setMeasuredDimension(int w, int h) {
        call("setMeasuredDimension", new Class<?>[] {int.class, int.class}, w, h);
    }

    boolean requestFocus(int direction, Rect from) {
        return Boolean.TRUE.equals(call("super_requestFocus", new Class<?>[] {int.class, Rect.class}, direction, from));
    }

    boolean dispatchKeyEvent(KeyEvent e) {
        return Boolean.TRUE.equals(call("super_dispatchKeyEvent", new Class<?>[] {KeyEvent.class}, e));
    }

    boolean performLongClick() {
        return Boolean.TRUE.equals(call("super_performLongClick", new Class<?>[0]));
    }

    boolean setFrame(int l, int t, int r, int b) {
        return Boolean.TRUE.equals(call("super_setFrame", new Class<?>[] {int.class, int.class, int.class, int.class}, l, t, r, b));
    }

    void setLayoutParams(ViewGroup.LayoutParams p) {
        call("super_setLayoutParams", new Class<?>[] {ViewGroup.LayoutParams.class}, p);
    }

    static WebView.HitTestResult hit(int type, String extra) {
        try {
            java.lang.reflect.Constructor<WebView.HitTestResult> c = WebView.HitTestResult.class.getDeclaredConstructor();
            c.setAccessible(true);
            WebView.HitTestResult r = c.newInstance();
            set(r, "setType", int.class, type);
            set(r, "setExtra", String.class, extra);
            return r;
        } catch (Exception e) {
            Log.w(Factory.TAG, "hit test", e);
            return null;
        }
    }

    private static void set(Object o, String name, Class<?> type, Object value) throws Exception {
        Method m = WebView.HitTestResult.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        m.invoke(o, value);
    }
}
