package net.ple.tweaks.ytgdata;

import net.ple.sdk.Logger;

/** android.util.Log replacement routing the proxy's log lines to the tweak log in the PLE manager. */
final class Log {

    private Log() {
    }

    static int i(String tag, String msg) {
        Logger l = Host.log;
        if (l != null) {
            l.info(tag + ": " + msg);
        }
        return 0;
    }

    static int d(String tag, String msg) {
        Logger l = Host.log;
        if (l != null) {
            l.debug(tag + ": " + msg);
        }
        return 0;
    }

    static int w(String tag, String msg) {
        Logger l = Host.log;
        if (l != null) {
            l.warn(tag + ": " + msg);
        }
        return 0;
    }

    static int w(String tag, String msg, Throwable t) {
        Logger l = Host.log;
        if (l != null) {
            l.warn(tag + ": " + msg, t);
        }
        return 0;
    }

    static int e(String tag, String msg) {
        Logger l = Host.log;
        if (l != null) {
            l.error(tag + ": " + msg);
        }
        return 0;
    }

    static int e(String tag, String msg, Throwable t) {
        Logger l = Host.log;
        if (l != null) {
            l.error(tag + ": " + msg, t);
        }
        return 0;
    }
}
