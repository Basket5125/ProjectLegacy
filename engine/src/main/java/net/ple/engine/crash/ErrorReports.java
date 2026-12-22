package net.ple.engine.crash;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONObject;

/**
 * Anonymous error reports ("Share anonymous error logs to improve PLE"). On by default; the switch is in the setup
 * wizard and in Settings. A report holds the error, its stack, the last PLE log lines (passed through
 * {@link CrashReports#sanitize}), the device model, Android version, PLE, tweak and target app versions, and a random
 * install id that is not tied to the device or any account.
 *
 * <p>Reports are queued as files under {@code files/reports/queue} and sent through the engine's upstream stack
 * (TLS 1.2 on old Android) when the engine runs. The same problem is sent once a day at most, and no more than
 * {@link #MAX_PER_DAY} reports a day. Turning the switch off deletes the queue.
 */
public final class ErrorReports {

    public static final String URL = "https://ple-reports.basket5125.workers.dev/v1/report";

    static final int MAX_PER_DAY = 20;
    static final int MAX_QUEUE = 30;
    static final int MAX_FIELD = 16 * 1024;
    static final int MAX_LOG = 64 * 1024;
    static final int LOG_LINES = 200;

    private static final String DIR = "reports";
    private static final String DISABLED = "disabled";
    private static final String INSTALL_ID = "install_id";
    private static final String SENT = "sent.txt";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private static final ExecutorService SENDER = idleSender();

    private ErrorReports() {
    }

    /** True unless the user turned reports off. */
    public static boolean enabled(Context context) {
        return !new File(dir(context), DISABLED).exists();
    }

    /** Turning reports off also deletes reports not sent yet. */
    public static void setEnabled(Context context, boolean on) {
        File flag = new File(dir(context), DISABLED);
        if (on) {
            flag.delete();
            return;
        }
        CrashReports.writeFileQuietly(flag, "1");
        File[] queued = queue(context).listFiles();
        if (queued != null) {
            for (File f : queued) {
                f.delete();
            }
        }
    }

    /** What a report looks like, for the "Show what is sent" dialog. */
    public static String preview(Context context) {
        try {
            JSONObject r = report(context, "tweak_error", "net.ple.example", null,
                    new IllegalStateException("example error"), "INFO [engine] example log line");
            return r.toString(2);
        } catch (Exception e) {
            return String.valueOf(e);
        }
    }

    /**
     * Queues a report of a failed tweak handler or tweak load and sends the queue in the background. Never throws.
     *
     * @param log recent PLE log lines, or {@code null}
     */
    public static void tweakError(final Context context, String tweakId, String tweakVersion, String targetPackage,
            Throwable error, String log) {
        if (!enabled(context)) {
            return;
        }
        try {
            JSONObject r = report(context, "tweak_error", tweakId, tweakVersion, error, log);
            String target = targetVersion(context, targetPackage);
            if (target != null) {
                r.put("target_version", target);
            }
            enqueue(context, r);
        } catch (Throwable ignored) {
            // Reporting must never break the engine.
        }
    }

    /** Queues a report of an uncaught Java exception. Synchronous: called from the dying thread. Never throws. */
    static void crash(Context context, String process, Thread thread, Throwable error) {
        if (!enabled(context)) {
            return;
        }
        try {
            JSONObject r = report(context, "crash", null, null, error, null);
            r.put("error", clip("[" + process + " / " + thread.getName() + "] " + error, MAX_FIELD));
            enqueue(context, r);
        } catch (Throwable ignored) {
            // Never let the reporter hide the original crash.
        }
    }

    /** Sends queued reports in the background through {@code client}. */
    public static void flush(final Context context, final OkHttpClient client) {
        if (client == null || !enabled(context)) {
            return;
        }
        try {
            SENDER.execute(new Runnable() {
                @Override
                public void run() {
                    sendQueued(context, client);
                }
            });
        } catch (RuntimeException ignored) {
            // Queue full: the reports stay on disk for the next flush.
        }
    }

    // ---- building ----

    static JSONObject report(Context context, String kind, String tweakId, String tweakVersion, Throwable error,
            String log) throws Exception {
        JSONObject r = new JSONObject();
        r.put("v", 1);
        r.put("kind", kind);
        r.put("app_version", appVersion(context));
        r.put("sdk_int", Build.VERSION.SDK_INT);
        r.put("device", clip(Build.MANUFACTURER + " " + Build.MODEL, 100));
        if (tweakId != null) {
            r.put("tweak", tweakId);
        }
        if (tweakVersion != null) {
            r.put("tweak_version", tweakVersion);
        }
        r.put("error", clip(CrashReports.sanitize(String.valueOf(error)), MAX_FIELD));
        r.put("stack", clip(CrashReports.sanitize(stack(error)), MAX_FIELD));
        if (log != null && log.length() > 0) {
            r.put("log", tail(CrashReports.sanitize(log), MAX_LOG));
        }
        r.put("install_id", installId(context));
        return r;
    }

    /** Error class plus the first stack frame: one problem, whatever its message says. */
    static String signature(JSONObject r) {
        String error = r.optString("error", "");
        int colon = error.indexOf(':');
        String frame = "";
        for (String line : r.optString("stack", "").split("\n")) {
            if (line.trim().startsWith("at ")) {
                frame = line.trim();
                break;
            }
        }
        return (r.optString("tweak", "") + " " + (colon > 0 ? error.substring(0, colon) : error) + " " + frame)
                .replace('\n', ' ').replace('\t', ' ');
    }

    private static String stack(Throwable error) {
        if (error == null) {
            return "";
        }
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        error.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    // ---- queue ----

    private static synchronized void enqueue(Context context, JSONObject r) {
        File q = queue(context);
        String[] names = q.list();
        if (names != null && names.length >= MAX_QUEUE) {
            return;
        }
        String sig = signature(r);
        if (sentToday(context).contains(sig) || queuedSignature(q, sig)) {
            return;
        }
        CrashReports.writeFileQuietly(new File(q, System.currentTimeMillis() + "-" + Math.abs(sig.hashCode())
                + ".json"), r.toString());
    }

    private static boolean queuedSignature(File q, String sig) {
        File[] files = q.listFiles();
        if (files == null) {
            return false;
        }
        for (File f : files) {
            try {
                if (sig.equals(signature(new JSONObject(CrashReports.readFile(f))))) {
                    return true;
                }
            } catch (Exception ignored) {
                f.delete();
            }
        }
        return false;
    }

    static void sendQueued(Context context, OkHttpClient client) {
        File[] files = queue(context).listFiles();
        if (files == null || files.length == 0) {
            return;
        }
        Arrays.sort(files);
        for (File f : files) {
            List<String> sent;
            synchronized (ErrorReports.class) {
                sent = sentToday(context);
            }
            if (sent.size() >= MAX_PER_DAY) {
                return;
            }
            String body = CrashReports.readFile(f);
            String sig;
            try {
                sig = signature(new JSONObject(body));
            } catch (Exception e) {
                f.delete();
                continue;
            }
            if (sent.contains(sig)) {
                f.delete();
                continue;
            }
            int code;
            try {
                Response response = client.newCall(new Request.Builder().url(URL)
                        .header("User-Agent", "PLE").post(RequestBody.create(JSON, body)).build()).execute();
                code = response.code();
                response.close();
            } catch (Exception e) {
                return; // offline: try again at the next flush
            }
            if (code >= 500) {
                return;
            }
            // Sent (2xx) or refused for good (4xx, e.g. rate limited): either way it is done.
            f.delete();
            synchronized (ErrorReports.class) {
                markSent(context, sig);
            }
        }
    }

    private static List<String> sentToday(Context context) {
        String today = day();
        List<String> out = new ArrayList<String>();
        File f = new File(dir(context), SENT);
        if (!f.exists()) {
            return out;
        }
        for (String line : CrashReports.readFile(f).split("\n")) {
            if (line.startsWith(today + " ")) {
                out.add(line.substring(today.length() + 1));
            }
        }
        return out;
    }

    private static void markSent(Context context, String sig) {
        List<String> today = sentToday(context);
        today.add(sig);
        StringBuilder sb = new StringBuilder();
        String d = day();
        for (String s : today) {
            sb.append(d).append(' ').append(s).append('\n');
        }
        CrashReports.writeFileQuietly(new File(dir(context), SENT), sb.toString());
    }

    // ---- helpers ----

    private static synchronized String installId(Context context) {
        File f = new File(dir(context), INSTALL_ID);
        String id = f.exists() ? CrashReports.readFile(f).trim() : "";
        if (id.length() < 16) {
            id = UUID.randomUUID().toString();
            CrashReports.writeFileQuietly(f, id);
        }
        return id;
    }

    private static String appVersion(Context context) {
        try {
            PackageInfo p = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return p.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static String targetVersion(Context context, String pkg) {
        if (pkg == null) {
            return null;
        }
        try {
            PackageInfo p = context.getPackageManager().getPackageInfo(pkg, 0);
            return pkg + " " + p.versionName + " (" + p.versionCode + ")";
        } catch (Exception e) {
            return null;
        }
    }

    private static File dir(Context context) {
        File d = new File(context.getFilesDir(), DIR);
        d.mkdirs();
        return d;
    }

    private static File queue(Context context) {
        File d = new File(dir(context), "queue");
        d.mkdirs();
        return d;
    }

    private static String day() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    static String tail(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private static ExecutorService idleSender() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(4), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ple-error-reports");
                        t.setDaemon(true);
                        t.setPriority(Thread.MIN_PRIORITY);
                        return t;
                    }
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
