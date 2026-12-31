/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.File;

public final class Context {
    static final Context INSTANCE = new Context();

    private Context() {
    }

    public File getCacheDir() {
        return Host.cacheDir;
    }

    public File getFilesDir() {
        return Host.dataDir == null ? Host.cacheDir : Host.dataDir;
    }

    public Context getApplicationContext() {
        return this;
    }
}
