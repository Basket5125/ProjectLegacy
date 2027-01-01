package net.ple.tweaks.whatsapp;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import net.ple.sdk.RootAccess;


/**
 * Root-side preparation of the installed WhatsApp 2.11.234 (ADR-0018 §3 and §7). Every file is first written to
 * the tweak's private data dir, then copied into {@code /data/data/com.whatsapp} by one root shell script that also
 * hands it to the app's user. Nothing in the app's APK is changed.
 */
final class OldAppSetup {

    static final String PACKAGE = "com.whatsapp";
    static final String WRAP_PROPERTY = "wrap." + PACKAGE;

    /** {@code com.whatsapp.i.b}: the build's expiry (ms), after which 2.11.234 refuses to connect. */
    static final long BUILD_EXPIRY_SECONDS = 0x1477f587790L / 1000;
    static final long DAY = 86400L;
    /** WhatsApp 2.12.146 (June 2015), the version with calls; {@code com.whatsapp.jr.a} is its expiry. */
    static final int VERSION_2015 = 450522;
    static final long BUILD_EXPIRY_2015_SECONDS = 0x1508b6dfa60L / 1000;

    /**
     * The app reports a wrong clock before its expiry minus 92 days (2.11.234, {@code App.Ub()}) or 122 days
     * (2.12.146); the days here keep a margin on both sides for both.
     */
    private static final long LOW_DAYS = 90;
    private static final long HIGH_DAYS = 3;
    private static final long TARGET_DAYS = 80;

    /** Expiry (seconds) of the installed build; an unknown one counts as 2.11.234. */
    static long expiry(int versionCode) {
        return versionCode >= VERSION_2015 ? BUILD_EXPIRY_2015_SECONDS : BUILD_EXPIRY_SECONDS;
    }

    private static final String APP_DIR = "/data/data/" + PACKAGE;
    private static final String FILES = APP_DIR + "/files";
    private static final long TIMEOUT = 20000L;

    private OldAppSetup() {
    }

    /**
     * Seconds to subtract from the real clock so the app sees a date inside its window. Whole weeks, so the
     * weekday and the time of day stay right. Keeps {@code current} while it still lands inside the window.
     */
    static long chooseOffset(long realNowSeconds, long current, long expirySeconds) {
        if (current > 0) {
            long fake = realNowSeconds - current;
            if (fake >= expirySeconds - LOW_DAYS * DAY && fake <= expirySeconds - HIGH_DAYS * DAY) {
                return current;
            }
        }
        long week = 7 * DAY;
        long weeks = (realNowSeconds - (expirySeconds - TARGET_DAYS * DAY) + week - 1) / week;
        return Math.max(0, weeks) * week;
    }

    /**
     * Whole weeks by which rows stored under an earlier clock shift run ahead of the app's clock: the shift
     * changes in whole weeks (plus at most a zone-correction hour), so the newest stored message, {@code
     * newestMs} in app time, lies that many weeks minus its age past {@code appNowMs}. 0 if it is not a day ahead.
     */
    static long staleWeeks(long newestMs, long appNowMs) {
        long ahead = newestMs - appNowMs;
        if (ahead <= DAY * 1000L) {
            return 0;
        }
        long week = 7 * DAY * 1000L;
        return (ahead - 2 * 3600000L + week - 1) / week;
    }

    /** {@code offset} rounded to whole weeks (drops an earlier time-zone correction). */
    static long wholeWeeks(long offset) {
        long week = 7 * DAY;
        return Math.round(offset / (double) week) * week;
    }

    /**
     * Adds the difference between the zone offsets at the shifted and the real instant, so the app's local
     * time of day matches the phone's even when daylight saving differs (summer 2014 vs a winter today).
     */
    static long withZoneCorrection(long realNowSeconds, long weeksOffset) {
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        long fakeOffset = tz.getOffset((realNowSeconds - weeksOffset) * 1000L) / 1000L;
        long realOffset = tz.getOffset(realNowSeconds * 1000L) / 1000L;
        return weeksOffset + (fakeOffset - realOffset);
    }

    /** {@code versionCode} of the installed WhatsApp, or 0 when it cannot be read. */
    static int installedVersion(RootAccess root) throws IOException {
        RootAccess.Result r = root.run("dumpsys package " + PACKAGE + " | grep versionCode=", TIMEOUT);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("versionCode=(\\d{1,9})").matcher(
                r.stdout == null ? "" : r.stdout);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** Installs the clock shim and points {@code wrap.com.whatsapp} at it; the app restarts on its next launch. */
    static void installClockShift(RootAccess root, File work, long offsetSeconds) throws IOException {
        installClockShift(root, work, offsetSeconds, null);
    }

    /** {@code calls}: how the call code finds the tweak (see {@link CallBridge#address}), or null without calls. */
    static void installClockShift(RootAccess root, File work, long offsetSeconds, String calls) throws IOException {
        File so = new File(work, "libpleclock.so");
        write(so, B64.decode(ClockShim.SO_BASE64));
        File offset = new File(work, "pleclock");
        write(offset, (offsetSeconds + "\n").getBytes("US-ASCII"));
        String script = prologue()
                + copy(so, FILES + "/libpleclock.so", "755")
                + copy(offset, FILES + "/pleclock", "644")
                + callFiles(work, calls)
                + "setprop " + WRAP_PROPERTY + " \"LD_PRELOAD=" + FILES + "/libpleclock.so\" || exit 5\n"
                + "am force-stop " + PACKAGE + "\n"
                + "getprop " + WRAP_PROPERTY + "\n";
        run(root, script, "clock shift");
    }

    /** Clears {@code wrap.com.whatsapp} so the app starts normally again (shim files stay, unused). */
    static void removeClockShift(RootAccess root) throws IOException {
        run(root, "setprop " + WRAP_PROPERTY + " \"\"\nam force-stop " + PACKAGE + "\n", "clock shift removal");
    }

    /**
     * True when {@code files/me} and {@code files/pw} exist and the preferences still say the number is verified
     * ({@code registration_state} 2 or later). The app drops back to state 1 when the user re-enters the number,
     * and then the seed must be written again.
     */
    static boolean isRegistered(RootAccess root) throws IOException {
        RootAccess.Result r = root.run("[ -s " + FILES + "/me ] && [ -s " + FILES + "/pw ] && grep -q "
                + "'name=\"registration_state\" value=\"[2-9]\"' " + APP_DIR + "/shared_prefs/" + PACKAGE
                + "_preferences.xml && echo yes", TIMEOUT);
        return r.stdout != null && r.stdout.trim().equals("yes");
    }

    /** Writes {@code me}, {@code pw} and the preferences, and drops the app's DNS cache (stale real IPs). */
    static void seedRegistration(RootAccess root, File work, String cc, String number, byte[] password,
            byte[] salt, byte[] iv) throws IOException {
        String jid = cc + number;
        RootAccess.Result prefs = root.run("cat " + APP_DIR + "/shared_prefs/" + PACKAGE + "_preferences.xml",
                TIMEOUT);
        String xml = prefs.exitCode == 0 && prefs.stdout != null ? prefs.stdout : "";
        File me = new File(work, "me");
        write(me, Registration.meFile(cc, number, jid));
        File pw = new File(work, "pw");
        write(pw, Registration.pwFile(password, jid, salt, iv));
        File pref = new File(work, "prefs.xml");
        write(pref, Registration.preferences(xml, cc, number).getBytes("UTF-8"));
        String script = prologue()
                + "am force-stop " + PACKAGE + "\n"
                + "mkdir -p " + APP_DIR + "/shared_prefs && chown $O:$O " + APP_DIR + "/shared_prefs"
                + " && chmod 771 " + APP_DIR + "/shared_prefs || exit 4\n"
                + copy(me, FILES + "/me", "600")
                + copy(pw, FILES + "/pw", "600")
                + copy(pref, APP_DIR + "/shared_prefs/" + PACKAGE + "_preferences.xml", "660")
                + removeFiles(FILES + "/dns_cache", APP_DIR + "/shared_prefs/RegisterPhone.xml");
        try {
            run(root, script, "registration seed");
        } finally {
            // The staging copies hold the password file; do not leave them around.
            me.delete();
            pw.delete();
            pref.delete();
        }
    }

    static final String REDIRECT_CHAIN = "PLE_WA";
    /** WhatsApp's chat front ends (e*.whatsapp.net / g.whatsapp.net); media hosts live elsewhere. */
    static final String CHAT_RANGE = "15.197.0.0/16";

    /**
     * Sends the old app's chat connections to PLE even when it skips DNS and dials a server address it already
     * knows: only for the app's own UID, only TCP 5222 (any address) and 443 to {@link #CHAT_RANGE}.
     */
    static void installChatRedirect(RootAccess root, String bridgeIp, int bridgePort) throws IOException {
        RootAccess.Result r = root.run("dumpsys package " + PACKAGE + " | grep userId=", TIMEOUT);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("userId=(\\d+)").matcher(
                r.stdout == null ? "" : r.stdout);
        if (!m.find()) {
            throw new IOException("cannot find the UID of " + PACKAGE);
        }
        if (!bridgeIp.matches("127\\.80\\.\\d{1,3}\\.\\d{1,3}")) {
            throw new IOException("unexpected bridge address " + bridgeIp);
        }
        String uid = m.group(1);
        String to = " -j DNAT --to-destination " + bridgeIp + ":" + bridgePort;
        String own = " -m owner --uid-owner " + uid + " -p tcp";
        String script = "iptables -t nat -N " + REDIRECT_CHAIN + " 2>/dev/null\n"
                + "iptables -t nat -F " + REDIRECT_CHAIN + " || exit 7\n"
                + "iptables -t nat -A " + REDIRECT_CHAIN + own + " ! -d 127.0.0.0/8 --dport 5222" + to + " || exit 7\n"
                + "iptables -t nat -A " + REDIRECT_CHAIN + own + " -d " + CHAT_RANGE + " --dport 443" + to
                + " || exit 7\n"
                + "iptables -t nat -D OUTPUT -j " + REDIRECT_CHAIN + " 2>/dev/null\n"
                + "iptables -t nat -I OUTPUT -j " + REDIRECT_CHAIN + " || exit 7\n";
        run(root, script, "chat redirect");
    }

    static void removeChatRedirect(RootAccess root) throws IOException {
        root.run("iptables -t nat -D OUTPUT -j " + REDIRECT_CHAIN + " 2>/dev/null; iptables -t nat -F "
                + REDIRECT_CHAIN + " 2>/dev/null; iptables -t nat -X " + REDIRECT_CHAIN + " 2>/dev/null; true", TIMEOUT);
    }

    /** Drops the cached server addresses so the app resolves {@code e*.whatsapp.net} through PLE again. */
    static void dropDnsCache(RootAccess root) throws IOException {
        root.run(removeFiles(FILES + "/dns_cache"), TIMEOUT);
    }

    /**
     * Deletes the files that exist, one by one, and never fails. Not {@code rm -f}: the toolbox rm of Android 4.1
     * has no options, takes "-f" for a file name, stops at it and exits 255, so the files after it stayed and a
     * script ending with it failed (issue #6).
     */
    static String removeFiles(String... paths) {
        StringBuilder sb = new StringBuilder("for f in");
        for (String p : paths) {
            sb.append(" '").append(p).append('\'');
        }
        return sb.append("; do [ -e \"$f\" ] && rm \"$f\"; done; true\n").toString();
    }

    private static String callFiles(File work, String calls) throws IOException {
        if (calls == null) {
            return "rm " + FILES + "/plecall.dex " + FILES + "/plecall 2>/dev/null\n";
        }
        File dex = new File(work, "plecall.dex");
        write(dex, B64.decode(CallShim.DEX_BASE64));
        File address = new File(work, "plecall");
        write(address, calls.getBytes("US-ASCII"));
        // The mode is set before the secret goes in.
        return copy(dex, FILES + "/plecall.dex", "644")
                + "mkdir -p " + FILES + "/plecall.opt; chown $O:$O " + FILES + "/plecall.opt && chmod 700 " + FILES
                + "/plecall.opt || exit 7\n"
                + "echo > " + FILES + "/plecall && chmod 600 " + FILES + "/plecall\n"
                + copy(address, FILES + "/plecall", "600");
    }

    private static String prologue() {
        return "[ -d " + APP_DIR + " ] || exit 3\n"
                + "set -- $(ls -ld " + APP_DIR + "); O=$2\n"
                + "mkdir -p " + FILES + " && chown $O:$O " + FILES + " && chmod 771 " + FILES + " || exit 4\n";
    }

    /** Beside its place and then renamed: written over, a library crashes the app that is running with it. */
    private static String copy(File from, String to, String mode) {
        String t = to + ".new";
        return "cat '" + from.getAbsolutePath() + "' > " + t + " && chown $O:$O " + t + " && chmod " + mode + " "
                + t + " && mv " + t + " " + to + " || exit 6\n";
    }

    private static void run(RootAccess root, String script, String what) throws IOException {
        RootAccess.Result r = root.run(subshell(script), TIMEOUT);
        if (r.exitCode != 0) {
            throw new IOException(what + " failed (exit " + r.exitCode + "): " + r.stderr);
        }
    }

    /**
     * The script in a subshell of its own. PLE runs every command in one long-lived root shell, so an
     * {@code exit} at the top level of a script ends that shell: the step that failed is lost ("Root shell
     * died") instead of coming back as the exit code.
     */
    static String subshell(String script) {
        return "(\n" + script + "\n)";
    }

    private static void write(File file, byte[] data) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot create " + parent);
        }
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
