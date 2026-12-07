package net.ple.format.repo;

import net.ple.format.manifest.Conflict;
import net.ple.format.manifest.Dependency;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;

/** One package offered by a repository (spec §7.1). */
public final class RepoEntry {

    private final Manifest manifest;
    private final String url;
    private final long size;
    private final String sha256;
    private final String iconUrl;
    private final String iconSha256;

    public RepoEntry(Manifest manifest, String url, long size, String sha256) {
        this(manifest, url, size, sha256, null, null);
    }

    /** With an optional list icon (spec §7.1 {@code icon}/{@code iconSha256}); both null or both set. */
    public RepoEntry(Manifest manifest, String url, long size, String sha256, String iconUrl, String iconSha256) {
        this.manifest = manifest;
        this.url = url;
        this.size = size;
        this.sha256 = sha256;
        this.iconUrl = iconSha256 != null ? iconUrl : null;
        this.iconSha256 = iconUrl != null ? iconSha256 : null;
    }

    /** Icon URL as written in the index (relative or absolute), or null if the entry has no icon. */
    public String iconUrl() {
        return iconUrl;
    }

    /** Lower-case hex SHA-256 of the icon PNG, or null. */
    public String iconSha256() {
        return iconSha256;
    }

    public Manifest manifest() {
        return manifest;
    }

    /** As written in the index: relative to the repository base URL, or absolute. */
    public String url() {
        return url;
    }

    public long size() {
        return size;
    }

    /** Lower-case hex SHA-256 of the {@code .ple} file. */
    public String sha256() {
        return sha256;
    }

    /**
     * Spec §7.1 index-mismatch rule: true if a downloaded package's manifest agrees with this entry on everything
     * the resolver relied on — id, version (including build metadata), depends, conflicts, provides, intercept and
     * the Android range.
     */
    public boolean matchesPackage(Manifest pkg) {
        Manifest m = manifest;
        if (!m.id().equals(pkg.id()) || !m.version().toString().equals(pkg.version().toString())) {
            return false;
        }
        if (m.android().minSdk() != pkg.android().minSdk() || m.android().maxSdk() != pkg.android().maxSdk()) {
            return false;
        }
        if (!m.provides().equals(pkg.provides()) || m.depends().size() != pkg.depends().size()
                || m.conflicts().size() != pkg.conflicts().size() || m.intercept().size() != pkg.intercept().size()) {
            return false;
        }
        for (int i = 0; i < m.depends().size(); i++) {
            Dependency a = m.depends().get(i);
            Dependency b = pkg.depends().get(i);
            if (!a.id().equals(b.id()) || !a.range().equals(b.range())) {
                return false;
            }
        }
        for (int i = 0; i < m.conflicts().size(); i++) {
            Conflict a = m.conflicts().get(i);
            Conflict b = pkg.conflicts().get(i);
            if (!a.id().equals(b.id()) || !(a.range() == null ? b.range() == null : a.range().equals(b.range()))) {
                return false;
            }
        }
        for (int i = 0; i < m.intercept().size(); i++) {
            InterceptRule a = m.intercept().get(i);
            InterceptRule b = pkg.intercept().get(i);
            if (!a.host().equals(b.host()) || !a.schemes().equals(b.schemes()) || !a.ports().equals(b.ports())
                    || !a.paths().equals(b.paths()) || a.mode() != b.mode()
                    || !(a.extendsId() == null ? b.extendsId() == null : a.extendsId().equals(b.extendsId()))) {
                return false;
            }
        }
        // Optional features (spec §8): the install screen shows them from the index, so ids and requirements must match.
        if (m.features().size() != pkg.features().size()) {
            return false;
        }
        for (int i = 0; i < m.features().size(); i++) {
            net.ple.format.manifest.Feature a = m.features().get(i);
            net.ple.format.manifest.Feature b = pkg.features().get(i);
            if (!a.id().equals(b.id()) || !a.requires().equals(b.requires())) {
                return false;
            }
        }
        return true;
    }
}
