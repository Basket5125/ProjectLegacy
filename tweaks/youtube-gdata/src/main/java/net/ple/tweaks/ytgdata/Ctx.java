package net.ple.tweaks.ytgdata;

import java.io.File;

/** Stands in for the android.content.Context the proxy endpoints received; only the cache directory is used. */
final class Ctx {

    static final Ctx INSTANCE = new Ctx();

    private Ctx() {
    }

    /** May return null: callers then work without a disk cache (see HttpClient.cacheFile). */
    File getCacheDir() {
        return Host.cacheDir;
    }

    Ctx getApplicationContext() {
        return this;
    }
}
