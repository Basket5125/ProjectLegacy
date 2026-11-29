package net.ple.engine.core.route;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/** Result of {@link RouteTable#lookup}. */
public final class RouteLookup {

    /** Lookup outcome. */
    public enum Kind { MATCH, METHOD_NOT_ALLOWED, NONE }

    private static final RouteLookup NONE = new RouteLookup(Kind.NONE, null, null, null);

    private final Kind kind;
    private final Route route;
    private final Map<String, String> params;
    private final Set<String> allowed;

    private RouteLookup(Kind kind, Route route, Map<String, String> params, Set<String> allowed) {
        this.kind = kind;
        this.route = route;
        this.params = params;
        this.allowed = allowed;
    }

    static RouteLookup match(Route route, Map<String, String> params) {
        return new RouteLookup(Kind.MATCH, route, params, null);
    }

    static RouteLookup methodNotAllowed(Set<String> allowed) {
        return new RouteLookup(Kind.METHOD_NOT_ALLOWED, null, null, Collections.unmodifiableSet(allowed));
    }

    static RouteLookup none() {
        return NONE;
    }

    public Kind kind() {
        return kind;
    }

    /** Matched route for {@link Kind#MATCH}, else {@code null}. */
    public Route route() {
        return route;
    }

    /** Path parameters for {@link Kind#MATCH}, else {@code null}. */
    public Map<String, String> params() {
        return params;
    }

    /** Methods with a route for this path, for {@link Kind#METHOD_NOT_ALLOWED}. */
    public Set<String> allowedMethods() {
        return allowed;
    }
}
