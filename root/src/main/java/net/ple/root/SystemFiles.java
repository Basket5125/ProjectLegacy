package net.ple.root;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Root file operations on protected paths ({@code /system}, {@code /data/adb}) through a {@link RootShell}, with
 * remount handling and atomic replacement. Content is staged in the app's private work directory, then copied with
 * {@code cat} (Android 2.3 toolbox has no {@code cp}), and renamed over the target ({@code mv} within one
 * directory is atomic). Every write is verified by reading the file back.
 */
public final class SystemFiles {

    private static final long TIMEOUT = 20000;

    private final RootShell shell;
    private final File workDir;
    private final boolean chownRoot;

    /**
     * @param workDir app-private directory for staging (root reads and writes it)
     * @param chownRoot set owner root:root on written files (false only in JVM tests that run as a normal user)
     */
    public SystemFiles(RootShell shell, File workDir, boolean chownRoot) {
        this.shell = shell;
        this.workDir = workDir;
        this.chownRoot = chownRoot;
    }

    public RootShell shell() {
        return shell;
    }

    /**
     * Current mounts. If {@code /proc/mounts} is unreadable (never on Android; on JVM test hosts without procfs)
     * the table is empty and no remount is attempted — a later write then fails with a clear error.
     */
    public MountTable mounts() throws RootShellException {
        CommandResult r = shell.run("cat /proc/mounts", TIMEOUT);
        return MountTable.parse(r.isSuccess() ? r.stdoutText() : "");
    }

    /**
     * Existence check via {@code ls}: the Android 2.3 shell has no {@code [}/{@code test} (verified on API 10:
     * "[: not found"), while toolbox {@code ls} exits non-zero for a missing path on every version.
     */
    public boolean exists(String path) throws RootShellException {
        return shell.run("ls -d " + Shell.quote(path) + " >/dev/null 2>&1", TIMEOUT).isSuccess();
    }

    /** Reads a file as root. */
    public byte[] read(String path) throws IOException {
        File tmp = stagingFile("read");
        try {
            shell.runChecked("cat " + Shell.quote(path) + " > " + Shell.quote(tmp.getPath()) + " && chmod 644 "
                    + Shell.quote(tmp.getPath()), TIMEOUT);
            return readLocal(tmp);
        } finally {
            deleteStaging(tmp);
        }
    }

    /**
     * Atomically replaces (or creates) {@code path} with {@code data}, mode {@code mode} (e.g. {@code "644"}),
     * owner root:root. Remounts the containing filesystem read-write if needed and read-only again afterwards.
     */
    public void write(String path, byte[] data, String mode) throws IOException {
        checkMode(mode);
        File tmp = stagingFile("write");
        writeLocal(tmp, data);
        Remount remount = ensureWritable(path);
        try {
            String next = path + ".ple-new";
            StringBuilder cmd = new StringBuilder()
                    .append("cat ").append(Shell.quote(tmp.getPath())).append(" > ").append(Shell.quote(next))
                    .append(" && chmod ").append(mode).append(' ').append(Shell.quote(next));
            if (chownRoot) {
                // Toolbox on 2.3 understands "0.0"; toybox/busybox understand both forms.
                cmd.append(" && { chown 0.0 ").append(Shell.quote(next)).append(" 2>/dev/null || chown 0:0 ")
                        .append(Shell.quote(next)).append("; }");
            }
            cmd.append(" && mv ").append(Shell.quote(next)).append(' ').append(Shell.quote(path));
            CommandResult r = shell.run(cmd.toString(), TIMEOUT);
            if (!r.isSuccess()) {
                shell.run("rm " + Shell.quote(next), TIMEOUT);
                throw new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                        "Cannot write " + path + ": " + r.stderrText() + hint(r.stderrText()), r, null);
            }
            if (!Arrays.equals(read(path), data)) {
                throw new IOException("Verification failed: " + path + " differs from what was written");
            }
        } finally {
            deleteStaging(tmp);
            remount.restore();
        }
    }

    /** What the user can do about a system partition that refuses writes even to root (S-ON, dm-verity, full). */
    static String hint(String error) {
        return error.contains("I/O error") || error.contains("No space left") || error.contains("Read-only")
                || error.contains("Operation not permitted")
                ? " (this phone does not let PLE write to the system partition: turn on \"Use VPN mode even with"
                        + " root\" in Settings)" : "";
    }

    /** Deletes {@code path} if it exists (remounting if needed). */
    public void delete(String path) throws IOException {
        if (!exists(path)) {
            return;
        }
        Remount remount = ensureWritable(path);
        try {
            shell.runChecked("rm " + Shell.quote(path), TIMEOUT);
        } finally {
            remount.restore();
        }
    }

    /** A remount done by {@link #ensureWritable}; {@link #restore} puts the filesystem back to read-only. */
    public final class Remount {
        private final MountTable.Mount mount;

        Remount(MountTable.Mount mount) {
            this.mount = mount;
        }

        /** True if the filesystem was read-only and has been remounted. */
        public boolean changed() {
            return mount != null;
        }

        /** Best effort: a failure to remount read-only is not fatal (the next reboot restores it). */
        public void restore() {
            if (mount == null) {
                return;
            }
            for (String c : remountCommands(mount, "ro")) {
                try {
                    if (shell.run(c, TIMEOUT).isSuccess() && mounts().mountFor(mount.mountPoint).isReadOnly()) {
                        return;
                    }
                } catch (RootShellException e) {
                    return;
                }
            }
        }
    }

    /** Makes the filesystem holding {@code path} writable. */
    public Remount ensureWritable(String path) throws RootShellException {
        MountTable.Mount m = mounts().mountFor(path);
        if (m == null || !m.isReadOnly()) {
            return new Remount(null);
        }
        List<String> tried = new ArrayList<String>();
        for (String c : remountCommands(m, "rw")) {
            CommandResult r = shell.run(c, TIMEOUT);
            tried.add(c + " -> " + r.exitCode() + (r.stderr().isEmpty() ? "" : " " + r.stderrText()));
            MountTable.Mount now = mounts().mountFor(path);
            if (now != null && !now.isReadOnly()) {
                return new Remount(m);
            }
        }
        throw new RootShellException(RootShellException.Kind.COMMAND_FAILED,
                "Cannot remount " + m.mountPoint + " read-write; tried: " + tried);
    }

    /**
     * Remount variants, most portable first. Android 2.3 toolbox needs device, type and directory; 4.x accepts
     * {@code mount -o remount,rw /system}; some ROMs only ship busybox.
     */
    static List<String> remountCommands(MountTable.Mount m, String mode) {
        String mp = Shell.quote(m.mountPoint);
        String dev = Shell.quote(m.device);
        List<String> out = new ArrayList<String>();
        out.add("mount -o remount," + mode + " " + mp);
        out.add("mount -o " + mode + ",remount " + mp);
        out.add("mount -o remount," + mode + " -t " + m.type + " " + dev + " " + mp);
        out.add("toolbox mount -o remount," + mode + " -t " + m.type + " " + dev + " " + mp);
        out.add("busybox mount -o remount," + mode + " " + mp);
        return out;
    }

    private File stagingFile(String purpose) throws IOException {
        if (!workDir.isDirectory() && !workDir.mkdirs()) {
            throw new IOException("Cannot create " + workDir);
        }
        return File.createTempFile("ple-" + purpose + "-", ".tmp", workDir);
    }

    private void deleteStaging(File f) {
        if (f.exists() && !f.delete()) {
            try {
                shell.run("rm " + Shell.quote(f.getPath()), TIMEOUT); // created by root: app may not own it
            } catch (RootShellException ignored) {
                // Leftover staging file in the private dir is harmless.
            }
        }
    }

    static byte[] readLocal(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    static void writeLocal(File f, byte[] data) throws IOException {
        OutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }

    private static void checkMode(String mode) {
        if (!mode.matches("[0-7]{3,4}")) {
            throw new IllegalArgumentException("Bad mode " + mode);
        }
    }
}
