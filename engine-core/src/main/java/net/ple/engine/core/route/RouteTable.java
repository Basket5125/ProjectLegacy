package net.ple.engine.core.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Routes of all enabled tweaks. Publication is copy-on-write: lookups never block and always see a consistent
 * snapshot. Precedence (ADR-0009) for routes matching the same request: exact host beats wildcard host, then the
 * more specific pattern wins, then a route of a tweak that extends the other tweak, then tweak id (deterministic).
 * {@code HEAD} falls back to {@code GET} routes.
 */
public final class RouteTable {

    private static final class Entry {
        final List<Route> routes;
        final Set<String> extendsIds;

        Entry(List<Route> routes, Set<String> extendsIds) {
            this.routes = routes;
            this.extendsIds = extendsIds;
        }
    }

    private volatile Map<String, Entry> tweaks = Collections.emptyMap();

    /**
     * Publishes (or replaces) a tweak's routes.
     *
     * @param extendsIds ids of tweaks this tweak extends (from its intercept rules' {@code extends})
     */
    public synchronized void publish(String tweakId, Set<String> extendsIds, List<Route> routes) {
        Map<String, Entry> copy = new LinkedHashMap<String, Entry>(tweaks);
        copy.put(tweakId, new Entry(new ArrayList<Route>(routes),
                extendsIds == null ? Collections.<String>emptySet() : new HashSet<String>(extendsIds)));
        tweaks = Collections.unmodifiableMap(copy);
    }

    /** Removes a tweak's routes (disable / unload). */
    public synchronized void remove(String tweakId) {
        if (!tweaks.containsKey(tweakId)) {
            return;
        }
        Map<String, Entry> copy = new LinkedHashMap<String, Entry>(tweaks);
        copy.remove(tweakId);
        tweaks = Collections.unmodifiableMap(copy);
    }

    public Set<String> tweakIds() {
        return Collections.unmodifiableSet(new TreeSet<String>(tweaks.keySet()));
    }

    /** Finds the route for a request. */
    public RouteLookup lookup(String method, String host, String path) {
        Map<String, Entry> snapshot = tweaks;
        Route best = null;
        Map<String, String> bestParams = null;
        Set<String> otherMethods = new TreeSet<String>();
        boolean head = method.equals("HEAD");
        for (Entry e : snapshot.values()) {
            for (Route r : e.routes) {
                if (!r.matchesHost(host)) {
                    continue;
                }
                Map<String, String> params = r.pattern().match(path);
                if (params == null) {
                    continue;
                }
                boolean methodOk = r.method().equals(method) || (head && r.method().equals("GET"));
                if (!methodOk) {
                    otherMethods.add(r.method());
                    continue;
                }
                if (best == null || better(r, best, snapshot) ||
                        (head && best.method().equals("GET") && r.method().equals("HEAD") && compare(r, best, snapshot) == 0)) {
                    best = r;
                    bestParams = params;
                }
            }
        }
        if (best != null) {
            return RouteLookup.match(best, bestParams);
        }
        if (!otherMethods.isEmpty()) {
            if (otherMethods.contains("GET")) {
                otherMethods.add("HEAD");
            }
            return RouteLookup.methodNotAllowed(otherMethods);
        }
        return RouteLookup.none();
    }

    private static boolean better(Route a, Route b, Map<String, Entry> snapshot) {
        return compare(a, b, snapshot) > 0;
    }

    /** &gt; 0 if {@code a} takes precedence over {@code b}. */
    static int compare(Route a, Route b, Map<String, Entry> snapshot) {
        if (a.isWildcardHost() != b.isWildcardHost()) {
            return a.isWildcardHost() ? -1 : 1;
        }
        if (a.isWildcardHost() && a.host().length() != b.host().length()) {
            return a.host().length() > b.host().length() ? 1 : -1; // narrower wildcard wins
        }
        int c = a.pattern().compareSpecificity(b.pattern());
        if (c != 0) {
            return c;
        }
        if (!a.tweakId().equals(b.tweakId())) {
            Entry ea = snapshot.get(a.tweakId());
            Entry eb = snapshot.get(b.tweakId());
            if (ea != null && ea.extendsIds.contains(b.tweakId())) {
                return 1;
            }
            if (eb != null && eb.extendsIds.contains(a.tweakId())) {
                return -1;
            }
            return a.tweakId().compareTo(b.tweakId()) < 0 ? 1 : -1;
        }
        return 0;
    }
}
