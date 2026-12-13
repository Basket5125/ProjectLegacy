package net.ple.engine.net;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import net.ple.engine.log.EngineLogImpl;

/**
 * Decides whether the engine may load Conscrypt (ADR-0004 §4). Conscrypt's native code can crash the whole
 * process (uncatchable SIGSEGV — seen on the x86 Android 2.3 emulator), so it is first exercised in the
 * {@code :probe} process by {@link ConscryptProbeService}. The verdict is cached per app version + system build,
 * so the probe runs once after install, update or a ROM change.
 */
public final class ConscryptProbe {

    /** Outcome of the decision. */
    public enum Verdict {
        /** Probe passed: use Conscrypt for upstream TLS. */
        OK,
        /** Probe failed with an exception or the process died. */
        FAILED,
        /** No Conscrypt native library for this CPU (e.g. ARMv5 {@code armeabi}). */
        NO_ABI
    }

    static final String RESULT_OK = "OK";
    static final String RESULT_FAILED = "FAILED";

    private static final String FILE = "conscrypt-probe.txt";
    private static final String STARTED = "STARTED";
    private static final String RUNNING = "RUNNING";
    /** Bump when the probe tests more: cached verdicts of an older probe are ignored. 2 = full TLS handshakes. */
    private static final int PROBE_VERSION = 2;
    /** Two RSA-2048 key generations plus handshakes take several seconds on a 2011 phone. */
    private static final long WAIT_MS = 60000;
    private static final long POLL_MS = 200;

    private final Verdict verdict;
    private final String detail;

    private ConscryptProbe(Verdict verdict, String detail) {
        this.verdict = verdict;
        this.detail = detail;
    }

    public Verdict verdict() {
        return verdict;
    }

    /** Human-readable reason or the enabled protocols. */
    public String detail() {
        return detail;
    }

    /**
     * Returns the cached verdict, or runs the probe and waits for it (up to 20 s). Blocking: call off the UI thread.
     */
    public static ConscryptProbe decide(Context context, EngineLogImpl log) {
        if (!hasSupportedAbi()) {
            return new ConscryptProbe(Verdict.NO_ABI, "no Conscrypt library for ABI " + Build.CPU_ABI);
        }
        String key = cacheKey(context);
        String[] cached = read(context);
        if (cached != null && cached[0].equals(key)) {
            if (cached[1].startsWith(RESULT_OK)) {
                return new ConscryptProbe(Verdict.OK, cached[1].substring(RESULT_OK.length()).trim());
            }
            if (cached[1].startsWith(RESULT_FAILED)) {
                return new ConscryptProbe(Verdict.FAILED, cached[1].substring(RESULT_FAILED.length()).trim());
            }
            // STARTED/RUNNING without a result: the probe process died last time (native crash).
            write(context, key + "\n" + RESULT_FAILED + " probe process died (native crash)\n");
            return new ConscryptProbe(Verdict.FAILED, "probe process died (native crash)");
        }
        write(context, key + "\n" + STARTED + "\n");
        Intent intent = new Intent(context, ConscryptProbeService.class);
        context.startService(intent);
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            String[] now = read(context);
            if (now != null && now[0].equals(key) && !now[1].equals(STARTED) && !now[1].equals(RUNNING)) {
                return decide(context, log);
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        log.warn("engine", "Conscrypt probe gave no answer within " + WAIT_MS + " ms; treating as failed", null);
        write(context, key + "\n" + RESULT_FAILED + " probe timed out\n");
        return new ConscryptProbe(Verdict.FAILED, "probe timed out");
    }

    /**
     * Called by the probe process before touching Conscrypt. Returns the key to probe for, or {@code null} if there
     * is nothing to do: no pending request, or a previous attempt crashed (then FAILED is recorded here).
     */
    static synchronized String claimRun(Context context) {
        String[] now = read(context);
        if (now == null) {
            return null;
        }
        if (now[1].equals(RUNNING)) {
            write(context, now[0] + "\n" + RESULT_FAILED + " probe process died (native crash)\n");
            return null;
        }
        if (!now[1].equals(STARTED)) {
            return null; // already decided
        }
        write(context, now[0] + "\n" + RUNNING + "\n");
        return now[0];
    }

    /** Called by the probe process. */
    static void writeResult(Context context, String key, String result) {
        if (key == null) {
            return;
        }
        write(context, key + "\n" + result.replace('\n', ' ') + "\n");
    }

    @SuppressWarnings("deprecation") // CPU_ABI/CPU_ABI2 are the only sources below API 21.
    private static boolean hasSupportedAbi() {
        if (Build.VERSION.SDK_INT >= 21) {
            for (String abi : Build.SUPPORTED_32_BIT_ABIS) {
                if (supported(abi)) {
                    return true;
                }
            }
            return false;
        }
        return supported(Build.CPU_ABI) || supported(Build.CPU_ABI2);
    }

    private static boolean supported(String abi) {
        return "armeabi-v7a".equals(abi) || "x86".equals(abi);
    }

    private static String cacheKey(Context context) {
        int versionCode;
        try {
            versionCode = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            versionCode = -1;
        }
        return versionCode + "|p" + PROBE_VERSION + "|" + Build.FINGERPRINT;
    }

    /**
     * Records Conscrypt as unusable on this device until the next app update or ROM change, e.g. after the engine
     * process died in Conscrypt's native code although the probe passed.
     */
    public static synchronized void markFailed(Context context, String reason) {
        write(context, cacheKey(context) + "\n" + RESULT_FAILED + " " + reason.replace('\n', ' ') + "\n");
    }

    /** True if Conscrypt is currently cleared for use (a passed probe for this app version and build). */
    public static boolean cachedOk(Context context) {
        String[] cached = read(context);
        return cached != null && cached[0].equals(cacheKey(context)) && cached[1].startsWith(RESULT_OK);
    }

    /** The raw probe file (verdict line), for bug reports. */
    public static String describeCached(Context context) {
        String[] cached = read(context);
        return cached == null ? "no probe result" : cached[0] + " " + cached[1];
    }

    private static String[] read(Context context) {
        File f = new File(context.getFilesDir(), FILE);
        if (!f.isFile()) {
            return null;
        }
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[4096];
            int n = 0;
            int r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) {
                n += r;
            }
            String[] lines = new String(buf, 0, n, "UTF-8").split("\n");
            return lines.length >= 2 ? new String[] {lines[0], lines[1]} : null;
        } catch (IOException e) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    private static void write(Context context, String content) {
        File dir = context.getFilesDir();
        File tmp = new File(dir, FILE + ".tmp");
        OutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(content.getBytes("UTF-8"));
            out.close();
            out = null;
            if (!tmp.renameTo(new File(dir, FILE))) {
                throw new IOException("rename failed");
            }
        } catch (IOException e) {
            // Best effort: without the file the probe simply runs again next time.
        } finally {
            closeQuietly(out);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // nothing useful to do
            }
        }
    }
}
