package net.ple.format.pkg;

import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;

/** Outcome of {@link PackageReader#read}: contents when there were no errors, plus all issues found. */
public final class PackageReadResult {

    private final PackageContents contents;
    private final List<Issue> issues;

    PackageReadResult(PackageContents contents, List<Issue> issues) {
        this.contents = contents;
        this.issues = Collections.unmodifiableList(issues);
    }

    /** Verified contents (caller must close), or {@code null} if any ERROR issue was found. */
    public PackageContents contents() {
        return contents;
    }

    public List<Issue> issues() {
        return issues;
    }

    public boolean isOk() {
        return contents != null;
    }
}
