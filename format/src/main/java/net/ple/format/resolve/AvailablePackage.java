package net.ple.format.resolve;

import net.ple.format.manifest.Manifest;

/** A package that could be installed: from a repository index or a local {@code .ple} file. */
public final class AvailablePackage {

    private final Manifest manifest;
    private final String source;

    /** @param source where the package comes from (repository URL, file path) — shown to the user */
    public AvailablePackage(Manifest manifest, String source) {
        if (manifest == null || source == null) {
            throw new IllegalArgumentException("manifest and source must not be null");
        }
        this.manifest = manifest;
        this.source = source;
    }

    public Manifest manifest() {
        return manifest;
    }

    public String id() {
        return manifest.id();
    }

    public String source() {
        return source;
    }

    @Override
    public String toString() {
        return manifest + " from " + source;
    }
}
