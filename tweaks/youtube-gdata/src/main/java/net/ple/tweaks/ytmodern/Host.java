/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.File;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.Settings;
import net.ple.sdk.UpstreamClient;

final class Host {
    static volatile File cacheDir;
    static volatile File dataDir;
    static volatile Logger log;
    static volatile Settings settings;
    static volatile KeyValueStore storage;
    static volatile UpstreamClient upstream;

    private Host() {
    }

    public static File findCacheDir() {
        String property = System.getProperty("java.io.tmpdir");
        if (property == null || property.length() == 0) {
            return null;
        }
        File file = new File(new File(property), "ple-youtube-modern");
        if ((file.isDirectory() || file.mkdirs()) && file.canWrite()) {
            return file;
        }
        return null;
    }
}
