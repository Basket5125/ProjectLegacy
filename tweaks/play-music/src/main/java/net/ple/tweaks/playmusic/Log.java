package net.ple.tweaks.playmusic;

import net.ple.sdk.Logger;

/** Routes the ported proxy's android.util.Log calls to the tweak log shown in the PLE manager. */
final class Log {

    private static volatile Logger logger;

    private Log() {
    }

    static void use(Logger l) {
        logger = l;
    }

    static int i(String tag, String msg) {
        Logger l = logger;
        if (l != null) {
            l.info(tag + ": " + msg);
        }
        return 0;
    }

    static int d(String tag, String msg) {
        Logger l = logger;
        if (l != null) {
            l.debug(tag + ": " + msg);
        }
        return 0;
    }

    static int w(String tag, String msg) {
        Logger l = logger;
        if (l != null) {
            l.warn(tag + ": " + msg);
        }
        return 0;
    }

    static int w(String tag, String msg, Throwable t) {
        Logger l = logger;
        if (l != null) {
            l.warn(tag + ": " + msg, t);
        }
        return 0;
    }

    static int e(String tag, String msg) {
        Logger l = logger;
        if (l != null) {
            l.error(tag + ": " + msg);
        }
        return 0;
    }

    static int e(String tag, String msg, Throwable t) {
        Logger l = logger;
        if (l != null) {
            l.error(tag + ": " + msg, t);
        }
        return 0;
    }
}
