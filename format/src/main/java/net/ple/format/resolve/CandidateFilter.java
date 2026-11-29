package net.ple.format.resolve;

import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;

/**
 * Decides whether a package version may be installed or enabled on this device. The app passes an
 * implementation wrapping {@code Installability.check(manifest, deviceProfile)} (format spec §5.2).
 * Packages that stay enabled and unchanged are not re-checked.
 */
public interface CandidateFilter {

    /** Problems preventing use of {@code manifest}; a candidate is rejected if any returned issue is an ERROR. */
    List<Issue> rejectReasons(Manifest manifest);
}
