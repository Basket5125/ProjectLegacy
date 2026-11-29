package net.ple.sdk;

import java.io.IOException;

/**
 * HTTP client for talking to today's servers (prompt §7). Implemented by the engine only: it resolves names with
 * the engine's own DNS (never the hosts file, so intercepted hosts reach the real server), uses a modern TLS
 * provider where available and a bundled CA list instead of the outdated system store.
 *
 * <p>Thread-safe. Every call is logged with method, host, status and duration — never headers or bodies.
 */
public interface UpstreamClient {

    /**
     * Executes a request and returns the response headers; the body is streamed.
     * The caller must {@link UpstreamResponse#close() close} the response.
     *
     * @throws IOException on network, TLS or DNS failure. When the device clock is clearly wrong the message
     *         starts with {@code system-clock-wrong:} so the tweak can tell the user to fix the date.
     */
    UpstreamResponse execute(UpstreamRequest request) throws IOException;
}
