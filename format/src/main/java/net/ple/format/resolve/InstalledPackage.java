package net.ple.format.resolve;

import net.ple.format.manifest.Manifest;

/** A package currently installed on the device, enabled or not. */
public final class InstalledPackage {

    private final Manifest manifest;
    private final boolean enabled;

    public InstalledPackage(Manifest manifest, boolean enabled) {
        if (manifest == null) {
            throw new IllegalArgumentException("manifest must not be null");
        }
        this.manifest = manifest;
        this.enabled = enabled;
    }

    public Manifest manifest() {
        return manifest;
    }

    public String id() {
        return manifest.id();
    }

    public boolean enabled() {
        return enabled;
    }

    @Override
    public String toString() {
        return manifest + (enabled ? " (enabled)" : " (disabled)");
    }
}
