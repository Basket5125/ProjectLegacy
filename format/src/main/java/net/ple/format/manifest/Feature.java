package net.ple.format.manifest;

import java.util.List;

/**
 * Optional part of a tweak (format spec §8, ADR-0015). Its {@link #requires()} never block installation: when a
 * required capability is unavailable the feature is installed disabled and {@link #withoutNote()} tells the user
 * what will not work.
 */
public final class Feature {

    private final String id;
    private final String label;
    private final String description;
    private final List<String> requires;
    private final String withoutNote;

    /** @param description may be {@code null}; @param withoutNote may be {@code null} */
    public Feature(String id, String label, String description, List<String> requires, String withoutNote) {
        this.id = Lists.require(id, "id");
        this.label = Lists.require(label, "label");
        this.description = description == null ? "" : description;
        this.requires = Lists.copy(requires);
        this.withoutNote = withoutNote == null ? "" : withoutNote;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** Description, empty if absent. */
    public String description() {
        return description;
    }

    /** Capability ids this feature needs. */
    public List<String> requires() {
        return requires;
    }

    /** True if the feature needs root (it may then use {@code TweakContext.root(id)}). */
    public boolean requiresRoot() {
        return requires.contains("root");
    }

    /** Plain-language note shown when the feature cannot run; empty if absent. */
    public String withoutNote() {
        return withoutNote;
    }
}
