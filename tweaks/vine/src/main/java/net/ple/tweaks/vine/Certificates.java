package net.ple.tweaks.vine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import net.ple.sdk.Logger;
import net.ple.sdk.RootAccess;

/**
 * The app talks only to servers with one of Vine's own certificates and keeps its own list of authorities, so it would
 * hang up on PLE. The check is one method; its first instruction becomes "return" in the copy of the app's code that
 * Android made when the app was installed ({@code /data/dalvik-cache}). The APK stays as it is, signature included.
 * Installing the app again undoes it.
 */
final class Certificates {
    private static final String PACKAGE = "co.vine.android";
    private static final String CHECK = "Lco/vine/android/network/ssl/PinningTrustManager;";
    private static final int RETURN = 0x000e;
    private static final long TIMEOUT = 30000;

    private final File dir;
    private final Logger log;

    Certificates(File dir, Logger log) {
        this.dir = dir;
        this.log = log;
    }

    /** Opens the check, or puts it back. True if the app is as asked for. */
    synchronized boolean open(RootAccess root, String apk, boolean open) throws IOException {
        File code = new File("/data/dalvik-cache/" + apk.substring(1).replace('/', '@') + "@classes.dex");
        long at;
        int now;
        RandomAccessFile f = new RandomAccessFile(code, "r");
        try {
            Dex dex = new Dex(f);
            at = dex.code(CHECK, "checkServerTrusted");
            if (at < 0) {
                log.info("this version of Vine has no check of its own");
                return true;
            }
            now = dex.unit(at);
        } finally {
            f.close();
        }
        File saved = new File(dir, "check.bin");
        if ((now == RETURN) == open) {
            return true;
        }
        File bytes = open ? new File(dir, "return.bin") : saved;
        if (open) {
            write(saved, now);
            write(bytes, RETURN);
        } else if (saved.length() != 2) {
            return false;
        }
        RootAccess.Result r = root.run("am force-stop " + PACKAGE + "; dd if='" + bytes.getPath() + "' of='"
                + code.getPath() + "' bs=1 count=2 seek=" + at + " conv=notrunc && am force-stop " + PACKAGE, TIMEOUT);
        f = new RandomAccessFile(code, "r");
        try {
            now = new Dex(f).unit(at);
        } finally {
            f.close();
        }
        log.info("Vine's certificate check is " + (now == RETURN ? "off" : "on") + " (" + r.exitCode + ")");
        return (now == RETURN) == open;
    }

    private static void write(File f, int unit) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(unit & 255);
            o.write(unit >> 8);
        } finally {
            o.close();
        }
    }
}
