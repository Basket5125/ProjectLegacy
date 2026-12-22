package net.ple.manager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Process;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * {@code ple install} from a computer, like {@code adb install}: the CLI pushes a package and runs
 * {@code adb shell content query --uri content://net.ple.manager.shell/install?path=...}. {@code ple list} queries
 * {@code /list} the same way.
 *
 * <p>Only the adb shell (uid 2000) and root may call it; any app gets a SecurityException. The package goes through
 * the same checks as the on-device installer (signature policy, compatibility); a tweak that intercepts all TLS
 * traffic still needs the two confirmations on the device (ADR-0016) and is refused here.
 */
public final class ShellInstallProvider extends ContentProvider {

    private static final int SHELL_UID = 2000;
    private static final long TIMEOUT_SECONDS = 120;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        int uid = Binder.getCallingUid();
        if (uid != SHELL_UID && uid != 0 && uid != Process.myUid()) {
            throw new SecurityException("only the adb shell may install tweaks this way");
        }
        if ("/list".equals(uri.getPath())) {
            long token = Binder.clearCallingIdentity();
            try {
                return list();
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
        MatrixCursor out = new MatrixCursor(new String[] {"status", "message"});
        if (!"/install".equals(uri.getPath())) {
            out.addRow(new Object[] {"error", "unknown command " + uri.getPath()});
            return out;
        }
        String path = uri.getQueryParameter("path");
        if (path == null || !path.endsWith(".ple")) {
            out.addRow(new Object[] {"error", "path=<file.ple> missing"});
            return out;
        }
        long token = Binder.clearCallingIdentity();
        try {
            String[] r = install(new File(path));
            out.addRow(new Object[] {r[0], r[1]});
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return out;
    }

    /** {@code ple list}: one row per installed tweak, or a single status=error row. */
    private Cursor list() {
        EngineClient engine = Clients.engine(getContext());
        final Object[] result = new Object[2];
        try {
            final CountDownLatch done = new CountDownLatch(1);
            engine.listTweaks(ShellInstallProvider.<java.util.List<Model.TweakInfo>>collect(result, done));
            if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                result[1] = "the PLE engine did not answer";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result[1] = "interrupted";
        } finally {
            try {
                engine.getClass().getMethod("close").invoke(engine);
            } catch (Exception ignored) {
                // Not every client holds a connection.
            }
        }
        if (result[1] != null) {
            MatrixCursor error = new MatrixCursor(new String[] {"status", "message"});
            error.addRow(new Object[] {"error", result[1]});
            return error;
        }
        MatrixCursor out = new MatrixCursor(new String[] {"status", "id", "name", "version", "state", "targets",
            "error"});
        @SuppressWarnings("unchecked")
        java.util.List<Model.TweakInfo> tweaks = (java.util.List<Model.TweakInfo>) result[0];
        if (tweaks != null) {
            for (Model.TweakInfo t : tweaks) {
                StringBuilder targets = new StringBuilder();
                for (Model.Target target : t.targets) {
                    if (targets.length() > 0) {
                        targets.append(' ');
                    }
                    targets.append(target.packageName);
                }
                out.addRow(new Object[] {"ok", t.id, clean(t.name), t.version, t.state, targets.toString(),
                    clean(t.error)});
            }
        }
        return out;
    }

    /** {@code content query} prints rows as {@code key=value, key=value}: keep values on one line. */
    private static String clean(String s) {
        return s == null ? "" : s.replace('\n', ' ').replace(", ", "; ");
    }

    private String[] install(File source) {
        File copy = new File(getContext().getCacheDir(), "shell-" + System.currentTimeMillis() + ".ple");
        EngineClient engine = Clients.engine(getContext());
        try {
            copy(source, copy);
            final Object[] preview = new Object[2];
            await(new Call() {
                @Override
                public void start(EngineClient e, CountDownLatch done, String path) {
                    e.inspectFile(path, collect(preview, done));
                }
            }, engine, copy.getAbsolutePath());
            if (preview[1] != null) {
                return new String[] {"error", (String) preview[1]};
            }
            Model.InstallPreview p = (Model.InstallPreview) preview[0];
            if (p == null || p.tweak == null) {
                return new String[] {"error", "not a readable tweak package" + issues(p)};
            }
            if (!p.installable) {
                return new String[] {"error", "not installable" + issues(p)};
            }
            if (p.tweak.allTraffic) {
                return new String[] {"error", p.tweak.id + " intercepts all TLS traffic: confirm it on the device "
                    + "(ple install --ui)"};
            }
            final Object[] installed = new Object[2];
            await(new Call() {
                @Override
                public void start(EngineClient e, CountDownLatch done, String path) {
                    e.installFile(path, false, collect(installed, done));
                }
            }, engine, copy.getAbsolutePath());
            if (installed[1] != null) {
                return new String[] {"error", (String) installed[1]};
            }
            return new String[] {"ok", p.tweak.id + " " + p.tweak.version + " installed"};
        } catch (IOException e) {
            return new String[] {"error", e.getMessage()};
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new String[] {"error", "interrupted"};
        } finally {
            copy.delete();
            try {
                engine.getClass().getMethod("close").invoke(engine);
            } catch (Exception ignored) {
                // Not every client holds a connection.
            }
        }
    }

    private interface Call {
        void start(EngineClient e, CountDownLatch done, String path);
    }

    private static void await(Call call, EngineClient e, String path) throws IOException, InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        call.start(e, done, path);
        if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            throw new IOException("the PLE engine did not answer");
        }
    }

    private static <T> EngineClient.Result<T> collect(final Object[] into, final CountDownLatch done) {
        return new EngineClient.Result<T>() {
            @Override
            public void ok(T value) {
                into[0] = value;
                done.countDown();
            }

            @Override
            public void error(String message) {
                into[1] = message == null ? "failed" : message;
                done.countDown();
            }
        };
    }

    private static String issues(Model.InstallPreview p) {
        if (p == null || p.issues == null || p.issues.isEmpty()) {
            return "";
        }
        StringBuilder b = new StringBuilder(":");
        for (String i : p.issues) {
            b.append(' ').append(i).append(';');
        }
        return b.toString();
    }

    private static void copy(File from, File to) throws IOException {
        InputStream in = new FileInputStream(from);
        try {
            OutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
