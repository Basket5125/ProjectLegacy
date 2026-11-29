package net.ple.engine.core.dispatch;

import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.route.RouteLookup;
import net.ple.engine.core.route.RouteTable;
import net.ple.engine.core.spi.EngineLog;
import net.ple.sdk.Response;

/** Routes a request to a tweak handler through the {@link HandlerInvoker}, or to the {@link UnmatchedHandler}. */
public final class RequestDispatcher {

    private final RouteTable routes;
    private final HandlerInvoker invoker;
    private final UnmatchedHandler unmatched;
    private final EngineLog log;

    public RequestDispatcher(RouteTable routes, HandlerInvoker invoker, UnmatchedHandler unmatched, EngineLog log) {
        if (routes == null || invoker == null || log == null) {
            throw new IllegalArgumentException("routes, invoker and log are required");
        }
        this.routes = routes;
        this.invoker = invoker;
        this.unmatched = unmatched != null ? unmatched : notFound(log);
        this.log = log;
    }

    /** Always returns a response. */
    public Response dispatch(RequestImpl request) {
        RouteLookup lookup = routes.lookup(request.method(), request.host(), request.path());
        switch (lookup.kind()) {
            case MATCH:
                request.setPathParams(lookup.params());
                return invoker.invoke(lookup.route().tweakId(), lookup.route().handler(), request);
            case METHOD_NOT_ALLOWED:
                StringBuilder allow = new StringBuilder();
                for (String m : lookup.allowedMethods()) {
                    if (allow.length() > 0) {
                        allow.append(", ");
                    }
                    allow.append(m);
                }
                log.log(EngineLog.Level.INFO, "engine", "unmatched method " + HandlerInvoker.describe(request)
                        + " (allowed: " + allow + ")", null);
                return ErrorResponses.of(405, "Method not allowed").header("Allow", allow.toString());
            default:
                try {
                    Response r = unmatched.handle(request);
                    return r != null ? r : ErrorResponses.of(404, "No P:Le route");
                } catch (Exception e) {
                    log.log(EngineLog.Level.ERROR, "engine", "Unmatched handler failed for "
                            + HandlerInvoker.describe(request), e);
                    return ErrorResponses.of(502, "Passthrough failed");
                }
        }
    }

    /** Default for hosts without passthrough: 404 plus an "unmatched" log entry authors rely on (prompt §5.5). */
    public static UnmatchedHandler notFound(final EngineLog log) {
        return new UnmatchedHandler() {
            @Override
            public Response handle(RequestImpl request) {
                String q = request.rawQuery().isEmpty() ? "" : "?" + request.rawQuery();
                log.log(EngineLog.Level.WARN, "engine", "unmatched " + request.method() + " " + request.scheme()
                        + "://" + request.host() + request.path() + q, null);
                return ErrorResponses.of(404, "No P:Le route for " + request.method() + " " + request.path());
            }
        };
    }
}
