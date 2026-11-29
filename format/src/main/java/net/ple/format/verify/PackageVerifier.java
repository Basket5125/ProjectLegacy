package net.ple.format.verify;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParseResult;
import net.ple.format.manifest.ManifestParser;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.SignatureVerifier;
import net.ple.format.sign.TrustStore;

/**
 * Full package verification in the order of format spec §5.1: ZIP and path rules, CHECKSUMS and file hashes,
 * DEX header, manifest, signature. Stops at the first failing stage (later stages would only add noise),
 * except that manifest warnings are always reported.
 *
 * <p>Installability on a concrete device (§5.2) is a separate step: {@code Installability.check}.
 */
public final class PackageVerifier {

    private PackageVerifier() {
    }

    public static VerificationReport verify(File file, TrustStore trust) throws IOException {
        if (trust == null) {
            throw new IllegalArgumentException("trust must not be null (use TrustStore.EMPTY)");
        }
        PackageReadResult read = PackageReader.read(file);
        if (!read.isOk()) {
            return new VerificationReport(read.issues(), null, null);
        }
        PackageContents contents = read.contents();
        try {
            List<Issue> issues = new ArrayList<Issue>(read.issues());
            ManifestParseResult parsed = ManifestParser.parse(contents.manifestBytes());
            issues.addAll(parsed.issues());
            if (parsed.hasErrors()) {
                return new VerificationReport(issues, null, null);
            }
            SignatureStatus status = SignatureVerifier.verify(contents, trust);
            if (status.kind() == SignatureStatus.Kind.INVALID) {
                issues.add(Issue.error("SIGNATURE", "signature-invalid", status.toString()));
            }
            return new VerificationReport(issues, parsed.manifest(), status);
        } finally {
            contents.close();
        }
    }
}
