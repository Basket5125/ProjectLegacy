package net.ple.format.resolve;

import java.util.Collections;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;

/** Stock {@link CandidateFilter}s. */
public final class CandidateFilters {

    private static final CandidateFilter ACCEPT_ALL = new CandidateFilter() {
        @Override
        public List<Issue> rejectReasons(Manifest manifest) {
            return Collections.emptyList();
        }
    };

    private CandidateFilters() {
    }

    /** Accepts every package (tests, desktop tooling). */
    public static CandidateFilter acceptAll() {
        return ACCEPT_ALL;
    }
}
