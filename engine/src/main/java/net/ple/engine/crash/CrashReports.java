package net.ple.engine.crash;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.DisplayMetrics;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.ple.engine.Notifications;
import net.ple.engine.net.ConscryptProbe;
import net.ple.root.CommandResult;
import net.ple.root.RootShell;

/**
 * Crash detection and bug-report ZIPs. The ZIPs are not sent anywhere: the user gets a notification and decides
 * whether to share the file. Anonymous error reports are separate: see {@link ErrorReports}.
 *
 * <ul>
 *   <li>Java crashes of any PLE process are written to {@code files/crash/java-*.txt} by {@link #installJavaHandler}.
 *   <li>Native crashes (SIGSEGV in Conscrypt and the like) are found afterwards in logcat: {@code Fatal signal} lines,
 *       and with root the debuggerd backtrace of a {@code net.ple} process. Only the header, signal and {@code #NN pc}
 *       lines are kept; registers and memory dumps are dropped because they may hold key material.
 * </ul>
 *
 * Everything that goes into a report passes through {@link #sanitize}: e-mail addresses, phone numbers,
 * coordinates, and cookie, token, password and Authorization values are masked.
 */
public final class CrashReports {

    public static final String EXTRA_PATH = "net.ple.crash.PATH";
    public static final String ACTIVITY = "net.ple.manager.CrashReportActivity";

    private static final String DIR = "crash";
    private static final String SEEN = "seen.txt";
    private static final int MAX_SEEN = 200;
    private static final int MAX_LOGCAT_LINES = 3000;
    private static final long LOGCAT_TIMEOUT_MS = 15000;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern SECRET = Pattern.compile(
            "(?i)\\b(authorization|cookie|set-cookie|token|access_token|password|passwd|sessionid|session|auth|sid|key)"
                    + "(\"?\\s*[=:]\\s*\"?)(bearer\\s+|basic\\s+)?[^\\s&;,\"']+");
    private static final Pattern COORDS = Pattern.compile("-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}");
    /** "+48 601 234 567" or a bare 10-15 digit number (WhatsApp ids); not times, versions or 9-digit codes. */
    private static final Pattern PHONE = Pattern.compile("\\+\\d[\\d -]{7,}\\d|(?<![\\d.:])\\d{10,15}(?![\\d.])");
    private static final Pattern BACKTRACE = Pattern.compile("#\\d+\\s+pc\\s");

    private static volatile boolean handlerInstalled;

    private CrashReports() {
    }

    /** Installs (once per process) a default handler that records uncaught Java exceptions, then lets the
     * previous handler run (the system "has stopped" dialog, process death). */
    public static void installJavaHandler(Context context) {
        if (handlerInstalled) {
            return;
        }
        handlerInstalled = true;
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("Java crash in process " + processName() + ", thread \"" + thread.getName() + "\"");
                    pw.println("time: " + stamp("yyyy-MM-dd HH:mm:ss Z"));
                    error.printStackTrace(pw);
                    pw.flush();
                    File dir = dir(app);
                    writeFile(new File(dir, "java-" + System.currentTimeMillis() + ".txt"), sw.toString());
                    ErrorReports.crash(app, processName(), thread, error);
                } catch (Throwable ignored) {
                    // Never let the crash recorder hide the original crash.
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                }
            }
        });
    }

    /** {@link #scanAndNotify(Context, RootShell)} without root, for callers outside the engine module. */
    public static File scanAndNotify(Context context) {
        return scanAndNotify(context, null);
    }

    /** A user-requested report without a crash (Logs screen). */
    public static File buildReport(Context context, String pleLog, boolean rooted) throws IOException {
        List<String> ofApps = rooted ? appCrashes(run(new String[] {"su", "-c", "logcat -d -v threadtime"}), targets(context))
                : new ArrayList<String>();
        return buildReport(context, ofApps, null, pleLog);
    }

    /** The apps that the installed tweaks are for. */
    private static List<String> targets(Context context) {
        List<String> out = new ArrayList<String>();
        File[] ids = new File(new File(context.getFilesDir(), "ple"), "tweaks").listFiles();
        for (File t : ids == null ? new File[0] : ids) {
            Matcher p = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]*)\"").matcher(readFile(new File(t, "manifest.json")));
            while (p.find()) {
                out.add(p.group(1));
            }
        }
        return out;
    }

    private static final Pattern THREADTIME = Pattern.compile("^\\S+ +\\S+ +(\\d+) +\\d+ [A-Z] ([^:]*): ?(.*)$");

    /** Crashes of these apps in the log of the whole phone; nothing of any other app. */
    static List<String> appCrashes(List<String> lines, List<String> packages) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = THREADTIME.matcher(lines.get(i));
            if (!m.find()) {
                continue;
            }
            boolean java = m.group(2).trim().equals("AndroidRuntime") && m.group(3).startsWith("FATAL EXCEPTION");
            boolean nativ = m.group(2).trim().equals("DEBUG") && m.group(3).contains(">>> ");
            if (!java && !nativ) {
                continue;
            }
            String pid = m.group(1);
            StringBuilder sb = new StringBuilder(java ? "App crash\n" : "Native app crash\n").append(lines.get(i).trim()).append('\n');
            int end = i;
            for (int j = i + 1; j < lines.size() && j < i + 400; j++) {
                Matcher n = THREADTIME.matcher(lines.get(j));
                if (!n.find() || !n.group(1).equals(pid) || !n.group(2).trim().equals(java ? "AndroidRuntime" : "DEBUG")) {
                    continue;
                }
                if (n.group(3).contains(">>> ") || n.group(3).startsWith("FATAL EXCEPTION")) {
                    break;
                }
                end = j;
                // Registers and memory may hold private data.
                if (java || n.group(3).startsWith("signal ") || n.group(3).startsWith("Abort message")
                        || BACKTRACE.matcher(lines.get(j)).find()) {
                    sb.append(n.group(3)).append('\n');
                }
            }
            String text = sb.toString();
            for (String p : packages) {
                // Before Android 4.4 a Java crash does not name its app, but the classes in it mostly do.
                if (java ? text.contains(p + ".") || text.contains("Process: " + p) : text.contains(">>> " + p)) {
                    out.add(text);
                    break;
                }
            }
            i = end;
        }
        return out.size() > 10 ? out.subList(out.size() - 10, out.size()) : out;
    }

    /**
     * Looks for crashes not reported yet. If there are any, writes a report ZIP and posts a notification that opens
     * it. Also disables Conscrypt when the engine died in its native code. Blocking (runs logcat): call off the UI
     * thread.
     *
     * @param root an already open root shell for the full crash backtrace, or {@code null}
     * @return the report, or {@code null} if nothing new was found
     */
    public static File scanAndNotify(Context context, RootShell root) {
        List<String> crashes;
        synchronized (CrashReports.class) {
            crashes = collectNew(context, root);
        }
        if (crashes.isEmpty()) {
            return null;
        }
        for (String c : crashes) {
            // The engine's connection threads run native code only inside Conscrypt.
            if (c.contains("libconscrypt") || c.contains("(ple-conn-")) {
                if (ConscryptProbe.cachedOk(context)) {
                    ConscryptProbe.markFailed(context, "engine crashed in native TLS code: "
                            + firstLine(c).trim());
                }
                break;
            }
        }
        try {
            File zip = buildReport(context, crashes, root, null);
            Notifications.crashReport(context, zip);
            return zip;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Writes a report ZIP: {@code crash.txt} (the crashes, may be empty), {@code device.txt} (device, Android, CPU,
     * PLE, Conscrypt, installed tweaks and target app versions), {@code logcat.txt} (PLE's own log lines) and, if
     * given, {@code ple-log.txt}.
     */
    public static File buildReport(Context context, List<String> crashes, RootShell root, String pleLog)
            throws IOException {
        File dir = context.getExternalFilesDir("crash-reports");
        if (dir == null) {
            dir = new File(context.getFilesDir(), "crash-reports");
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        File zip = new File(dir, "ple-report-" + stamp("yyyyMMdd-HHmmss") + ".zip");
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip));
        try {
            StringBuilder crashText = new StringBuilder();
            if (crashes.isEmpty()) {
                crashText.append("No crash recorded; report created by the user.\n");
            }
            for (String c : crashes) {
                crashText.append(c).append("\n\n");
            }
            entry(out, "crash.txt", sanitize(crashText.toString()));
            entry(out, "device.txt", sanitize(deviceInfo(context)));
            entry(out, "logcat.txt", sanitize(ownLogcat()));
            if (pleLog != null && pleLog.length() > 0) {
                entry(out, "ple-log.txt", sanitize(pleLog));
            }
        } finally {
            out.close();
        }
        return zip;
    }

    /** Masks personal data and secrets in report text. */
    public static String sanitize(String text) {
        String s = EMAIL.matcher(text).replaceAll("<email>");
        s = SECRET.matcher(s).replaceAll("$1$2<masked>");
        s = COORDS.matcher(s).replaceAll("<coordinates>");
        Matcher m = PHONE.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, "<number>");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ---- collection ----

    private static List<String> collectNew(Context context, RootShell root) {
        List<String> found = new ArrayList<String>();
        File dir = dir(context);
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files);
            for (File f : files) {
                if (f.getName().startsWith("java-") && f.getName().endsWith(".txt")) {
                    File taken = new File(dir, f.getName() + ".taken");
                    if (f.renameTo(taken)) {
                        found.add(readFile(taken));
                        taken.delete();
                    }
                }
            }
        }
        List<String> lines = logcat(root);
        if (!lines.isEmpty()) {
            LinkedHashSet<String> seen = new LinkedHashSet<String>(readLines(new File(dir, SEEN)));
            boolean changed = false;
            for (String crash : nativeCrashes(lines, root != null)) {
                String key = firstLine(crash);
                if (seen.add(key)) {
                    found.add(crash);
                    changed = true;
                }
            }
            if (changed) {
                List<String> keep = new ArrayList<String>(seen);
                if (keep.size() > MAX_SEEN) {
                    keep = keep.subList(keep.size() - MAX_SEEN, keep.size());
                }
                StringBuilder sb = new StringBuilder();
                for (String k : keep) {
                    sb.append(k).append('\n');
                }
                writeFile(new File(dir, SEEN), sb.toString());
            }
        }
        return found;
    }

    /**
     * Native crashes in logcat lines. {@code fullLogcat}: lines of every app (root), so a crash counts only if its
     * debuggerd block names a {@code net.ple} process or its thread is a PLE thread. Otherwise the lines are PLE's
     * own (Android 4.1+ shows an app only its own log) and every {@code Fatal signal} is PLE's.
     */
    static List<String> nativeCrashes(List<String> lines, boolean fullLogcat) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.contains("Fatal signal")) {
                continue;
            }
            StringBuilder sb = new StringBuilder("Native crash\n").append(line.trim()).append('\n');
            String owner = null;
            int end = Math.min(lines.size(), i + 400);
            for (int j = i + 1; j < end; j++) {
                String l = lines.get(j);
                if (l.contains("Fatal signal")) {
                    break;
                }
                if (!l.contains("DEBUG")) {
                    continue;
                }
                if (l.contains(">>>") && owner == null) {
                    owner = l;
                }
                if (l.contains("Build fingerprint") || l.contains(">>>") || l.contains("pid:")
                        || l.contains("signal ") || l.contains("Abort message") || l.contains("backtrace")
                        || BACKTRACE.matcher(l).find()) {
                    sb.append(l.trim()).append('\n');
                }
            }
            boolean ours;
            if (owner != null) {
                ours = owner.contains("net.ple");
            } else {
                ours = !fullLogcat || line.contains("(ple-");
            }
            if (ours) {
                out.add(sb.toString());
            }
        }
        return out;
    }

    /** PLE's own logcat lines (no root needed on 4.1+; empty on older Android without READ_LOGS). */
    private static String ownLogcat() {
        List<String> lines = run(new String[] {"logcat", "-d", "-v", "threadtime"});
        int from = Math.max(0, lines.size() - MAX_LOGCAT_LINES);
        StringBuilder sb = new StringBuilder();
        if (lines.isEmpty()) {
            sb.append("(logcat not readable on this Android version without root)\n");
        }
        for (int i = from; i < lines.size(); i++) {
            sb.append(lines.get(i)).append('\n');
        }
        return sb.toString();
    }

    private static List<String> logcat(RootShell root) {
        if (root != null) {
            try {
                CommandResult r = root.run("logcat -d -v threadtime 2>/dev/null", LOGCAT_TIMEOUT_MS);
                return r.stdout();
            } catch (Exception e) {
                // fall back to the app's own view
            }
        }
        return run(new String[] {"logcat", "-d", "-v", "threadtime"});
    }

    private static List<String> run(String[] cmd) {
        List<String> lines = new ArrayList<String>();
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(cmd);
            p.getOutputStream().close();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                lines.add(line);
            }
            r.close();
            p.waitFor();
        } catch (Exception e) {
            // logcat missing or not allowed
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
        return lines;
    }

    // ---- device info ----

    @SuppressWarnings("deprecation") // CPU_ABI/CPU_ABI2 are the only ABI sources below API 21.
    static String deviceInfo(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("report time: ").append(stamp("yyyy-MM-dd HH:mm:ss Z")).append('\n');
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            sb.append("PLE: ").append(pi.versionName).append(" (").append(pi.versionCode).append(")\n");
        } catch (Exception e) {
            sb.append("PLE: unknown version\n");
        }
        sb.append("process: ").append(processName()).append('\n');
        sb.append("\n[device]\n");
        sb.append("manufacturer: ").append(Build.MANUFACTURER).append('\n');
        sb.append("brand: ").append(Build.BRAND).append('\n');
        sb.append("model: ").append(Build.MODEL).append('\n');
        sb.append("device: ").append(Build.DEVICE).append('\n');
        sb.append("product: ").append(Build.PRODUCT).append('\n');
        sb.append("board: ").append(Build.BOARD).append('\n');
        sb.append("hardware: ").append(Build.HARDWARE).append('\n');
        sb.append("android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
                .append(")\n");
        sb.append("build: ").append(Build.DISPLAY).append('\n');
        sb.append("fingerprint: ").append(Build.FINGERPRINT).append('\n');
        sb.append("abi: ").append(Build.CPU_ABI).append(", ").append(Build.CPU_ABI2).append('\n');
        if (Build.VERSION.SDK_INT >= 21) {
            sb.append("supported abis: ").append(Api21.abis()).append('\n');
        }
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        sb.append("screen: ").append(dm.widthPixels).append('x').append(dm.heightPixels).append(" density ")
                .append(dm.density).append('\n');
        sb.append("locale: ").append(Locale.getDefault()).append('\n');
        sb.append("kernel: ").append(readFile(new File("/proc/version")).trim()).append('\n');
        sb.append("su binary: ").append(new File("/system/xbin/su").exists() || new File("/system/bin/su").exists()
                || new File("/sbin/su").exists() ? "present" : "not found").append('\n');
        sb.append("\n[TLS]\n").append("conscrypt probe: ").append(ConscryptProbe.describeCached(context))
                .append('\n');
        sb.append("\n[tweaks]\n").append(tweaks(context));
        sb.append("\n[memory]\n");
        String mem = readFile(new File("/proc/meminfo"));
        String[] memLines = mem.split("\n");
        for (int i = 0; i < Math.min(4, memLines.length); i++) {
            sb.append(memLines[i]).append('\n');
        }
        sb.append("\n[cpuinfo]\n").append(readFile(new File("/proc/cpuinfo")));
        return sb.toString();
    }

    private static String tweaks(Context context) {
        File dir = new File(new File(context.getFilesDir(), "ple"), "tweaks");
        File[] ids = dir.listFiles();
        if (ids == null || ids.length == 0) {
            return "none installed\n";
        }
        Arrays.sort(ids);
        Pattern version = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]*)\"");
        Pattern pkg = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]*)\"");
        StringBuilder sb = new StringBuilder();
        for (File t : ids) {
            String manifest = readFile(new File(t, "manifest.json"));
            Matcher v = version.matcher(manifest);
            sb.append(t.getName()).append(' ').append(v.find() ? v.group(1) : "?");
            Matcher p = pkg.matcher(manifest);
            while (p.find()) {
                String name = p.group(1);
                sb.append("; ").append(name).append(' ');
                try {
                    PackageInfo pi = context.getPackageManager().getPackageInfo(name, 0);
                    sb.append(pi.versionName).append(" (").append(pi.versionCode).append(')');
                } catch (Exception e) {
                    sb.append("not installed");
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    // ---- helpers ----

    private static File dir(Context context) {
        File d = new File(context.getFilesDir(), DIR);
        if (!d.isDirectory()) {
            d.mkdirs();
        }
        return d;
    }

    private static String processName() {
        String s = readFile(new File("/proc/self/cmdline"));
        int nul = s.indexOf('\0');
        return (nul >= 0 ? s.substring(0, nul) : s).trim();
    }

    private static String firstLine(String s) {
        String body = s.startsWith("Native crash\n") ? s.substring("Native crash\n".length()) : s;
        int nl = body.indexOf('\n');
        return nl >= 0 ? body.substring(0, nl) : body;
    }

    private static String stamp(String pattern) {
        return new SimpleDateFormat(pattern, Locale.US).format(new Date());
    }

    private static void entry(ZipOutputStream out, String name, String text) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(text.getBytes("UTF-8"));
        out.closeEntry();
    }

    private static List<String> readLines(File f) {
        List<String> out = new ArrayList<String>();
        for (String l : readFile(f).split("\n")) {
            if (l.length() > 0) {
                out.add(l);
            }
        }
        return out;
    }

    static String readFile(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0 && buf.size() < 512 * 1024) {
                buf.write(b, 0, n);
            }
            return buf.toString("UTF-8");
        } catch (IOException e) {
            return "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // read already finished or failed
                }
            }
        }
    }

    static void writeFileQuietly(File f, String text) {
        writeFile(f, text);
    }

    private static void writeFile(File f, String text) {
        OutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(text.getBytes("UTF-8"));
        } catch (IOException ignored) {
            // best effort
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
        }
    }

    @android.annotation.TargetApi(21)
    private static final class Api21 {
        static String abis() {
            return Arrays.toString(Build.SUPPORTED_ABIS);
        }
    }
}
