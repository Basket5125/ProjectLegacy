package net.ple.sdk;

/**
 * Route registration. Patterns are absolute paths with optional {@code {name}} segments, e.g.
 * {@code /v3/users/{id}/pins/}; captured values are available through {@link Request#pathParam(String)}.
 * The most specific matching route wins (literal segments beat parameters; longer beats shorter).
 *
 * @throws IllegalArgumentException from every method if the host/path is not declared in the manifest's
 *         {@code intercept}, or the pattern is malformed
 */
public interface Router {

    void get(String host, String pattern, Handler handler);

    void post(String host, String pattern, Handler handler);

    void put(String host, String pattern, Handler handler);

    void delete(String host, String pattern, Handler handler);

    /** Any HTTP method, e.g. {@code "PATCH"}. */
    void route(String method, String host, String pattern, Handler handler);
}
