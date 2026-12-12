package net.ple.engine.tweak;

import android.os.Build;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import net.ple.engine.core.dns.DnsResolver;
import net.ple.engine.core.route.TweakRouter;
import net.ple.engine.core.spi.EngineLog;
import net.ple.engine.core.upstream.UpstreamClientImpl;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.pki.PkiStore;
import net.ple.engine.state.StringMapFile;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.Setting;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import net.ple.sdk.PassthroughObserver;
import net.ple.sdk.Router;
import net.ple.sdk.Settings;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamClient;

/** The engine's {@link TweakContext} for one loaded tweak (prompt §7). */
final class TweakContextImpl implements TweakContext {

    private final Manifest manifest;
    private final TweakRouter router;
    private final SettingsImpl settings;
    private final KeyValueStore storage;
    private final Logger logger;
    private final UpstreamStack upstream;
    private final EngineLogImpl log;
    private UpstreamClient upstreamClient;
    private final FeatureGate features;
    private final TweakHost host;

    TweakContextImpl(Manifest manifest, TweakRouter router, StringMapFile userSettings, StringMapFile secrets,
            StringMapFile storage, UpstreamStack upstream, EngineLogImpl log, FeatureGate features) {
        this(manifest, router, userSettings, secrets, storage, upstream, log, features, TweakHost.NONE);
    }

    TweakContextImpl(Manifest manifest, TweakRouter router, StringMapFile userSettings, StringMapFile secrets,
            StringMapFile storage, UpstreamStack upstream, EngineLogImpl log, FeatureGate features, TweakHost host) {
        this.host = host;
        this.features = features;
        this.manifest = manifest;
        this.router = router;
        this.settings = new SettingsImpl(manifest, userSettings, secrets);
        this.storage = new StoreImpl(storage);
        this.logger = new LoggerImpl(manifest.id(), log);
        this.upstream = upstream;
        this.log = log;
        for (Setting s : manifest.settings()) {
            if (s.isSecret()) {
                log.addSecret(secrets.get(s.key()));
            }
        }
    }

    @Override
    public Router router() {
        return router;
    }

    @Override
    public boolean isFeatureEnabled(String featureId) {
        return features.isEnabled(featureId);
    }

    @Override
    public net.ple.sdk.RootAccess root(String featureId) {
        return features.root(manifest, featureId, log);
    }

    @Override
    public Settings settings() {
        return settings;
    }

    @Override
    public KeyValueStore storage() {
        return storage;
    }

    @Override
    public Logger log() {
        return logger;
    }

    @Override
    public synchronized UpstreamClient upstream() {
        if (upstreamClient == null) {
            try {
                upstreamClient = new UpstreamClientImpl(upstream.client(), manifest.id(), log,
                        DnsResolver.systemClock(), PkiStore.BUILD_FLOOR_MILLIS);
            } catch (Exception e) {
                throw new IllegalStateException("upstream client unavailable: " + e, e);
            }
        }
        return upstreamClient;
    }

    /** Only hosts the manifest names exactly (no wildcards): a tweak observes nothing it did not declare. */
    @Override
    public void observePassthrough(String hostName, PassthroughObserver observer) {
        if (hostName == null || observer == null) {
            throw new IllegalArgumentException("host and observer are required");
        }
        String h = hostName.toLowerCase(Locale.US);
        for (InterceptRule r : manifest.intercept()) {
            if (!r.isWildcard() && r.host().toLowerCase(Locale.US).equals(h)) {
                host.observePassthrough(manifest.id(), h, observer);
                return;
            }
        }
        throw new IllegalArgumentException("Host '" + hostName + "' is not declared in manifest.json intercept");
    }

    @Override
    public void handleRawStream(String hostName, net.ple.sdk.RawStreamHandler handler) {
        if (hostName == null || handler == null) {
            throw new IllegalArgumentException("host and handler are required");
        }
        String h = hostName.toLowerCase(Locale.US);
        for (InterceptRule r : manifest.intercept()) {
            if (!r.isWildcard() && r.host().toLowerCase(Locale.US).equals(h)) {
                host.handleRawStream(manifest.id(), h, handler);
                return;
            }
        }
        throw new IllegalArgumentException("Host '" + hostName + "' is not declared in manifest.json intercept");
    }

    @Override
    public java.io.File dataDir() {
        return host.dataDir(manifest.id());
    }

    @Override
    public String installedPackagePath(String packageName) {
        return host.installedPackagePath(packageName);
    }

    @Override
    public boolean notifyUser(String title, String text, String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            throw new IllegalArgumentException("notifyUser needs an http(s) URL");
        }
        return host.notifyUser(manifest.id(), title != null ? title : manifest.name(), text != null ? text : "",
                url);
    }

    @Override
    public int deviceSdkInt() {
        return Build.VERSION.SDK_INT;
    }

    /** User values, falling back to manifest defaults; secrets come from their own file. */
    static final class SettingsImpl implements Settings {
        private final Manifest manifest;
        private final StringMapFile user;
        private final StringMapFile secrets;

        SettingsImpl(Manifest manifest, StringMapFile user, StringMapFile secrets) {
            this.manifest = manifest;
            this.user = user;
            this.secrets = secrets;
        }

        private Setting declared(String key) {
            for (Setting s : manifest.settings()) {
                if (s.key().equals(key)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("Setting '" + key + "' is not declared in manifest.json");
        }

        private String raw(String key) {
            Setting s = declared(key);
            String v = s.isSecret() ? secrets.get(key) : user.get(key);
            if (v == null && s.defaultValue() != null) {
                v = String.valueOf(s.defaultValue());
            }
            return v;
        }

        @Override
        public String getString(String key) {
            return raw(key);
        }

        @Override
        public boolean getBoolean(String key) {
            return "true".equals(raw(key));
        }

        @Override
        public long getLong(String key) {
            String v = raw(key);
            try {
                return v == null ? 0 : Long.parseLong(v);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        @Override
        public boolean isSet(String key) {
            Setting s = declared(key);
            return (s.isSecret() ? secrets.get(key) : user.get(key)) != null;
        }
    }

    private static final class StoreImpl implements KeyValueStore {
        private final StringMapFile file;

        StoreImpl(StringMapFile file) {
            this.file = file;
        }

        @Override
        public String get(String key) {
            return file.get(key);
        }

        @Override
        public void put(String key, String value) {
            try {
                file.put(key, value);
            } catch (IOException e) {
                throw new IllegalStateException("storage write failed: " + e.getMessage(), e);
            }
        }

        @Override
        public void remove(String key) {
            put(key, null);
        }

        @Override
        public Set<String> keys() {
            return file.keys();
        }
    }

    private static final class LoggerImpl implements Logger {
        private final String source;
        private final EngineLogImpl log;

        LoggerImpl(String source, EngineLogImpl log) {
            this.source = source;
            this.log = log;
        }

        @Override
        public void debug(String message) {
            log.log(EngineLog.Level.DEBUG, source, message, null);
        }

        @Override
        public void info(String message) {
            log.log(EngineLog.Level.INFO, source, message, null);
        }

        @Override
        public void warn(String message) {
            log.log(EngineLog.Level.WARN, source, message, null);
        }

        @Override
        public void warn(String message, Throwable error) {
            log.log(EngineLog.Level.WARN, source, message, error);
        }

        @Override
        public void error(String message) {
            log.log(EngineLog.Level.ERROR, source, message, null);
        }

        @Override
        public void error(String message, Throwable error) {
            log.log(EngineLog.Level.ERROR, source, message, error);
        }
    }
}
