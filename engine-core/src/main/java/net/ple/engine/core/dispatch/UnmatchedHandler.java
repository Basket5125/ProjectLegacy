package net.ple.engine.core.dispatch;

import net.ple.engine.core.http.RequestImpl;
import net.ple.sdk.Response;

/**
 * Handles intercepted requests that no tweak route matches (prompt §5.5): either a passthrough to the real
 * upstream (provided by the engine) or a 404. Must not throw for ordinary failures — return an error response.
 */
public interface UnmatchedHandler {

    Response handle(RequestImpl request) throws Exception;
}
