package net.ple.sdk;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Serves one raw (non-TLS, non-HTTP) TCP connection that an app opened to a host the tweak declares, e.g. a
 * binary chat protocol on port 443 (ADR-0018). Registered with {@link TweakContext#handleRawStream}. Called on
 * its own engine thread; return (or throw) to close the connection. No read timeout is applied.
 */
public interface RawStreamHandler {

    void serve(String host, InputStream in, OutputStream out) throws IOException;
}
