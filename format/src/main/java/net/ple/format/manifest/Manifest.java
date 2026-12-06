package net.ple.format.manifest;

import java.util.List;
import net.ple.format.version.Version;

/**
 * Validated, immutable {@code manifest.json} (format spec §2) with defaults applied.
 * Instances are produced by the manifest parser; a {@code Manifest} object is always valid.
 */
public final class Manifest {

    /** Highest {@code formatVersion} this implementation understands. */
    public static final int FORMAT_VERSION = 1;

    private final int formatVersion;
    private final String id;
    private final String name;
    private final Version version;
    private final Author author;
    private final String description;
    private final int sdkVersion;
    private final AndroidRange android;
    private final List<Target> targets;
    private final List<InterceptRule> intercept;
    private final String entryPoint;
    private final List<Dependency> depends;
    private final List<Conflict> conflicts;
    private final List<String> provides;
    private final List<String> requires;
    private final List<String> optional;
    private final List<Setting> settings;
    private final RemoteConfig remote;
    private final List<Feature> features;

    /** Use the manifest parser; this constructor performs only null checks, not validation. No features. */
    public Manifest(int formatVersion, String id, String name, Version version, Author author, String description,
            int sdkVersion, AndroidRange android, List<Target> targets, List<InterceptRule> intercept,
            String entryPoint, List<Dependency> depends, List<Conflict> conflicts, List<String> provides,
            List<String> requires, List<String> optional, List<Setting> settings, RemoteConfig remote) {
        this(formatVersion, id, name, version, author, description, sdkVersion, android, targets, intercept,
                entryPoint, depends, conflicts, provides, requires, optional, settings, remote,
                java.util.Collections.<Feature>emptyList());
    }

    /** As above, with optional features (format spec §8). */
    public Manifest(int formatVersion, String id, String name, Version version, Author author, String description,
            int sdkVersion, AndroidRange android, List<Target> targets, List<InterceptRule> intercept,
            String entryPoint, List<Dependency> depends, List<Conflict> conflicts, List<String> provides,
            List<String> requires, List<String> optional, List<Setting> settings, RemoteConfig remote,
            List<Feature> features) {
        this.features = Lists.copy(features);
        this.formatVersion = formatVersion;
        this.id = Lists.require(id, "id");
        this.name = Lists.require(name, "name");
        this.version = Lists.require(version, "version");
        this.author = Lists.require(author, "author");
        this.description = description == null ? "" : description;
        this.sdkVersion = sdkVersion;
        this.android = Lists.require(android, "android");
        this.targets = Lists.copy(targets);
        this.intercept = Lists.copy(intercept);
        this.entryPoint = Lists.require(entryPoint, "entryPoint");
        this.depends = Lists.copy(depends);
        this.conflicts = Lists.copy(conflicts);
        this.provides = Lists.copy(provides);
        this.requires = Lists.copy(requires);
        this.optional = Lists.copy(optional);
        this.settings = Lists.copy(settings);
        this.remote = Lists.require(remote, "remote");
    }

    public int formatVersion() {
        return formatVersion;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Version version() {
        return version;
    }

    public Author author() {
        return author;
    }

    /** Description, empty if absent. */
    public String description() {
        return description;
    }

    public int sdkVersion() {
        return sdkVersion;
    }

    public AndroidRange android() {
        return android;
    }

    public List<Target> targets() {
        return targets;
    }

    public List<InterceptRule> intercept() {
        return intercept;
    }

    public String entryPoint() {
        return entryPoint;
    }

    public List<Dependency> depends() {
        return depends;
    }

    public List<Conflict> conflicts() {
        return conflicts;
    }

    /** {@code virtual:<name>} entries. */
    public List<String> provides() {
        return provides;
    }

    /** Required capability ids. */
    public List<String> requires() {
        return requires;
    }

    /** Optional capability ids. */
    public List<String> optional() {
        return optional;
    }

    public List<Setting> settings() {
        return settings;
    }

    public RemoteConfig remote() {
        return remote;
    }

    /** Optional features (format spec §8). */
    public List<Feature> features() {
        return features;
    }

    /** Feature by id, or {@code null}. */
    public Feature feature(String featureId) {
        for (Feature f : features) {
            if (f.id().equals(featureId)) {
                return f;
            }
        }
        return null;
    }

    /** {@code id@version}. */
    @Override
    public String toString() {
        return id + "@" + version;
    }
}
