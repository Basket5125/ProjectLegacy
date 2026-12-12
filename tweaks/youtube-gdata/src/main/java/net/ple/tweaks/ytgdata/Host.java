package net.ple.tweaks.ytgdata;

import java.io.File;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.Settings;
import net.ple.sdk.UpstreamClient;

/**
 * Process-wide services the ported proxy code reaches through static helpers (Log, HttpClient, Config, DiskCache).
 * Set once in {@link YouTubeGDataTweak#onLoad}; the proxy code was written around static singletons, and keeping that
 * shape keeps the port close to the original.
 */
final class Host {

    static volatile Logger log;
    static volatile UpstreamClient upstream;
    static volatile Settings settings;
    /** Per-tweak persistent store (ADR-0015), for the signed-in YouTube session's derived account info. */
    static volatile KeyValueStore storage;
    static volatile File cacheDir;

    private Host() {
    }

    /** A writable private cache directory (the app's cache dir, from java.io.tmpdir), or null for memory-only. */
    static File findCacheDir() {
        String tmp = System.getProperty("java.io.tmpdir");
        if (tmp == null || tmp.length() == 0) {
            return null;
        }
        File dir = new File(new File(tmp), "ple-youtube-gdata");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return null;
        }
        return dir.canWrite() ? dir : null;
    }
}
