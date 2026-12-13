package net.ple.engine.root;

import android.content.Context;
import android.content.pm.PackageInfo;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.log.EngineLogImpl;
import net.ple.root.CommandResult;
import net.ple.root.RootShellException;
import net.ple.root.SuDetector;
import net.ple.root.SuSession;
import net.ple.root.SystemFiles;

/**
 * Detects su without asking for root, and opens one long-lived root shell on demand (prompt §6.2). Opening the
 * session is what makes SuperSU/Magisk show the grant dialog, so it happens only when a capability needs root.
 */
public final class RootAccess {

    private static final long PROBE_TIMEOUT_MS = 5000;

    private final Context context;
    private final EngineLogImpl log;
    private SuDetector.Result detection;
    private SuSession session;
    private SystemFiles files;

    public RootAccess(Context context, EngineLogImpl log) {
        this.context = context;
        this.log = log;
    }

    public synchronized SuDetector.Result detect() {
        if (detection == null) {
            detection = SuDetector.detect(new AndroidProbe(), installedPackages());
            log.info("root", "su detection: " + detection);
        }
        return detection;
    }

    /**
     * Opens (once) and verifies the root shell. Retried a few times: su clients that hand over to a root daemon
     * (SuperSU, Magisk, the emulator test su) can fail transiently while the daemon is busy or (re)starting — seen once
     * on API 22 as an immediately closed pipe.
     */
    public synchronized SuSession shell() throws RootShellException {
        RootShellException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                return openShell();
            } catch (RootShellException e) {
                last = e;
                if (e.kind() == RootShellException.Kind.NO_ROOT && !detect().found) {
                    throw e; // no su at all: retrying cannot help
                }
                log.warn("root", "root shell attempt " + attempt + " failed", e);
                try {
                    Thread.sleep(1500L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        throw last;
    }

    private SuSession openShell() throws RootShellException {
        if (session != null) {
            return session;
        }
        SuDetector.Result d = detect();
        if (!d.found) {
            throw new RootShellException(RootShellException.Kind.NO_ROOT, d.reason);
        }
        SuSession s = new SuSession(Collections.singletonList(d.path), new SuSession.CommandListener() {
            @Override
            public void onCommand(String maskedCommand, CommandResult result, long durationMillis,
                    RootShellException.Kind failure) {
                String outcome = failure != null ? failure.toString() : "exit " + result.exitCode();
                log.log(EngineLog.Level.DEBUG, "root", "$ " + maskedCommand + "  [" + outcome + ", "
                        + durationMillis + " ms]", null);
            }
        }, new SuSession.SecretMasker() {
            @Override
            public String mask(String text) {
                return log.mask(text);
            }
        });
        CommandResult id;
        try {
            id = s.runChecked("id", 60000);
        } catch (RootShellException e) {
            s.close();
            throw e;
        }
        if (!id.stdoutText().contains("uid=0")) {
            s.close();
            throw new RootShellException(RootShellException.Kind.NO_ROOT, "su did not give uid 0: " + id);
        }
        session = s;
        return s;
    }

    /** The root shell if it is already open, else {@code null}; never asks for root. */
    public synchronized SuSession existingShell() {
        return session;
    }

    /** Root file helper with an app-private staging directory. */
    public synchronized SystemFiles files() throws RootShellException {
        if (files == null) {
            files = new SystemFiles(shell(), new File(context.getFilesDir(), "ple/staging"), true);
        }
        return files;
    }

    public synchronized void close() {
        if (session != null) {
            session.close();
            session = null;
            files = null;
        }
    }

    private Set<String> installedPackages() {
        Set<String> names = new HashSet<String>();
        try {
            List<PackageInfo> pkgs = context.getPackageManager().getInstalledPackages(0);
            for (PackageInfo p : pkgs) {
                names.add(p.packageName);
            }
        } catch (RuntimeException e) {
            log.warn("root", "cannot list packages", e);
        }
        return names;
    }

    /** Unprivileged environment access for {@link SuDetector}. */
    private static final class AndroidProbe implements SuDetector.Probe {
        @Override
        public boolean isFile(String path) {
            return new File(path).isFile();
        }

        @Override
        public String env(String name) {
            return System.getenv(name);
        }

        @Override
        public String runUnprivileged(List<String> argv, long timeoutMillis) {
            final Process p;
            try {
                p = new ProcessBuilder(argv).redirectErrorStream(true).start();
            } catch (Exception e) {
                return null;
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        InputStream in = p.getInputStream();
                        byte[] buf = new byte[1024];
                        int n;
                        while ((n = in.read(buf)) >= 0 && out.size() < 16384) {
                            out.write(buf, 0, n);
                        }
                    } catch (Exception ignored) {
                        // process killed
                    }
                }
            });
            reader.start();
            try {
                reader.join(Math.min(timeoutMillis, PROBE_TIMEOUT_MS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            boolean finished = !reader.isAlive();
            p.destroy();
            try {
                return finished ? out.toString("UTF-8") : null;
            } catch (java.io.UnsupportedEncodingException e) {
                return null;
            }
        }
    }
}
