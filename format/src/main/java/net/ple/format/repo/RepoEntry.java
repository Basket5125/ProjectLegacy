package net.ple.format.repo;

import net.ple.format.manifest.Manifest;

/** One package offered by a repository (spec §7.1). */
public final class RepoEntry {

    private final Manifest manifest;
    private final String url;
    private final long size;
    private final String sha256;

    public RepoEntry(Manifest manifest, String url, long size, String sha256) {
        this.manifest = manifest;
        this.url = url;
        this.size = size;
        this.sha256 = sha256;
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
}
