package net.ple.engine.core.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Receives connections on the TLS port that do not start with a TLS ClientHello (ADR-0018). Returns {@code false}
 * when no tweak takes raw streams for {@code host}; the connection is then closed as before.
 */
public interface RawStreamDispatcher {

    boolean serve(String host, InputStream in, OutputStream out) throws IOException;
}
