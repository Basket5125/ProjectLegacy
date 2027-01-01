package net.ple.tweaks.zygote;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import net.ple.sdk.RootAccess;

/**
 * The files in /system that let a jar of a tweak run in the zygote. Several tweaks can share them. Each is written
 * beside its place, read back and then renamed, so that the phone has a whole file at every moment. app_process comes last, and only after the changed copy has run a harmless command: without
 * it Android does not start.
 */
public final class SystemPart {
    static final String PROGRAM = "/system/bin/app_process";
    static final String COPY = PROGRAM + ".ple-orig";
    private static final String NEW = PROGRAM + ".ple-new";
    private static final String LIBRARY = "/system/lib/libP.so";
    /** Written by Start.java, gone after a restart: the MD5 of the jar that runs. */
    private static final String RUNNING = "/dev/.ple-zygote.";
    private static final String VERSION = "ple-zygote-version=";
    private static final long TIMEOUT = 30000L;
    /** One for all tweaks: each has a copy of this class, but equal interned strings are one object everywhere. */
    private static final Object LOCK = "net.ple.zygote.SystemPart".intern();

    private final RootAccess root;
    private final File work;

    public SystemPart(RootAccess root, File work) {
        this.root = root;
        this.work = work;
    }

    private String run(String command) throws IOException {
        RootAccess.Result r = root.run(command, TIMEOUT);
        if (r.exitCode != 0) {
            throw new IOException("failed: " + command + ": " + r.stderr + r.stdout);
        }
        return r.stdout == null ? "" : r.stdout;
    }

    public boolean exists(String path) throws IOException {
        return root.run("ls -d " + path + " > /dev/null 2>&1", TIMEOUT).exitCode == 0;
    }

    public byte[] read(String path) throws IOException {
        if (!exists(path)) {
            return new byte[0];
        }
        File copy = new File(work, "read.tmp");
        run("cat " + path + " > '" + copy + "' && chmod 666 '" + copy + "'");
        try {
            return bytes(new FileInputStream(copy));
        } finally {
            copy.delete();
        }
    }

    public static byte[] bytes(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0;) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Makes {@code path} out of {@code data}; the caller renames it. */
    private void beside(String path, byte[] data, String owner, String mode, String label) throws IOException {
        File copy = new File(work, "write.tmp");
        FileOutputStream out = new FileOutputStream(copy);
        try {
            out.write(data);
        } finally {
            out.close();
        }
        try {
            run("cat '" + copy + "' > " + path + " && chown " + owner + " " + path + " && chmod " + mode + " " + path);
        } finally {
            copy.delete();
        }
        if (label != null) {
            run("chcon " + label + " " + path);
        }
        if (!Arrays.equals(read(path), data)) {
            throw new IOException(path + " is not what was written");
        }
    }

    public boolean write(String path, byte[] data) throws IOException {
        if (Arrays.equals(read(path), data)) {
            return false;
        }
        beside(path + ".ple-new", data, "0.0", "644", null);
        run("mv " + path + ".ple-new " + path);
        return true;
    }

    public void delete(String path) throws IOException {
        run("rm '" + path + "' 2>/dev/null; true");
    }

    public interface Step {
        void run() throws IOException;
    }

    public void writable(Step step) throws IOException {
        String mount = null;
        for (String line : run("cat /proc/mounts").split("\n")) {
            String[] w = line.split(" ");
            if (w.length > 3 && w[1].equals("/system")) {
                mount = line;
            }
        }
        boolean readOnly = mount != null && ("," + mount.split(" ")[3] + ",").contains(",ro,");
        String device = mount == null ? "" : mount.split(" ")[0];
        if (readOnly && root.run("mount -o remount,rw /system", TIMEOUT).exitCode != 0) {
            run("mount -o remount,rw " + device + " /system");
        }
        try {
            step.run();
        } finally {
            root.run("sync", TIMEOUT);
            if (readOnly && root.run("mount -o remount,ro /system 2>/dev/null", TIMEOUT).exitCode != 0) {
                root.run("mount -o remount,ro " + device + " /system", TIMEOUT); // If not, the next restart does it.
            }
        }
    }

    /** The label that SELinux needs for the program, null on phones without SELinux. */
    private String label() throws IOException {
        for (String w : root.run("ls -Z " + PROGRAM, TIMEOUT).stdout.split("\\s+")) {
            if (w.matches("u:object_r:[a-z_]+:s0")) {
                return w;
            }
        }
        return null;
    }

    /**
     * Installs /system/framework/ple-NAME.jar and what starts it. {@code before} runs while /system is writable, ahead
     * of everything else; {@code trial} may be null, or a class of the jar with a main method that must print "self-test passed".
     *
     * @return true when the phone has to be restarted before apps get the new part
     */
    public boolean install(final String name, final byte[] library, final byte[] jar, final String trial,
            final Step before) throws IOException {
        synchronized (LOCK) {
            return installAlone(name, library, jar, trial, before);
        }
    }

    private boolean installAlone(final String name, final byte[] library, final byte[] jar, final String trial,
            final Step before) throws IOException {
        final byte[] now = read(PROGRAM);
        final boolean patched = ElfPatch.isPatched(now);
        final byte[] changed = patched ? now : ElfPatch.patch(now);
        writable(new Step() {
            @Override
            public void run() throws IOException {
                before.run();
                if (version(read(LIBRARY)) < version(library)) {
                    write(LIBRARY, library);
                }
                final byte[] old = read(jar(name));
                write(jar(name), jar);
                if (trial != null && !Arrays.equals(old, jar)) {
                    String said = root.run("CLASSPATH=" + jar(name) + " " + PROGRAM + " /system/bin " + trial + " 2>&1",
                            TIMEOUT).stdout;
                    if (said == null || !said.contains("self-test passed")) {
                        SystemPart.this.run("rm " + jar(name));
                        throw new IOException("the trial run failed on this phone, so nothing was replaced: " + said);
                    }
                }
                if (!patched) {
                    String label = label();
                    beside(COPY, now, "0.2000", "755", label);
                    beside(NEW, changed, "0.2000", "755", label);
                    try {
                        check();
                        SystemPart.this.run("mv " + NEW + " " + PROGRAM);
                    } finally {
                        SystemPart.this.run("rm " + NEW + " 2>/dev/null; true");
                    }
                }
            }
        });
        return !md5(jar).equals(new String(read(RUNNING + name), "US-ASCII").trim());
    }

    private static String jar(String name) {
        return "/system/framework/ple-" + name + ".jar";
    }

    /** The number in ple_zygote_version of native/hook.c, 0 when there is none. */
    static int version(byte[] library) throws IOException {
        String s = new String(library, "ISO-8859-1");
        int at = s.indexOf(VERSION);
        return at < 0 ? 0 : Integer.parseInt(s.substring(at + VERSION.length(), at + VERSION.length() + 4));
    }

    static String md5(byte[] data) throws IOException {
        try {
            return String.format("%032x", new BigInteger(1, MessageDigest.getInstance("MD5").digest(data)));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e.toString());
        }
    }

    /** Runs "am" without arguments through the changed program: it loads the same libraries as at the start of Android. */
    private void check() throws IOException {
        RootAccess.Result r = root.run("CLASSPATH=/system/framework/am.jar " + NEW
                + " /system/bin com.android.commands.am.Am 2>&1", TIMEOUT);
        if (r.stdout == null || !r.stdout.contains("usage: am")) {
            throw new IOException("the changed app_process does not run on this phone, so nothing was replaced: " + r.stdout);
        }
    }

    /** {@code before} should remove the file that turns the part on, so that apps started from here on do without it. */
    public void remove(String name, Step before) throws IOException {
        synchronized (LOCK) {
            removeAlone(name, before);
        }
    }

    private void removeAlone(final String name, final Step before) throws IOException {
        final byte[] now = read(PROGRAM);
        final byte[] copy = read(COPY);
        writable(new Step() {
            @Override
            public void run() throws IOException {
                before.run();
                // What runs keeps the file open; only the name goes.
                delete(jar(name));
                delete("/data/dalvik-cache/system@framework@ple-" + name + ".jar@classes.dex");
                if (exists("/system/framework/ple-*.jar")) {
                    return; // Another tweak needs the rest.
                }
                if (ElfPatch.isPatched(now)) {
                    if (!Arrays.equals(ElfPatch.patch(copy), now)) {
                        throw new IOException(COPY + " does not belong to this app_process; it stays as it is, without effect");
                    }
                    beside(NEW, copy, "0.2000", "755", label());
                    SystemPart.this.run("mv " + NEW + " " + PROGRAM);
                }
                delete(LIBRARY);
                delete(COPY);
            }
        });
    }
}
