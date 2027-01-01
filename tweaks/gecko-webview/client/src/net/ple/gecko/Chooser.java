package net.ple.gecko;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** The app chooses a file for a page. */
final class Chooser {
    private Chooser() {
    }

    /** openFileChooser was never public and grew with the versions; apps have all forms of it. False when they have none. */
    static boolean ask(WebChromeClient chrome, ValueCallback<Uri> done, String types, String capture) {
        Object[] all = {done, types, capture};
        Class<?>[] kinds = {ValueCallback.class, String.class, String.class};
        for (int n = 3; n > 0; n--) {
            Class<?>[] k = java.util.Arrays.copyOf(kinds, n);
            if (!Handlers.overrides(chrome, WebChromeClient.class, "openFileChooser", k)) {
                continue;
            }
            try {
                Method m = null;
                for (Class<?> c = chrome.getClass(); m == null; c = c.getSuperclass()) {
                    try {
                        m = c.getDeclaredMethod("openFileChooser", k);
                    } catch (NoSuchMethodException e) {
                        Log.v(Factory.TAG, "in the class above " + c);
                    }
                }
                m.setAccessible(true);
                m.invoke(chrome, java.util.Arrays.copyOf(all, n));
                return true;
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof RuntimeException) {
                    throw new ByName.AppException((RuntimeException) e.getCause());
                }
                Log.w(Factory.TAG, "openFileChooser", e.getCause());
            } catch (IllegalAccessException e) {
                Log.w(Factory.TAG, "openFileChooser", e);
            }
            return false;
        }
        return false;
    }

    /** The app may read the file, the engine may not: so it gets it opened. */
    static void send(final Context context, final Uri uri, final Handlers.Answer to) {
        new Thread("ple-webview-upload") {
            @Override
            public void run() {
                Bundle b = new Bundle();
                try {
                    ArrayList<ParcelFileDescriptor> files = new ArrayList<ParcelFileDescriptor>();
                    ArrayList<String> names = new ArrayList<String>();
                    if (uri != null) {
                        files.add(open(context, uri));
                        names.add(name(context, uri));
                    }
                    b.putParcelableArrayList("files", files);
                    b.putStringArrayList("names", names);
                } catch (Exception e) {
                    Log.w(Factory.TAG, "the chosen file cannot be read", e);
                }
                to.answer(b);
            }
        }.start();
    }

    private static ParcelFileDescriptor open(Context context, Uri uri) throws Exception {
        try {
            ParcelFileDescriptor fd = uri.getScheme() == null
                    ? ParcelFileDescriptor.open(new java.io.File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY)
                    : context.getContentResolver().openFileDescriptor(uri, "r");
            if (fd != null) {
                return fd;
            }
        } catch (FileNotFoundException e) {
            Log.d(Factory.TAG, "not a whole file: " + e);
        }
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        return GeckoProvider.pipe(in);
    }

    private static String name(Context context, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try {
                Cursor c = context.getContentResolver().query(uri, new String[] {"_display_name"}, null, null, null);
                if (c != null) {
                    if (c.moveToFirst()) {
                        name = c.getString(0);
                    }
                    c.close();
                }
            } catch (RuntimeException e) {
                Log.d(Factory.TAG, "no file name: " + e);
            }
        }
        if (name == null || name.length() == 0) {
            name = uri.getLastPathSegment() == null ? "file" : uri.getLastPathSegment();
        }
        if (name.indexOf('.') < 0) { // Pages go by the ending.
            String end = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.getContentResolver().getType(uri));
            name += end == null ? "" : "." + end;
        }
        return name;
    }
}
