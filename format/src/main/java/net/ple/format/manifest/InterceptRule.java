package net.ple.format.manifest;

import java.util.List;

/**
 * Entry of {@code intercept} with defaults already applied (spec §2.6): schemes default to
 * {@code [https]}, ports to the schemes' defaults, paths to {@code ["/"]}, mode to {@link Mode#HANDLE}.
 */
public final class InterceptRule {

    /** What the engine does with matching traffic. */
    public enum Mode {
        /** Routed to the tweak's handlers. */
        HANDLE("handle"),
        /** Forwarded unchanged to the real server. */
        PASSTHROUGH("passthrough");

        private final String json;

        Mode(String json) {
            this.json = json;
        }

        /** Value as written in the manifest. */
        public String json() {
            return json;
        }

        /** @return the mode, or {@code null} for an unknown value */
        public static Mode fromJson(String value) {
            for (Mode m : values()) {
                if (m.json.equals(value)) {
                    return m;
                }
            }
            return null;
        }
    }

    private final String host;
    private final List<String> schemes;
    private final List<Integer> ports;
    private final List<String> paths;
    private final Mode mode;
    private final String extendsId;
    private final List<String> apps;

    /** @param extendsId package id this rule extends (ADR-0009), or {@code null} */
    public InterceptRule(String host, List<String> schemes, List<Integer> ports, List<String> paths, Mode mode,
            String extendsId) {
        this(host, schemes, ports, paths, mode, extendsId, java.util.Collections.<String>emptyList());
    }

    /**
     * @param apps extra packages (or {@code @mediaserver}) whose traffic to this host is intercepted besides the
     *             tweak's targets; only honoured when the engine scopes redirects per app (ADR-0019)
     */
    public InterceptRule(String host, List<String> schemes, List<Integer> ports, List<String> paths, Mode mode,
            String extendsId, List<String> apps) {
        this.host = Lists.require(host, "host");
        this.schemes = Lists.copy(Lists.require(schemes, "schemes"));
        this.ports = Lists.copy(Lists.require(ports, "ports"));
        this.paths = Lists.copy(Lists.require(paths, "paths"));
        this.mode = Lists.require(mode, "mode");
        this.extendsId = extendsId;
        this.apps = Lists.copy(Lists.require(apps, "apps"));
    }

    /** Lower-case ASCII host, possibly starting with {@code *.}. */
    public String host() {
        return host;
    }

    public boolean isWildcard() {
        return host.startsWith("*.");
    }

    public List<String> schemes() {
        return schemes;
    }

    public List<Integer> ports() {
        return ports;
    }

    /** Path prefixes used for conflict detection (ADR-0009). */
    public List<String> paths() {
        return paths;
    }

    public Mode mode() {
        return mode;
    }

    /** Id of the extended package, or {@code null}. */
    public String extendsId() {
        return extendsId;
    }

    /** Extra packages (or {@code @mediaserver}) intercepted besides the targets; empty by default. */
    public List<String> apps() {
        return apps;
    }
}
