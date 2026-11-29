package net.ple.sdk;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import net.ple.sdk.json.JsonReader;

/** An intercepted HTTP/1.1 request from the old app. Implemented by the engine. */
public interface Request {

    /** Upper-case method, e.g. {@code GET}. */
    String method();

    /** Host the old app connected to, lower case, without port. */
    String host();

    /** {@code http} or {@code https}. */
    String scheme();

    /** Decoded path without query, e.g. {@code /v3/users/42/}. */
    String path();

    /** Raw query string without {@code ?}, or empty. */
    String rawQuery();

    /** First decoded value of a query parameter, or {@code null}. */
    String queryParam(String name);

    /** All decoded values of a query parameter (possibly empty). */
    List<String> queryParams(String name);

    /** Value captured by a {@code {name}} segment of the matched route pattern, or {@code null}. */
    String pathParam(String name);

    /** First value of a header (case-insensitive name), or {@code null}. */
    String header(String name);

    /** All values of a header (possibly empty). */
    List<String> headers(String name);

    /** Header names as received. */
    List<String> headerNames();

    /** Body length from {@code Content-Length}, or {@code -1} if unknown (chunked) or no body. */
    long contentLength();

    /** Decoded (de-chunked, decompressed) body stream; read at most once. Empty stream if no body. */
    InputStream body() throws IOException;

    /**
     * Whole body as text, using the {@code charset} of {@code Content-Type} (UTF-8 if absent).
     *
     * @throws IOException if the body exceeds the engine's in-memory limit — stream {@link #body()} instead
     */
    String bodyAsString() throws IOException;

    /**
     * Streaming JSON reader over the body (charset from {@code Content-Type}, UTF-8 if absent). Strict parsing,
     * nesting limit 32. Read the body at most once — this consumes {@link #body()}.
     */
    JsonReader json() throws IOException;
}
