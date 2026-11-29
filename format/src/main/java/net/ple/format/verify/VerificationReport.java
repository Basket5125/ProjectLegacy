package net.ple.format.verify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.sign.SignatureStatus;

/** Outcome of {@link PackageVerifier#verify}. */
public final class VerificationReport {

    private final List<Issue> issues;
    private final Manifest manifest;
    private final SignatureStatus signature;

    VerificationReport(List<Issue> issues, Manifest manifest, SignatureStatus signature) {
        this.issues = Collections.unmodifiableList(new ArrayList<Issue>(issues));
        this.manifest = manifest;
        this.signature = signature;
    }

    /** All problems found, errors and warnings. */
    public List<Issue> issues() {
        return issues;
    }

    public boolean hasErrors() {
        for (Issue i : issues) {
            if (i.isError()) {
                return true;
            }
        }
        return false;
    }

    /** Parsed manifest, or {@code null} if verification failed before or at the manifest stage. */
    public Manifest manifest() {
        return manifest;
    }

    /** Signature status, or {@code null} if verification failed before the signature stage. */
    public SignatureStatus signature() {
        return signature;
    }

    /**
     * True if the package may be installed under the given policy: no errors, and a TRUSTED signature unless
     * {@code developerMode} (then UNKNOWN_KEY and UNSIGNED are accepted too). INVALID never passes.
     */
    public boolean isAcceptable(boolean developerMode) {
        if (hasErrors() || signature == null) {
            return false;
        }
        switch (signature.kind()) {
            case TRUSTED:
                return true;
            case UNKNOWN_KEY:
            case UNSIGNED:
                return developerMode;
            default:
                return false;
        }
    }
}
