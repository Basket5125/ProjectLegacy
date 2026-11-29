package net.ple.engine.core.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.ple.format.manifest.InterceptRule;
import net.ple.sdk.Handler;
import net.ple.sdk.Router;

/**
 * {@link Router} handed to one tweak in {@code onLoad}. Only accepts routes inside the tweak's declared
 * {@code intercept} rules in {@code handle} mode (ADR-0009: declarations must not be empty promises): the route
 * host must be covered by a rule host, and the pattern's literal prefix must lie under one of that rule's paths.
 * Thread-safe; routes become live when the engine publishes {@link #routes()} to the {@link RouteTable}.
 */
public final class TweakRouter implements Router {

    private final String tweakId;
    private final List<InterceptRule> rules;
    private final List<Route> routes = new ArrayList<Route>();

    public TweakRouter(String tweakId, List<InterceptRule> intercept) {
        this.tweakId = tweakId;
        List<InterceptRule> handle = new ArrayList<InterceptRule>();
        for (InterceptRule r : intercept) {
            if (r.mode() == InterceptRule.Mode.HANDLE) {
                handle.add(r);
            }
        }
        this.rules = handle;
    }

    @Override
    public void get(String host, String pattern, Handler handler) {
        route("GET", host, pattern, handler);
    }

    @Override
    public void post(String host, String pattern, Handler handler) {
        route("POST", host, pattern, handler);
    }

    @Override
    public void put(String host, String pattern, Handler handler) {
        route("PUT", host, pattern, handler);
    }

    @Override
    public void delete(String host, String pattern, Handler handler) {
        route("DELETE", host, pattern, handler);
    }

    @Override
    public synchronized void route(String method, String host, String pattern, Handler handler) {
        if (method == null || host == null || pattern == null || handler == null) {
            throw new IllegalArgumentException("method, host, pattern and handler are required");
        }
        String m = method.toUpperCase(Locale.US);
        if (!isToken(m)) {
            throw new IllegalArgumentException("Invalid HTTP method: " + method);
        }
        String h = host.toLowerCase(Locale.US);
        RoutePattern p = RoutePattern.parse(pattern);
        if (!declared(h, p)) {
            throw new IllegalArgumentException("Route " + m + " " + h + pattern + " is outside the intercept rules "
                    + "declared in manifest.json for " + tweakId);
        }
        for (Route r : routes) {
            if (r.method().equals(m) && r.host().equals(h) && r.pattern().toString().equals(p.toString())) {
                throw new IllegalArgumentException("Duplicate route " + m + " " + h + pattern);
            }
        }
        routes.add(new Route(tweakId, m, h, p, handler));
    }

    /** Snapshot of the registered routes. */
    public synchronized List<Route> routes() {
        return Collections.unmodifiableList(new ArrayList<Route>(routes));
    }

    private boolean declared(String host, RoutePattern pattern) {
        String prefix = pattern.literalPrefix();
        for (InterceptRule r : rules) {
            if (!hostCovers(r.host(), host)) {
                continue;
            }
            for (String rulePath : r.paths()) {
                if (pathCovers(rulePath, prefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Rule host covers route host: equal, or a wildcard covering a concrete host or a narrower wildcard. */
    static boolean hostCovers(String ruleHost, String routeHost) {
        if (ruleHost.equals(routeHost)) {
            return true;
        }
        if (ruleHost.startsWith("*.")) {
            String suffix = ruleHost.substring(1); // ".domain"
            if (routeHost.startsWith("*.")) {
                return routeHost.substring(1).endsWith(suffix);
            }
            return routeHost.endsWith(suffix);
        }
        return false;
    }

    /** Rule path prefix covers a route's literal prefix on a segment boundary ({@code /v3} covers {@code /v3/x}). */
    static boolean pathCovers(String rulePath, String routePrefix) {
        if (!routePrefix.startsWith(rulePath)) {
            return false;
        }
        return rulePath.endsWith("/") || routePrefix.length() == rulePath.length()
                || routePrefix.charAt(rulePath.length()) == '/';
    }

    private static boolean isToken(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_')) {
                return false;
            }
        }
        return true;
    }
}
