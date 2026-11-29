package net.ple.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Set;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.TrustStore;
import net.ple.format.verify.PackageVerifier;
import net.ple.format.verify.VerificationReport;

/**
 * {@code ple verify}: full verification (spec §5.1). Exit 0 only for an acceptable package: TRUSTED by one of
 * the {@code --trust} keys, or — with {@code --allow-untrusted} (developer-mode semantics) — unsigned / unknown key.
 */
final class VerifyCommand implements Command {

    @Override
    public String name() {
        return "verify";
    }

    @Override
    public String summary() {
        return "verify a .ple package (structure, checksums, manifest, signature)";
    }

    @Override
    public String usage() {
        return "<file.ple> [--trust <key.pub>]... [--allow-untrusted]";
    }

    @Override
    public Set<String> flags() {
        return Collections.singleton("trust");
    }

    static final class Outcome {
        final VerificationReport report;

        Outcome(VerificationReport report) {
            this.report = report;
        }
    }

    static Outcome check(Path file, TrustStore trust, PrintStream err) throws CliException {
        if (!Files.isRegularFile(file)) {
            throw new CliException(Main.NO_INPUT, "no such package: " + file);
        }
        try {
            VerificationReport report = PackageVerifier.verify(file.toFile(), trust);
            Manifests.printIssues(file.toString(), report.issues(), err);
            return new Outcome(report);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path file;
        try {
            args.checkFlags(Collections.singleton("allow-untrusted"));
            file = Paths.get(args.positional(1).get(0));
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple verify " + usage());
        }
        TrustStore trust = Keys.trust(args.all("trust"));
        VerificationReport report = check(file, trust, err).report;
        boolean allowUntrusted = args.flag("allow-untrusted");
        if (report.hasErrors()) {
            out.println("FAIL " + file);
            return Main.VERIFY_FAILED;
        }
        SignatureStatus sig = report.signature();
        out.println("package:   " + report.manifest());
        out.println("signature: " + describe(sig));
        if (report.isAcceptable(false)) {
            out.println("OK");
            return Main.OK;
        }
        if (report.isAcceptable(allowUntrusted)) {
            out.println("OK (untrusted: accepted only in developer mode)");
            return Main.OK;
        }
        out.println("FAIL: signature not trusted (pass --trust <key.pub>, or --allow-untrusted for development)");
        return Main.VERIFY_FAILED;
    }

    static String describe(SignatureStatus s) {
        switch (s.kind()) {
            case TRUSTED:
                return "trusted, key " + s.keyId() + " (" + s.label() + ")";
            case UNKNOWN_KEY:
                return "valid format, UNKNOWN key " + s.keyId();
            case UNSIGNED:
                return "UNSIGNED";
            default:
                return "INVALID: " + s.reason();
        }
    }
}
