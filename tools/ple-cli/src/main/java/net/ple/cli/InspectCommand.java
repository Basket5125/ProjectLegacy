package net.ple.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.ple.format.manifest.Conflict;
import net.ple.format.manifest.Dependency;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.Setting;
import net.ple.format.manifest.Target;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.sign.TrustStore;
import net.ple.format.verify.VerificationReport;

/** {@code ple inspect}: human-readable summary of a package — what it intercepts, needs and who signed it. */
final class InspectCommand implements Command {

    @Override
    public String name() {
        return "inspect";
    }

    @Override
    public String summary() {
        return "show what a .ple package contains and intercepts";
    }

    @Override
    public String usage() {
        return "<file.ple> [--trust <key.pub>]...";
    }

    @Override
    public Set<String> flags() {
        return Collections.singleton("trust");
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        String file;
        try {
            args.checkFlags(Collections.<String>emptySet());
            file = args.positional(1).get(0);
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple inspect " + usage());
        }
        TrustStore trust = Keys.trust(args.all("trust"));
        VerificationReport report = VerifyCommand.check(Paths.get(file), trust, err).report;
        Manifest m = report.manifest();
        if (m == null) {
            out.println("FAIL: package is not valid; see errors above");
            return Main.VERIFY_FAILED;
        }
        out.println(m.name() + "  (" + m.id() + " " + m.version() + ")");
        out.println("author:     " + m.author().name() + (m.author().contact() != null ? " <" + m.author().contact() + ">" : ""));
        if (!m.description().isEmpty()) {
            out.println("about:      " + m.description());
        }
        out.println("signature:  " + VerifyCommand.describe(report.signature()));
        out.println("android:    " + m.android() + ", tweak SDK " + m.sdkVersion());
        out.println("entryPoint: " + m.entryPoint());
        out.println("intercepts:");
        for (InterceptRule r : m.intercept()) {
            out.println("  " + r.mode().json() + "  " + r.schemes() + " " + r.host() + " ports " + r.ports()
                    + " paths " + r.paths() + (r.extendsId() != null ? " extends " + r.extendsId() : ""));
        }
        list(out, "requires", m.requires());
        list(out, "optional", m.optional());
        if (!m.depends().isEmpty()) {
            out.println("depends:");
            for (Dependency d : m.depends()) {
                out.println("  " + d);
            }
        }
        if (!m.conflicts().isEmpty()) {
            out.println("conflicts:");
            for (Conflict c : m.conflicts()) {
                out.println("  " + c.id() + (c.range() != null ? " " + c.range() : " (all versions)"));
            }
        }
        list(out, "provides", m.provides());
        if (!m.targets().isEmpty()) {
            out.println("targets:");
            for (Target t : m.targets()) {
                out.println("  " + t.packageName() + versionCodes(t));
            }
        }
        if (!m.settings().isEmpty()) {
            out.println("settings:");
            for (Setting s : m.settings()) {
                out.println("  " + s.key() + " (" + s.type().json() + (s.required() ? ", required" : "") + ")  "
                        + s.label());
            }
        }
        if (m.remote().allowed()) {
            out.println("remote:     ALLOWED" + (m.remote().defaultEndpoint() != null
                    ? " via " + m.remote().defaultEndpoint() + " pins " + m.remote().pins() : ""));
        }
        files(Paths.get(file).toFile(), out);
        return report.hasErrors() ? Main.VERIFY_FAILED : Main.OK;
    }

    private static void list(PrintStream out, String label, List<String> values) {
        if (!values.isEmpty()) {
            out.printf("%-11s %s%n", label + ":", String.join(", ", values));
        }
    }

    private static String versionCodes(Target t) {
        if (t.minVersionCode() == null && t.maxVersionCode() == null) {
            return "";
        }
        return " versionCode " + (t.minVersionCode() != null ? t.minVersionCode() : "*") + ".."
                + (t.maxVersionCode() != null ? t.maxVersionCode() : "*");
    }

    private static void files(java.io.File file, PrintStream out) throws CliException {
        try {
            PackageReadResult r = PackageReader.read(file);
            if (!r.isOk()) {
                return;
            }
            try (PackageContents c = r.contents()) {
                out.println("files:");
                for (String path : c.files()) {
                    out.println("  " + c.checksums().sha256(path).substring(0, 16) + "…  " + path);
                }
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + file + ": " + e.getMessage(), e);
        }
    }
}
