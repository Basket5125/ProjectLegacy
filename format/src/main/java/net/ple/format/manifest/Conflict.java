package net.ple.format.manifest;

import net.ple.format.version.Version;
import net.ple.format.version.VersionRange;

/** Entry of {@code conflicts}. */
public final class Conflict {

    private final String id;
    private final VersionRange range;

    /** @param range {@code null} means every version of {@code id}, prereleases included */
    public Conflict(String id, VersionRange range) {
        this.id = Lists.require(id, "id");
        this.range = range;
    }

    /** Package id or {@code virtual:<name>}. */
    public String id() {
        return id;
    }

    /** Range, or {@code null} for "all versions". */
    public VersionRange range() {
        return range;
    }

    /** True if a package {@code id} at {@code version} is covered by this conflict. */
    public boolean covers(Version version) {
        return range == null || range.isSatisfiedBy(version);
    }
}
