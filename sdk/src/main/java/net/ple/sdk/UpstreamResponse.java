package net.ple.sdk;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import net.ple.sdk.json.JsonReader;

/** Response from {@link UpstreamClient}. Implemented by the engine; close it when done. */
public interface UpstreamResponse extends Closeable {

    int statusCode();

    /** First value of a header (case-insensitive), or {@code null}. */
    String header(String name);

    /** All values of a header (possibly empty). */
    List<String> headers(String name);

    List<String> headerNames();

    /** Body length from {@code Content-Length}, or {@code -1} if unknown. */
    long contentLength();

    /** Decoded body (gzip already removed); read once. */
    InputStream body() throws IOException;

    /**
     * Whole body as text using the response charset (UTF-8 if absent).
     *
     * @throws IOException if the body exceeds 8 MiB — stream {@link #body()} instead
     */
    String bodyAsString() throws IOException;

    /** Streaming JSON reader over the body. */
    JsonReader json() throws IOException;

    /** Releases the connection. Idempotent. */
    @Override
    void close();
}
