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

    /** Log visible in the PLE manager; secrets are masked by the engine. */
    Logger log();

    /** Client for today's servers: engine DNS, modern TLS, bundled CA list (prompt §5.4). */
    UpstreamClient upstream();

    /** {@code Build.VERSION.SDK_INT} of the device (ADR-0010: branch on it if behaviour differs). */
    int deviceSdkInt();

    /**
     * Whether an optional manifest feature ({@code features[].id}) is active: all capabilities it requires are
     * available on this phone and the user has not turned it off (ADR-0015). Unknown ids return {@code false}.
     */
    boolean isFeatureEnabled(String featureId);

    /**
     * Root shell for a feature that declares {@code "requires": ["root"]}, or {@code null} if that feature is not
     * enabled (no root, user turned it off, or the feature does not require root).
     */
    RootAccess root(String featureId);

    /**
     * Watches passthrough traffic of {@code host}, a non-wildcard host this tweak declares in {@code intercept}
     * (ADR-0017). After the engine has forwarded an unmatched request to the real server, the observer gets the
     * request and response headers (names in lower case). It cannot change the exchange and never sees bodies.
     * Called on the engine's request thread: keep it short. Throws {@link IllegalArgumentException} for a host
     * the tweak does not declare.
     */
    void observePassthrough(String host, PassthroughObserver observer);

    /**
     * Shows a notification whose tap opens {@code url} (http or https) in the phone's browser, e.g. a page where
     * the user has to act himself (ADR-0017). At most one per tweak every 10 minutes; returns {@code false} when
     * the call was rate-limited or the notification could not be shown.
     */
    boolean notifyUser(String title, String text, String url);
}
