package net.ple.format.repo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;

/** Outcome of {@link RepoIndex#parse}: the index ({@code null} on any error) and every issue found. */
public final class RepoIndexParseResult {

    private final RepoIndex index;
    private final List<Issue> issues;

    RepoIndexParseResult(RepoIndex index, List<Issue> issues) {
        this.index = index;
        this.issues = Collections.unmodifiableList(new ArrayList<Issue>(issues));
    }

    /** The index, or {@code null} if there were errors. */
    public RepoIndex index() {
        return index;
    }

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
}
