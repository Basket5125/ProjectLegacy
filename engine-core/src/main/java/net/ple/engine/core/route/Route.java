package net.ple.engine.core.route;

import net.ple.sdk.Handler;

/** One registered route of a tweak. */
public final class Route {

    private final String tweakId;
    private final String method;
    private final String host;
    private final RoutePattern pattern;
    private final Handler handler;

    public Route(String tweakId, String method, String host, RoutePattern pattern, Handler handler) {
        if (tweakId == null || method == null || host == null || pattern == null || handler == null) {
            throw new IllegalArgumentException("Route fields must not be null");
        }
        this.tweakId = tweakId;
        this.method = method;
        this.host = host;
        this.pattern = pattern;
        this.handler = handler;
    }

    public String tweakId() {
        return tweakId;
    }

    /** Upper-case method. */
    public String method() {
        return method;
    }

    /** Lower-case host, possibly {@code *.domain}. */
    public String host() {
        return host;
    }

    public boolean isWildcardHost() {
        return host.startsWith("*.");
    }

    public RoutePattern pattern() {
        return pattern;
    }

    public Handler handler() {
        return handler;
    }

    /** True if this route's host matches the concrete request host. */
    public boolean matchesHost(String requestHost) {
        if (isWildcardHost()) {
            return requestHost.endsWith(host.substring(1));
        }
        return host.equals(requestHost);
    }

    @Override
    public String toString() {
        return tweakId + ": " + method + " " + host + pattern;
    }
}
