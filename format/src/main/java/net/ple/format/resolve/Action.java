package net.ple.format.resolve;

import net.ple.format.manifest.Manifest;

/** One step of a {@link Plan}. Steps must be executed in plan order. */
public final class Action {

    /** Step kind. */
    public enum Type {
        /** Install a package that is not installed, and enable it. */
        INSTALL,
        /** Replace the installed version with a higher one; the enabled state is kept (see ENABLE/DISABLE). */
        UPGRADE,
        /** Replace the installed version with a lower one (only for a forced file install). */
        DOWNGRADE,
        /** Replace the installed package with the same version from another source (forced file install). */
        REINSTALL,
        /** Enable an installed package. */
        ENABLE,
        /** Disable an installed package, keeping it installed. */
        DISABLE,
        /** Disable (if enabled) and uninstall a package. */
        REMOVE
    }

    private final Type type;
    private final String id;
    private final Manifest from;
    private final Manifest to;
    private final String source;

    Action(Type type, String id, Manifest from, Manifest to, String source) {
        this.type = type;
        this.id = id;
        this.from = from;
        this.to = to;
        this.source = source;
    }

    public Type type() {
        return type;
    }

    public String id() {
        return id;
    }

    /** Installed manifest before the step; {@code null} for INSTALL. */
    public Manifest from() {
        return from;
    }

    /** Manifest after the step; {@code null} for REMOVE. For ENABLE/DISABLE equal to {@link #from()}. */
    public Manifest to() {
        return to;
    }

    /** Where the new version comes from (INSTALL, UPGRADE, DOWNGRADE, REINSTALL); otherwise {@code null}. */
    public String source() {
        return source;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Action)) {
            return false;
        }
        Action a = (Action) o;
        return type == a.type && id.equals(a.id) && key(from).equals(key(a.from)) && key(to).equals(key(a.to))
                && (source == null ? a.source == null : source.equals(a.source));
    }

    @Override
    public int hashCode() {
        return ((type.hashCode() * 31 + id.hashCode()) * 31 + key(from).hashCode()) * 31 + key(to).hashCode();
    }

    private static String key(Manifest m) {
        return m == null ? "" : m.toString();
    }

    /** E.g. {@code UPGRADE net.a 1.0.0 -> 1.2.0 (repo)}. */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(type.name()).append(' ').append(id);
        switch (type) {
            case INSTALL:
                sb.append(' ').append(to.version());
                break;
            case UPGRADE:
            case DOWNGRADE:
            case REINSTALL:
                sb.append(' ').append(from.version()).append(" -> ").append(to.version());
                break;
            default:
                sb.append(' ').append(from.version());
                break;
        }
        if (source != null) {
            sb.append(" (").append(source).append(')');
        }
        return sb.toString();
    }
}
