package net.ple.sdk;

/**
 * Services the engine offers to a tweak. Implemented by the engine only; later SDK versions may add methods
 * (upstream HTTP client, response cache, remote mode — Phase 2).
 */
public interface TweakContext {

    /** Registers request handlers; only hosts and paths declared in the manifest's {@code intercept} are accepted. */
    Router router();

    /** Values of the manifest's {@code settings}, as configured by the user. */
    Settings settings();

    /** Private persistent key-value storage of this tweak. */
    KeyValueStore storage();

    /** Log visible in the P:Le manager; secrets are masked by the engine. */
    Logger log();

    /** Client for today's servers: engine DNS, modern TLS, bundled CA list (prompt §5.4). */
    UpstreamClient upstream();

    /** {@code Build.VERSION.SDK_INT} of the device (ADR-0010: branch on it if behaviour differs). */
    int deviceSdkInt();
}
