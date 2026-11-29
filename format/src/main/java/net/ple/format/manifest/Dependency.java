package net.ple.format.manifest;

import net.ple.format.version.VersionRange;

/** Entry of {@code depends} (spec §2.7). */
public final class Dependency {

    /** Prefix of virtual package names (spec §2.8). */
    public static final String VIRTUAL_PREFIX = "virtual:";

    private final String id;
    private final VersionRange range;

    /** @param range {@link VersionRange#ANY} when absent; must be ANY for virtual ids */
    public Dependency(String id, VersionRange range) {
        this.id = Lists.require(id, "id");
        this.range = Lists.require(range, "range");
    }

    /** Package id or {@code virtual:<name>}. */
    public String id() {
        return id;
    }

    public boolean isVirtual() {
        return id.startsWith(VIRTUAL_PREFIX);
    }

    public VersionRange range() {
        return range;
    }

    @Override
    public String toString() {
        return id + (range == VersionRange.ANY ? "" : " " + range);
    }
}
