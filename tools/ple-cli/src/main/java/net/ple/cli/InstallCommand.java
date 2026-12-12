package net.ple.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * {@code ple install}: like {@code adb install}, for tweaks. Builds and packs a project directory first if given one,
 * pushes the package to the device and installs it through the PLE manager's shell-only provider. With
 * {@code --ui} (or on devices without the {@code content} tool) it opens the on-device installer instead.
 */
final class InstallCommand implements Command {

    private static final String REMOTE = "/data/local/tmp/ple-install.ple";
    private static final String PROVIDER = "content://net.ple.manager.shell/install?path=" + REMOTE;

    @Override
    public String name() {
        return "install";
    }

    @Override
    public String summary() {
        return "install a tweak on a device over adb (like adb install)";
    }

    @Override
    public String usage() {
        return "<file.ple | dir> [--serial <serial>] [--key <secret.key>] [--android-home <sdk>] [--ui]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("serial", "key", "android-home"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path input;
        try {
            args.checkFlags(new HashSet<>(Arrays.asList("ui")));
            input = Paths.get(args.positional(1).get(0));
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple install " + usage());
        }
        Path ple = Files.isDirectory(input) ? buildAndPack(input, args, out, err) : input;
        if (!Files.isRegularFile(ple) || !ple.toString().endsWith(".ple")) {
            throw new CliException(Main.NO_INPUT, "not a .ple file: " + ple);
        }
        String adb = adb(args.value("android-home"));
        List<String> device = new ArrayList<>();
        device.add(adb);
        if (args.value("serial") != null) {
            device.add("-s");
            device.add(args.value("serial"));
        }

        exec(cat(device, "push", ple.toString(), REMOTE), out, err, true);
        exec(cat(device, "shell", "chmod 644 " + REMOTE), out, err, true);
        if (args.flag("ui")) {
            return openInstaller(device, out, err);
        }
        String result = exec(cat(device, "shell", "content query --uri '" + PROVIDER + "'"), out, err, false);
        if (result.contains("status=ok")) {
            exec(cat(device, "shell", "rm -f " + REMOTE), out, err, false);
            out.println("Success: " + message(result));
            return Main.OK;
        }
        if (result.contains("status=error")) {
            exec(cat(device, "shell", "rm -f " + REMOTE), out, err, false);
            throw new CliException(Main.VERIFY_FAILED, "Failure: " + message(result));
        }
        // No `content` tool (Android < 4.1) or an older PLE manager: fall back to the on-device installer.
        err.println("ple install: silent install unavailable (" + result.trim() + "); opening the installer");
        return openInstaller(device, out, err);
    }

    private int openInstaller(List<String> device, PrintStream out, PrintStream err) throws CliException {
        exec(cat(device, "shell", "am start -a android.intent.action.VIEW -d file://" + REMOTE
                + " -n net.ple.manager/.InstallActivity"), out, err, true);
        out.println("Opened the PLE installer on the device: confirm there.");
        return Main.OK;
    }

    private static Path buildAndPack(Path dir, Args args, PrintStream out, PrintStream err) throws CliException {
        List<String> build = new ArrayList<>(Arrays.asList(dir.toString()));
        if (args.value("android-home") != null) {
            build.add("--android-home");
            build.add(args.value("android-home"));
        }
        List<String> pack = new ArrayList<>(Arrays.asList(dir.toString()));
        if (args.value("key") != null) {
            pack.add("--key");
            pack.add(args.value("key"));
        }
        BuildCommand b = new BuildCommand();
        PackCommand p = new PackCommand();
        try {
            if (b.run(Args.parse(build.toArray(new String[0]), b.flags()), out, err) != Main.OK) {
                throw new CliException(Main.SOFTWARE, "build failed");
            }
            if (p.run(Args.parse(pack.toArray(new String[0]), p.flags()), out, err) != Main.OK) {
                throw new CliException(Main.SOFTWARE, "pack failed");
            }
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage());
        }
        net.ple.format.manifest.Manifest m = Manifests.load(dir, false, err);
        return BuildCommand.outputDir(dir).resolve(m.id() + "-" + m.version() + ".ple");
    }

    /** {@code adb} from the SDK if one is configured, else from PATH. */
    private static String adb(String explicitHome) {
        String home = explicitHome != null ? explicitHome : System.getenv("ANDROID_HOME");
        if (home == null) {
            home = System.getenv("ANDROID_SDK_ROOT");
        }
        if (home != null) {
            Path p = Paths.get(home, "platform-tools", "adb");
            if (Files.isExecutable(p)) {
                return p.toString();
            }
        }
        return "adb";
    }

    private static String message(String row) {
        int i = row.indexOf("message=");
        return i < 0 ? row.trim() : row.substring(i + "message=".length()).trim();
    }

    private static List<String> cat(List<String> base, String... more) {
        List<String> l = new ArrayList<>(base);
        l.addAll(Arrays.asList(more));
        return l;
    }

    private static String exec(List<String> cmd, PrintStream out, PrintStream err, boolean mustSucceed)
            throws CliException {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                }
            }
            if (!p.waitFor(180, TimeUnit.SECONDS)) {
                p.destroy();
                throw new CliException(Main.IO_ERR, "timed out: " + String.join(" ", cmd));
            }
            String text = buf.toString("UTF-8");
            if (mustSucceed && p.exitValue() != 0) {
                throw new CliException(Main.IO_ERR, String.join(" ", cmd.subList(1, cmd.size())) + " failed: "
                        + text.trim());
            }
            return text;
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot run adb: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CliException(Main.IO_ERR, "interrupted", e);
        }
    }
}
