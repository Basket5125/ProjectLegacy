package net.ple.engine.client;

import java.util.List;
import java.util.Map;

/**
 * Asynchronous API the manager UI uses to talk to the engine process (Phase 3). Implemented over the
 * {@code EngineService} Messenger. All callbacks are delivered on the main thread. Every operation that changes the
 * system reports a human-readable message on success and a readable error otherwise.
 */
public interface EngineClient {

    /** Callback for one request. */
    interface Result<T> {
        void ok(T value);

        void error(String message);
    }

    /** Live log subscription. */
    interface LogListener {
        void onEntry(Model.LogEntry entry);
    }

    void systemInfo(Result<Model.SystemInfo> cb);

    void listTweaks(Result<List<Model.TweakInfo>> cb);

    /** Dry run of installing a {@code .ple}: verification, signature, installability, dependency plan. */
    void inspectFile(String path, Result<Model.InstallPreview> cb);

    /**
     * @param allowAllTraffic the user confirmed twice that the tweak may see all HTTPS traffic; required for tweaks
     *     with {@code allTraffic} (ADR-0016), otherwise the engine refuses
     */
    void installFile(String path, boolean allowAllTraffic, Result<String> cb);

    /** @param allowAllTraffic as for {@link #installFile} */
    void enable(String id, boolean allowAllTraffic, Result<String> cb);

    /** @param cascade also disable tweaks that depend on it (otherwise refused with the list of dependents) */
    void disable(String id, boolean cascade, Result<String> cb);

    void uninstall(String id, boolean cascade, Result<String> cb);

    void getSettings(String id, Result<List<Model.SettingValue>> cb);

    /** Values as strings ("true"/"false" for bool, decimal for int). Validated against the manifest. */
    void setSettings(String id, Map<String, String> values, Result<String> cb);

    /** @param tweakId {@code null} for all sources */
    void logHistory(String tweakId, int max, Result<List<Model.LogEntry>> cb);

    void subscribeLog(LogListener listener);

    void unsubscribeLog(LogListener listener);

    /** Disables everything and restores hosts, redirect and CA store to the pre-PLE state. */
    void cleanupSystem(Result<String> cb);

    /** New device CA: invalidates leaf cache and reinstalls the CA where it was installed. */
    void regenerateCa(Result<String> cb);

    /** Writes the public CA certificate (PEM, never the key) to a world-readable file; returns its path. */
    void exportCaCertificate(Result<String> cb);

    /** Re-runs capability reconciliation ("Fix" button). */
    void repair(Result<String> cb);

    void getPrefs(Result<Model.Prefs> cb);

    void setDeveloperMode(boolean enabled, Result<String> cb);

    /** Use VPN mode even when root is available (ADR-0014); refused while any tweak is enabled. */
    void setPreferVpn(boolean enabled, Result<String> cb);

    /** Hides (true) or shows the ongoing "engine running" notification; takes effect at once. */
    void setHideNotification(boolean hidden, Result<String> cb);

    /**
     * Opens the root shell once so the su manager (SuperSU/Magisk) asks the user to grant root (setup wizard).
     * Succeeds with a short description when root was granted; errors when no su exists or the user denied it.
     */
    void requestRoot(Result<String> cb);

    /** Turns an optional feature of an installed tweak on or off (ADR-0015); a running tweak is reloaded. */
    void setFeatureEnabled(String tweakId, String featureId, boolean enabled, Result<String> cb);

    /** Deletes a tweak's cache (its java.io.tmpdir/ple-&lt;name&gt; directory) and reloads it if running. */
    void clearCache(String tweakId, Result<String> cb);

    /** @param publicKeyFile contents of a {@code .pub} file (format spec §4.1) */
    void addTrustedKey(String publicKeyFile, String label, Result<String> cb);

    void removeTrustedKey(String keyId, Result<String> cb);

    // ---- Repositories (Phase 4, format spec §7) ----

    void listRepos(Result<List<Model.RepoInfo>> cb);

    /** @param url base URL of the repository (a trailing {@code /} is added if missing) */
    void addRepo(String url, String label, Result<String> cb);

    void removeRepo(String url, Result<String> cb);

    /** Downloads and verifies every repository's index; the message summarises per-repository results. */
    void refreshRepos(Result<String> cb);

    /** @param query case-insensitive filter on id, name and description; empty or null for all */
    void browse(String query, Result<List<Model.AvailableTweak>> cb);

    /** Dry run of {@link #installFromRepo}: the planned actions, e.g. {@code INSTALL net.ple.demo-lib 1.0.0}. */
    void planInstall(String id, Result<List<String>> cb);

    /** Installs (and enables) the best compatible version with its dependencies. */
    void installFromRepo(String id, boolean allowAllTraffic, Result<String> cb);

    /** Installed tweaks that can be upgraded now. */
    void checkUpdates(Result<List<Model.AvailableTweak>> cb);

    void update(String id, boolean allowAllTraffic, Result<String> cb);

    void updateAll(boolean allowAllTraffic, Result<String> cb);

    /** Releases the service binding. */
    void close();
}
