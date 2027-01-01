package net.ple.hook.webview;

import net.ple.gecko.Factory;

/** Called by net.ple.zygote.Start in the zygote. */
public final class Install {
    private Install() {
    }

    public static void install() throws Exception {
        Factory.install();
    }
}
