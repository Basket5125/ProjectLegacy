package net.ple.root;

import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Applies the P:Le managed block to the device hosts file (prompt §5.1): backs up the original once, writes
 * atomically, verifies, flushes DNS caches. Uses the Magisk systemless hosts file when present (then /system is
 * never touched).
 */
public final class HostsInstaller {

    /** Normal hosts file. */
    public static final String SYSTEM_HOSTS = "/system/etc/hosts";
    /** Systemless hosts locations (Magisk 19+, Magisk 15–18 image, Magisk core-only era). */
    public static final List<String> SYSTEMLESS_HOSTS = Collections.unmodifiableList(Arrays.asList(
            "/data/adb/modules/hosts/system/etc/hosts",
            "/sbin/.magisk/img/hosts/system/etc/hosts",
            "/magisk/.core/hosts"));

    private static final String UTF8 = "UTF-8";
    private static final long TIMEOUT = 10000;

    /** Outcome of an apply/remove. */
    public static final class Result {
        public final String target;
        public final boolean changed;
        /** DNS flush and other non-fatal notes, for the engine log. */
        public final List<String> notes;

        Result(String target, boolean changed, List<String> notes) {
            this.target = target;
            this.changed = changed;
            this.notes = Collections.unmodifiableList(notes);
        }
    }

    private final SystemFiles files;
    private final File backupDir;
    private final String systemHosts;
    private final List<String> systemlessCandidates;

    public HostsInstaller(SystemFiles files, File backupDir) {
        this(files, backupDir, SYSTEM_HOSTS, SYSTEMLESS_HOSTS);
    }

    /** Paths injectable for tests. */
    public HostsInstaller(SystemFiles files, File backupDir, String systemHosts, List<String> systemlessCandidates) {
        this.files = files;
        this.backupDir = backupDir;
        this.systemHosts = systemHosts;
        this.systemlessCandidates = systemlessCandidates;
    }

    /** The hosts file that is actually used: systemless if present, else /system/etc/hosts. */
    public String target() throws RootShellException {
        for (String p : systemlessCandidates) {
            if (files.exists(p)) {
                return p;
            }
        }
        return systemHosts;
    }

    /** True if the target is a Magisk systemless hosts file. */
    public boolean isSystemless() throws RootShellException {
        return !target().equals(systemHosts);
    }

    /** Sets the managed block to {@code entries} (host to loopback address). Empty map removes the block. */
    public Result apply(Map<String, String> entries) throws IOException {
        String target = target();
        byte[] original = files.read(target);
        String text = decode(original, target);
        backupOnce(original);
        String updated = HostsFile.apply(text, entries);
        List<String> notes = new ArrayList<String>();
        if (updated.equals(text)) {
            return new Result(target, false, notes);
        }
        files.write(target, updated.getBytes(UTF8), "644");
        notes.addAll(flushDns());
        return new Result(target, true, notes);
    }

    /** Removes the managed block (keeps any other edits made since the backup). */
    public Result removeBlock() throws IOException {
        return apply(Collections.<String, String>emptyMap());
    }

    /** Entries currently in the managed block of the target file. */
    public Map<String, String> currentEntries() throws IOException {
        String target = target();
        return HostsFile.managedEntries(decode(files.read(target), target));
    }

    /** Backup of the hosts file as it was before P:Le first changed it, or {@code null}. */
    public File originalBackup() {
        File f = new File(backupDir, "hosts.orig");
        return f.isFile() ? f : null;
    }

    private void backupOnce(byte[] original) throws IOException {
        File f = new File(backupDir, "hosts.orig");
        if (f.exists()) {
            return;
        }
        if (!backupDir.isDirectory() && !backupDir.mkdirs()) {
            throw new IOException("Cannot create " + backupDir);
        }
        File tmp = new File(backupDir, "hosts.orig.tmp");
        SystemFiles.writeLocal(tmp, original);
        if (!tmp.renameTo(f)) {
            throw new IOException("Cannot store hosts backup " + f);
        }
    }

    /** Best-effort DNS cache flush; returns one note per attempt. Failures are expected on some versions. */
    public List<String> flushDns() {
        List<String> notes = new ArrayList<String>();
        String[] commands = {"ndc resolver flushdefaultif", "ndc resolver flushif wlan0", "ndc resolver flushif rmnet0"};
        for (String c : commands) {
            try {
                CommandResult r = files.shell().run(c, TIMEOUT);
                notes.add(c + ": " + (r.stdout().isEmpty() ? "exit " + r.exitCode() : r.stdoutText()));
            } catch (RootShellException e) {
                notes.add(c + ": " + e.getMessage());
            }
        }
        return notes;
    }

    /** Hosts files are ASCII in practice; refuse anything that would not survive a UTF-8 round trip. */
    private static String decode(byte[] bytes, String path) throws IOException {
        try {
            String s = new String(bytes, UTF8);
            if (!Arrays.equals(s.getBytes(UTF8), bytes)) {
                throw new IOException(path + " is not valid UTF-8; refusing to edit it");
            }
            return s;
        } catch (UnsupportedEncodingException e) {
            throw new IOException("UTF-8 unsupported: " + e);
        }
    }
}
