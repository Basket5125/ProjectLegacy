/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import net.ple.sdk.Logger;

final class Log {
    private Log() {
    }

    public static int i(String str, String str2) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.info(str + ": " + str2);
            return 0;
        }
        return 0;
    }

    static int d(String str, String str2) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.debug(str + ": " + str2);
            return 0;
        }
        return 0;
    }

    public static int w(String str, String str2) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.warn(str + ": " + str2);
            return 0;
        }
        return 0;
    }

    public static int w(String str, String str2, Throwable th) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.warn(str + ": " + str2, th);
            return 0;
        }
        return 0;
    }

    static int e(String str, String str2) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.error(str + ": " + str2);
            return 0;
        }
        return 0;
    }

    static int e(String str, String str2, Throwable th) {
        Logger logger = Host.log;
        if (logger != null) {
            logger.error(str + ": " + str2, th);
            return 0;
        }
        return 0;
    }
}
