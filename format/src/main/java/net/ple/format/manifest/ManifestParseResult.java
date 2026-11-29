package net.ple.format.manifest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;

/** Outcome of {@link ManifestParser#parse}: a manifest when there are no errors, plus all issues found. */
public final class ManifestParseResult {

    private final Manifest manifest;
    private final List<Issue> issues;

    ManifestParseResult(Manifest manifest, List<Issue> issues) {
        this.manifest = manifest;
        this.issues = Collections.unmodifiableList(new ArrayList<Issue>(issues));
    }

    /** The manifest, or {@code null} if any issue is an ERROR. */
    public Manifest manifest() {
        return manifest;
    }

    /** All errors and warnings, in document order. */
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

    /** Errors only. */
    public List<Issue> errors() {
        return filter(Issue.Severity.ERROR);
    }

    /** Warnings only. */
    public List<Issue> warnings() {
        return filter(Issue.Severity.WARNING);
    }

    private List<Issue> filter(Issue.Severity severity) {
        List<Issue> out = new ArrayList<Issue>();
        for (Issue i : issues) {
            if (i.severity() == severity) {
                out.add(i);
            }
        }
        return Collections.unmodifiableList(out);
    }
}
