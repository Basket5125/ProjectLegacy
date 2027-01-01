package net.ple.webview;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/**
 * CookieManager of the apps. A provider and not the service, because it answers at once, even to an app's main thread
 * while it starts, and without starting the engine.
 */
public final class CookieProvider extends ContentProvider {
    @Override
    public Bundle call(String method, String arg, Bundle b) {
        String name = EngineService.nameOf(getContext(), Binder.getCallingUid());
        return name == null || b == null ? null : Cookies.get(getContext()).ask(name, b);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String where, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String where, String[] args) {
        return 0;
    }
}
