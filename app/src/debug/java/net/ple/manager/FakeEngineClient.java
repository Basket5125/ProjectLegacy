package net.ple.manager;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.engine.client.EngineClient;
import net.ple.engine.client.Model;

/**
 * DEBUG BUILDS ONLY: in-memory engine with sample data, used to develop and smoke-test the UI without the engine
 * process. {@link Clients} prefers the real Messenger client whenever it is compiled in.
 */
public final class FakeEngineClient implements EngineClient {

    private static final Map<String, Model.TweakInfo> TWEAKS = new LinkedHashMap<String, Model.TweakInfo>();
    private static final Map<String, Map<String, String>> SETTINGS = new HashMap<String, Map<String, String>>();
    private static final List<Model.LogEntry> LOG = new ArrayList<Model.LogEntry>();
    private static boolean developerMode;
    private static final List<Model.TrustedKey> KEYS = new ArrayList<Model.TrustedKey>();

    static {
        add(tweak("net.ple.core-oauth", "Core OAuth", "1.0.0", "enabled", Arrays.<String>asList(), null));
        Model.TweakInfo p = tweak("net.example.pinterest-legacy", "Pinterest Legacy", "1.2.0", "disabled",
                Arrays.asList("root", "hosts", "iptables_redirect", "ca_trust"), "https://ple.example.invalid/api");
        p.depends.add("net.ple.core-oauth >=1.0.0 <2.0.0");
        Model.Target t = new Model.Target();
        t.packageName = "com.pinterest";
        t.installed = true;
        t.installedVersionCode = 412;
        t.versionMatches = true;
        p.targets.add(t);
        p.features.add(sampleRootFeature(false));
        add(p);
        add(tweak("net.ple.hello-legacy", "Hello Legacy", "1.0.0", "error", Arrays.asList("ca_trust"), null));
        TWEAKS.get("net.ple.hello-legacy").error = "handler failed 5 times in 60 s";
        Model.TrustedKey builtIn = new Model.TrustedKey();
        builtIn.keyId = "ca6194ccb3c1aada";
        builtIn.label = "PLE e2e (debug)";
        builtIn.builtIn = true;
        KEYS.add(builtIn);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final List<LogListener> listeners = new ArrayList<LogListener>();
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            Model.LogEntry e = log("INFO", "net.ple.core-oauth", "GET api.example.invalid/token 200 41 ms");
            for (LogListener l : new ArrayList<LogListener>(listeners)) {
                l.onEntry(e);
            }
            main.postDelayed(this, 2000);
        }
    };

    public FakeEngineClient(Context context) {
        this.context = context;
    }

    private static void add(Model.TweakInfo t) {
        TWEAKS.put(t.id, t);
        Map<String, String> s = new HashMap<String, String>();
        s.put("imageQuality", "low");
        s.put("hd", "false");
        SETTINGS.put(t.id, s);
        log("INFO", t.id, "loaded " + t.id + "@" + t.version);
    }

    private static Model.TweakInfo tweak(String id, String name, String version, String state, List<String> requires,
            String remote) {
        Model.TweakInfo t = new Model.TweakInfo();
        t.id = id;
        t.name = name;
        t.version = version;
        t.description = "Sample tweak shown by the debug fake engine.";
        t.author = "PLE";
        t.state = state;
        t.requestCount = 17;
        t.signature = "TRUSTED";
        t.signatureKeyId = "ca6194ccb3c1aada";
        t.signatureLabel = "PLE e2e (debug)";
        t.intercepts.add("handle api." + id.substring(id.lastIndexOf('.') + 1) + ".invalid [https] [443] [/]");
        t.requires.addAll(requires);
        t.remoteEndpoint = remote;
        t.minSdk = 9;
        t.maxSdk = Integer.MAX_VALUE;
        return t;
    }

    private static synchronized Model.LogEntry log(String level, String source, String message) {
        Model.LogEntry e = new Model.LogEntry();
        e.timeMillis = System.currentTimeMillis();
        e.level = level;
        e.source = source;
        e.message = message;
        LOG.add(e);
        if (LOG.size() > 500) {
            LOG.remove(0);
        }
        return e;
    }

    private <T> void reply(final Result<T> cb, final T value) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                cb.ok(value);
            }
        }, 150);
    }

    private void fail(final Result<?> cb, final String message) {
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                cb.error(message);
            }
        }, 150);
    }

    @Override
    public void systemInfo(Result<Model.SystemInfo> cb) {
        Model.SystemInfo s = new Model.SystemInfo();
        s.sdkInt = Build.VERSION.SDK_INT;
        s.rootState = "available";
        s.suType = "test-su";
        s.hostsTarget = "/system/etc/hosts";
        s.redirectMode = "forwarder";
        s.caInstalledIn = Build.VERSION.SDK_INT >= 14 ? "system-dir" : "system-bks";
        s.caFingerprintSha256 = "3A:7F:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD";
        s.upstream = Build.VERSION.SDK_INT >= 14 ? "conscrypt [TLSv1.2, TLSv1.3]" : "unavailable: Conscrypt FAILED";
        s.restartRequired = Build.VERSION.SDK_INT < 14;
        s.capabilities.add("root ACTIVE");
        s.capabilities.add("ca_trust ACTIVE");
        s.capabilities.add("iptables_redirect ACTIVE forwarder");
        s.capabilities.add("hosts ACTIVE");
        reply(cb, s);
    }

    @Override
    public void listTweaks(Result<List<Model.TweakInfo>> cb) {
        reply(cb, (List<Model.TweakInfo>) new ArrayList<Model.TweakInfo>(TWEAKS.values()));
    }

    @Override
    public void inspectFile(String path, Result<Model.InstallPreview> cb) {
        Model.InstallPreview p = new Model.InstallPreview();
        p.tweak = tweak("net.example.from-file", "From File", "0.1.0", "disabled", Arrays.asList("root", "hosts"), null);
        p.tweak.signature = new File(path).length() % 2 == 0 ? "UNSIGNED" : "UNKNOWN_KEY";
        p.installable = developerMode;
        p.capabilities.add("root available");
        p.capabilities.add("hosts needs_setup");
        p.warnings.add("This package is not signed by a trusted key.");
        if (!developerMode) {
            p.issues.add("ERROR untrusted-signature enable developer mode to install");
        }
        p.plan.add("INSTALL net.example.from-file 0.1.0");
        p.tweak.features.add(sampleRootFeature(false));
        reply(cb, p);
    }

    /** Sample optional root feature (ADR-0015) for screenshots. */
    private static Model.FeatureInfo sampleRootFeature(boolean rooted) {
        Model.FeatureInfo f = new Model.FeatureInfo();
        f.id = "bypass-update-check";
        f.label = "Skip the 'new version available' screen";
        f.description = "Sets YouTube's minimum app version in Google Play services so YouTube 4.4+ opens.";
        f.requires.add("root");
        f.available = rooted;
        f.enabled = rooted;
        f.reason = rooted ? null : "needs 'root': device is not rooted";
        f.withoutNote = "YouTube 4.4 and newer shows 'A new version is available' and does not open. "
                + "YouTube 2.x works normally.";
        return f;
    }

    @Override
    public void installFile(String path, boolean allowAllTraffic, Result<String> cb) {
        Model.TweakInfo t = tweak("net.example.from-file", "From File", "0.1.0", "disabled", Arrays.asList("root"), null);
        add(t);
        reply(cb, "installed " + t.id);
    }

    @Override
    public void enable(String id, boolean allowAllTraffic, Result<String> cb) {
        TWEAKS.get(id).state = "enabled";
        TWEAKS.get(id).error = null;
        reply(cb, "enabled " + id);
    }

    @Override
    public void disable(String id, boolean cascade, Result<String> cb) {
        Model.TweakInfo p = TWEAKS.get("net.example.pinterest-legacy");
        if (id.equals("net.ple.core-oauth") && p != null && "enabled".equals(p.state)) {
            if (!cascade) {
                fail(cb, "has-dependents: " + p.id + " depends on " + id);
                return;
            }
            p.state = "disabled";
        }
        TWEAKS.get(id).state = "disabled";
        reply(cb, "disabled " + id);
    }

    @Override
    public void uninstall(String id, boolean cascade, Result<String> cb) {
        if (id.equals("net.ple.core-oauth") && TWEAKS.containsKey("net.example.pinterest-legacy")) {
            if (!cascade) {
                fail(cb, "has-dependents: net.example.pinterest-legacy depends on " + id);
                return;
            }
            TWEAKS.remove("net.example.pinterest-legacy");
        }
        TWEAKS.remove(id);
        reply(cb, "uninstalled " + id);
    }

    @Override
    public void getSettings(String id, Result<List<Model.SettingValue>> cb) {
        Map<String, String> values = SETTINGS.get(id);
        List<Model.SettingValue> out = new ArrayList<Model.SettingValue>();
        out.add(setting("token", "secret", "Account token", null, values));
        out.add(setting("imageQuality", "enum", "Image quality", Arrays.asList("low", "high"), values));
        out.add(setting("hd", "bool", "HD video", null, values));
        Model.SettingValue n = setting("pageSize", "int", "Page size", null, values);
        n.min = 10L;
        n.max = 100L;
        n.defaultValue = "25";
        out.add(n);
        out.add(setting("region", "string", "Region", null, values));
        reply(cb, out);
    }

    private static Model.SettingValue setting(String key, String type, String label, List<String> values,
            Map<String, String> current) {
        Model.SettingValue s = new Model.SettingValue();
        s.key = key;
        s.type = type;
        s.label = label;
        s.required = "secret".equals(type);
        if (values != null) {
            s.values.addAll(values);
        }
        if ("secret".equals(type)) {
            s.secretSet = current.containsKey(key);
        } else {
            s.value = current.get(key);
        }
        return s;
    }

    @Override
    public void setSettings(String id, Map<String, String> values, Result<String> cb) {
        SETTINGS.get(id).putAll(values);
        reply(cb, "saved " + values.size() + " value(s)");
    }

    @Override
    public void logHistory(String tweakId, int max, Result<List<Model.LogEntry>> cb) {
        List<Model.LogEntry> out = new ArrayList<Model.LogEntry>();
        synchronized (FakeEngineClient.class) {
            for (Model.LogEntry e : LOG) {
                if (tweakId == null || tweakId.equals(e.source)) {
                    out.add(e);
                }
            }
        }
        reply(cb, out.size() > max ? out.subList(out.size() - max, out.size()) : out);
    }

    @Override
    public void subscribeLog(LogListener listener) {
        if (listeners.isEmpty()) {
            main.postDelayed(ticker, 2000);
        }
        listeners.add(listener);
    }

    @Override
    public void unsubscribeLog(LogListener listener) {
        listeners.remove(listener);
        if (listeners.isEmpty()) {
            main.removeCallbacks(ticker);
        }
    }

    @Override
    public void cleanupSystem(Result<String> cb) {
        for (Model.TweakInfo t : TWEAKS.values()) {
            t.state = "disabled";
        }
        reply(cb, "all tweaks disabled, system restored");
    }

    @Override
    public void regenerateCa(Result<String> cb) {
        reply(cb, "new CA generated and installed");
    }

    @Override
    public void exportCaCertificate(Result<String> cb) {
        File f = new File(context.getExternalFilesDir(null) != null ? context.getExternalFilesDir(null)
                : context.getCacheDir(), "ple-ca.pem");
        try {
            FileOutputStream out = new FileOutputStream(f);
            try {
                out.write("-----BEGIN CERTIFICATE-----\nMIIBfake\n-----END CERTIFICATE-----\n".getBytes("US-ASCII"));
            } finally {
                out.close();
            }
            reply(cb, f.getAbsolutePath());
        } catch (IOException e) {
            fail(cb, e.toString());
        }
    }

    @Override
    public void repair(Result<String> cb) {
        reply(cb, "everything in place");
    }

    @Override
    public void getPrefs(Result<Model.Prefs> cb) {
        Model.Prefs p = new Model.Prefs();
        p.developerMode = developerMode;
        p.trustedKeys.addAll(KEYS);
        reply(cb, p);
    }

    @Override
    public void setDeveloperMode(boolean enabled, Result<String> cb) {
        developerMode = enabled;
        reply(cb, "developer mode " + (enabled ? "on" : "off"));
    }

    @Override
    public void requestRoot(Result<String> cb) {
        reply(cb, "root granted (SUPERSU)");
    }

    @Override
    public void setFeatureEnabled(String tweakId, String featureId, boolean enabled, Result<String> cb) {
        reply(cb, featureId + (enabled ? " turned on" : " turned off"));
    }

    @Override
    public void clearCache(String tweakId, Result<String> cb) {
        reply(cb, "Cache cleared (0 files)");
    }

    @Override
    public void setHideNotification(boolean hidden, Result<String> cb) {
        reply(cb, "engine notification " + (hidden ? "hidden" : "shown"));
    }

    @Override
    public void setPreferVpn(boolean enabled, Result<String> cb) {
        reply(cb, "interception mode: " + (enabled ? "vpn" : "root"));
    }

    @Override
    public void addTrustedKey(String publicKeyFile, String label, Result<String> cb) {
        if (!publicKeyFile.startsWith("ple-pubkey-v1 ")) {
            fail(cb, "not a PLE public key file");
            return;
        }
        Model.TrustedKey k = new Model.TrustedKey();
        k.keyId = Integer.toHexString(publicKeyFile.hashCode());
        k.label = label.length() > 0 ? label : "key";
        KEYS.add(k);
        reply(cb, "trusted " + k.keyId);
    }

    @Override
    public void removeTrustedKey(String keyId, Result<String> cb) {
        for (int i = 0; i < KEYS.size(); i++) {
            if (KEYS.get(i).keyId.equals(keyId) && !KEYS.get(i).builtIn) {
                KEYS.remove(i);
                reply(cb, "removed " + keyId);
                return;
            }
        }
        fail(cb, "no removable key " + keyId);
    }

    private static final List<Model.RepoInfo> REPOS = new ArrayList<Model.RepoInfo>();

    @Override
    public void listRepos(Result<List<Model.RepoInfo>> cb) {
        reply(cb, new ArrayList<Model.RepoInfo>(REPOS));
    }

    @Override
    public void addRepo(String url, String label, Result<String> cb) {
        Model.RepoInfo r = new Model.RepoInfo();
        r.url = url.endsWith("/") ? url : url + "/";
        r.label = label;
        r.insecureTransport = r.url.startsWith("http://");
        REPOS.add(r);
        reply(cb, "added repository " + r.url);
    }

    @Override
    public void removeRepo(String url, Result<String> cb) {
        for (int i = 0; i < REPOS.size(); i++) {
            if (REPOS.get(i).url.equals(url)) {
                REPOS.remove(i);
                reply(cb, "removed repository " + url);
                return;
            }
        }
        fail(cb, "unknown repository " + url);
    }

    @Override
    public void refreshRepos(Result<String> cb) {
        for (Model.RepoInfo r : REPOS) {
            r.lastRefreshMillis = System.currentTimeMillis();
            r.packageCount = 2;
            r.signature = "TRUSTED";
            r.signatureLabel = "Demo key";
        }
        reply(cb, REPOS.size() + " repositories refreshed");
    }

    @Override
    public void browse(String query, Result<List<Model.AvailableTweak>> cb) {
        List<Model.AvailableTweak> out = new ArrayList<Model.AvailableTweak>();
        if (!REPOS.isEmpty()) {
            Model.AvailableTweak lib = new Model.AvailableTweak();
            lib.id = "net.ple.demo-lib";
            lib.name = "Demo library";
            lib.description = "Shared helpers for demo tweaks.";
            lib.author = "PLE";
            lib.version = "1.0.0";
            lib.repoUrl = REPOS.get(0).url;
            out.add(lib);
            Model.AvailableTweak app = new Model.AvailableTweak();
            app.id = "net.ple.hello-repo";
            app.name = "Hello from a repository";
            app.description = "Depends on the demo library.";
            app.author = "PLE";
            app.version = "1.1.0";
            app.installedVersion = "1.0.0";
            app.updateAvailable = true;
            app.repoUrl = REPOS.get(0).url;
            app.depends.add("net.ple.demo-lib");
            out.add(app);
        }
        reply(cb, out);
    }

    @Override
    public void planInstall(String id, Result<List<String>> cb) {
        List<String> plan = new ArrayList<String>();
        plan.add("INSTALL net.ple.demo-lib 1.0.0");
        plan.add("INSTALL " + id + " 1.1.0");
        reply(cb, plan);
    }

    @Override
    public void installFromRepo(String id, boolean allowAllTraffic, Result<String> cb) {
        reply(cb, "install " + id + ": [INSTALL " + id + "]");
    }

    @Override
    public void checkUpdates(Result<List<Model.AvailableTweak>> cb) {
        reply(cb, new ArrayList<Model.AvailableTweak>());
    }

    @Override
    public void update(String id, boolean allowAllTraffic, Result<String> cb) {
        reply(cb, "update " + id + ": nothing to do");
    }

    @Override
    public void updateAll(boolean allowAllTraffic, Result<String> cb) {
        reply(cb, "update all: nothing to do");
    }

    @Override
    public void close() {
        listeners.clear();
        main.removeCallbacks(ticker);
    }
}
