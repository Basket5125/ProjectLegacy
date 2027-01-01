package net.ple.hook.tls;

import net.ple.tls.Modern;

/** Called by net.ple.zygote.Start in the zygote. */
public final class Install {
    private Install() {
    }

    public static void install() throws Exception {
        Modern.install();
    }
}
