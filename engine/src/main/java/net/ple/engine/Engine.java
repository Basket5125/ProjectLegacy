package net.ple.engine;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;
import net.ple.engine.caps.CaTrustCapability;
import net.ple.engine.caps.Capability;
import net.ple.engine.caps.HostsCapability;
import net.ple.engine.caps.RedirectCapability;
import net.ple.engine.caps.RootCapability;
import net.ple.engine.caps.TlsFixCapability;
import net.ple.engine.caps.VpnCapability;
import net.ple.engine.vpn.VpnController;
import net.ple.engine.client.Model;
import net.ple.engine.client.ModelJson;
import net.ple.engine.core.dispatch.HandlerInvoker;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.dispatch.UnmatchedHandler;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.route.Route;
import net.ple.engine.core.route.RouteTable;
import net.ple.engine.core.server.EngineServer;
import net.ple.engine.core.spi.HostAddressMap;
import net.ple.engine.core.spi.TweakFailureListener;
import net.ple.engine.core.upstream.PassthroughHandler;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.pki.PkiStore;
import net.ple.engine.repo.RepoManager;
import net.ple.engine.root.RootAccess;
import net.ple.engine.state.EngineState;
import net.ple.engine.state.JsonFiles;
import net.ple.engine.state.StringMapFile;
import net.ple.engine.tweak.FeatureGate;
import net.ple.engine.tweak.TweakManager;
import net.ple.format.FormatException;
import net.ple.format.Issue;
import net.ple.format.install.CapabilityStatus;
import net.ple.format.install.DeviceProfile;
import net.ple.format.install.Installability;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.Setting;
import net.ple.format.resolve.Action;
import net.ple.format.resolve.AvailablePackage;
import net.ple.format.resolve.CandidateFilter;
import net.ple.format.resolve.InstalledPackage;
import net.ple.format.resolve.Request;
import net.ple.format.resolve.Resolution;
import net.ple.format.resolve.Resolver;
import net.ple.format.sign.KeyFiles;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.TrustStore;
import net.ple.format.verify.VerificationReport;
import net.ple.format.version.Version;
import net.ple.root.SuDetector;
import net.ple.sdk.Response;
import net.ple.sdk.Sdk;

/**
 * The interception engine (prompt §3, §5, §6, ADR-0011): one instance per {@code :engine} process. All state
 * changes run on a single worker thread, so capability setup, hosts, the server and the loaded tweaks never race.
 * Public operations are asynchronous and report through a {@link Callback}.
 */
public final class Engine {

    /** Outcome of an operation. */
    public interface Callback {
        void done(boolean ok, String message);
    }

    public static final int TLS_PORT = 18443;
    public static final int HTTP_PORT = 18080;
    private static final String SRC = "engine";
    /** Watchdog (ADR-0011 §5): this many handler failures within the window disable the tweak. */
    private static final int WATCHDOG_FAILURES = 5;
    private static final long WATCHDOG_WINDOW_MS = 60000;

    // Holds only the application context (see get()), so the static reference cannot leak an Activity.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static Engine instance;

    private final Context context;
    private final EngineLogImpl log = new EngineLogImpl();
    private final ExecutorService worker;
    private final File root;
    private final RootAccess rootAccess;
    private final PkiStore pki;
    private final UpstreamStack upstream;
    private final TweakManager tweaks;
    private final EngineTweakHost tweakHost;
    private final RouteTable routes = new RouteTable();
    private final HandlerInvoker invoker;
    /** Setup order; teardown runs in reverse. Hosts last: DNS points at us only once everything else is ready. */
    private final List<Capability> capabilities = new ArrayList<Capability>();
    /** Tweaks the user allowed to see all traffic while enabled (ADR-0016); engine-thread only. */
    private final Set<String> allTrafficConsent = new HashSet<String>();
    private boolean opAllowsAllTraffic;
    private boolean restoring;
    private TlsFixCapability tlsFix;
    static final String MODE_ROOT = "root";
    static final String MODE_VPN = "vpn";
    static final String MODE_NONE = "none";
    /** Engine-level setting of every tweak with targets: extra apps its interception also covers (ADR-0019). */
    public static final String SCOPE_APPS_KEY = "ple.scopeApps";
    /** Android's media server (ADR-0019 {@code @mediaserver}). */
    private static final int MEDIA_SERVER_UID = 1013;
    private static final String KEY_PREFER_VPN = "mode.preferVpn";
    private volatile String mode = MODE_NONE;
    private final Set<String> activeInProcess = new HashSet<String>();
    private final Map<String, TweakManager.Loaded> loaded = new LinkedHashMap<String, TweakManager.Loaded>();
    private final Map<String, String> addressToHost = new ConcurrentHashMap<String, String>();
    private final Set<String> passthroughHosts = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, LinkedList<Long>> failures = new HashMap<String, LinkedList<Long>>();
    /** Requests handled per tweak since the engine process started (shown in the manager). */
    private final Map<String, AtomicLong> requestCounts = new ConcurrentHashMap<String, AtomicLong>();
    /** Signature status of installed packages, re-verified lazily (cleared when trusted keys change). */
    private final Map<String, SignatureStatus> signatures = new ConcurrentHashMap<String, SignatureStatus>();
    private EngineState state;
    private EngineServer server;
    private net.ple.engine.net.PassthroughServer passthroughServer;
    private boolean restored;
    private RepoManager repoManager;

    private Engine(Context appContext) {
        this.context = appContext;
        this.root = new File(appContext.getFilesDir(), "ple");
        this.worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                return new Thread(r, "ple-engine");
            }
        });
        this.rootAccess = new RootAccess(appContext, log);
        this.pki = new PkiStore(appContext.getDir("ple_pki", Context.MODE_PRIVATE), new File(root, "leafcache"));
        this.upstream = new UpstreamStack(appContext, log);
        this.tweaks = new TweakManager(root, appContext.getDir("ple_dex", Context.MODE_PRIVATE), upstream, log);
        this.tweakHost = new EngineTweakHost(appContext, log);
        this.tweaks.setHost(tweakHost);
        this.invoker = new HandlerInvoker(4, HandlerInvoker.DEFAULT_TIMEOUT_MS, log, new TweakFailureListener() {
            @Override
            public void onHandlerFailure(String tweakId, String kind, Throwable error) {
                // Network failures (no WiFi, DNS, upstream down) are not tweak bugs: counting them made the watchdog
                // disable genie-news while the phone's WiFi was off. They still produce 502 and a log entry.
                if (isNetworkFailure(error)) {
                    log.warn(tweakId, "handler failed on network I/O (not counted by the watchdog): " + error, null);
                    return;
                }
                recordFailure(tweakId, kind);
                reportError(tweakId, error);
            }
        });
        // The capability list is built in ensureRestored(): CaTrustCapability keeps its bookkeeping in the state.
        scheduleUpdateChecks();
    }

    /** True if the failure was caused by I/O (network, DNS, upstream), anywhere in the cause chain. */
    static boolean isNetworkFailure(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof java.io.IOException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    public static synchronized Engine get(Context context) {
        if (instance == null) {
            instance = new Engine(context.getApplicationContext());
        }
        return instance;
    }

    /**
     * Diagnostic GET through the upstream stack (used by the debug test hook and later the System screen):
     * reports HTTP status, negotiated TLS version and cipher, and the provider. Never logs headers or bodies.
     */
    public void upstreamGet(final String url, final Callback cb) {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                okhttp3.Response response = null;
                try {
                    okhttp3.OkHttpClient c = upstream.client();
                    response = c.newCall(new okhttp3.Request.Builder().url(url).get().build()).execute();
                    okhttp3.Handshake h = response.handshake();
                    cb.done(true, "http=" + response.code()
                            + (h != null ? " tls=" + h.tlsVersion().javaName() + " cipher=" + h.cipherSuite().javaName()
                                    : " tls=none")
                            + " provider=" + upstream.describe().replace(' ', '_'));
                } catch (Exception e) {
                    cb.done(false, e.getClass().getSimpleName() + ": " + e.getMessage() + " provider="
                            + upstream.describe().replace(' ', '_'));
                } finally {
                    if (response != null) {
                        response.close();
                    }
                }
            }
        });
    }

    public EngineLogImpl log() {
        return log;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Public asynchronous operations

    /** Loads state, reloads enabled tweaks and reconciles the system with it (service start, boot). */
    public void restore(final Callback cb) {
        run("RESTORE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return "restored " + loaded.size() + " tweak(s)";
            }
        });
    }

    /**
     * @param allowAllTraffic the user confirmed twice that a tweak requiring {@code intercept_all_tls} may see all
     *     HTTPS traffic (ADR-0016); without it such a tweak is never started by this operation
     */
    public void installFile(final String path, final boolean allowAllTraffic, final Callback cb) {
        run("INSTALL_FILE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return withConsent(allowAllTraffic, new Op() {
                    @Override
                    public String run() throws Exception {
                        return doInstallFile(new File(path));
                    }
                });
            }
        });
    }

    public void enable(final String id, final boolean allowAllTraffic, final Callback cb) {
        run("ENABLE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return withConsent(allowAllTraffic, new Op() {
                    @Override
                    public String run() throws Exception {
                        return doEnable(id);
                    }
                });
            }
        });
    }

    /** Runs {@code op} (on the engine thread) with the all-traffic consent of the current request (ADR-0016). */
    private String withConsent(boolean allowAllTraffic, Op op) throws Exception {
        opAllowsAllTraffic = allowAllTraffic;
        try {
            return op.run();
        } finally {
            opAllowsAllTraffic = false;
        }
    }

    public void disable(final String id, final Callback cb) {
        run("DISABLE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doDisable(id, false);
            }
        });
    }

    public void uninstall(final String id, final Callback cb) {
        run("UNINSTALL", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doUninstall(id);
            }
        });
    }

    /** Status lines: {@code capability=<id> state=<..>} and {@code tweak=<id> state=<..>}. */
    public void status(final StatusCallback cb) {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                List<String> lines = new ArrayList<String>();
                try {
                    ensureRestored();
                    for (Capability c : capabilities) {
                        String st = activeInProcess.contains(c.id()) ? "ACTIVE" : c.check().availability.toString();
                        lines.add("capability=" + c.id() + " state=" + st);
                    }
                    for (Capability c : capabilities) {
                        if (c instanceof CaTrustCapability && ((CaTrustCapability) c).restartRequired()) {
                            lines.add("restart=required reason=ca_trust");
                        }
                    }
                    lines.add("upstream=" + upstream.describe().replace(' ', '_'));
                    lines.add("mode=" + mode + (MODE_VPN.equals(mode) ? " vpn=" + (VpnController.isRunning()
                            ? "running" : VpnController.hasConsent(context) ? "stopped" : "needs_consent") : ""));
                    for (EngineState.TweakRecord r : state.tweaks()) {
                        lines.add("tweak=" + r.id + " state=" + (loaded.containsKey(r.id) ? "enabled"
                                : r.enabled ? "error" : "disabled"));
                    }
                } catch (Exception e) {
                    lines.add("error=" + e);
                }
                cb.status(lines);
            }
        });
    }

    /** Receives status lines. */
    public interface StatusCallback {
        void status(List<String> lines);
    }

    public boolean hasEnabledTweaks() {
        return !loaded.isEmpty();
    }

    // ---------------------------------------------------------------------------------------------------------
    // Manager UI operations (Phase 3, EngineClient). Data results are JSON (ModelJson) in the callback message.

    public void systemInfo(final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return ModelJson.write(buildSystemInfo());
            }
        });
    }

    public void listTweaks(final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                List<Model.TweakInfo> out = new ArrayList<Model.TweakInfo>();
                for (EngineState.TweakRecord r : state.tweaks()) {
                    Manifest m = tweaks.manifest(r.id);
                    if (m == null) {
                        Model.TweakInfo broken = new Model.TweakInfo();
                        broken.id = r.id;
                        broken.name = r.id;
                        broken.version = r.version;
                        broken.state = "error";
                        broken.error = "package files missing or corrupt";
                        out.add(broken);
                        continue;
                    }
                    Model.TweakInfo t = describe(m, signatureOf(r.id));
                    t.state = loaded.containsKey(r.id) ? "enabled" : r.enabled ? "error" : "disabled";
                    if ("error".equals(t.state)) {
                        t.error = "enabled but not running; see the log";
                    }
                    out.add(t);
                }
                return ModelJson.write(out);
            }
        });
    }

    public void inspectFile(final String path, final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return ModelJson.write(buildPreview(new File(path)));
            }
        });
    }

    public void disable(final String id, final boolean cascade, final Callback cb) {
        run("DISABLE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doDisable(id, cascade);
            }
        });
    }

    public void uninstall(final String id, final boolean cascade, final Callback cb) {
        run("UNINSTALL", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doUninstallCascade(id, cascade);
            }
        });
    }

    public void getSettings(final String id, final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return ModelJson.write(settingValues(requireManifest(id)));
            }
        });
    }

    /** Values: {@code null} keeps the current value, {@code ""} clears it (back to the manifest default). */
    public void setSettings(final String id, final Map<String, String> values, final Callback cb) {
        run("SET_SETTINGS", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doSetSettings(requireManifest(id), values);
            }
        });
    }

    public void logHistory(final String tweakId, final int max, final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() {
                List<Model.LogEntry> out = new ArrayList<Model.LogEntry>();
                for (EngineLogImpl.Entry e : log.snapshot()) {
                    if (tweakId == null || tweakId.equals(e.source)) {
                        out.add(toModel(e));
                    }
                }
                int limit = max > 0 ? max : out.size();
                return ModelJson.write(new ArrayList<Model.LogEntry>(
                        out.subList(Math.max(0, out.size() - limit), out.size())));
            }
        });
    }

    /** Converts a log entry for IPC (messages are already secret-masked). */
    public static Model.LogEntry toModel(EngineLogImpl.Entry e) {
        Model.LogEntry m = new Model.LogEntry();
        m.timeMillis = e.time;
        m.level = e.level.name();
        m.source = e.source;
        m.message = e.message;
        return m;
    }

    public void cleanupSystem(final Callback cb) {
        run("CLEANUP_SYSTEM", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doCleanup();
            }
        });
    }

    public void regenerateCa(final Callback cb) {
        run("REGENERATE_CA", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doRegenerateCa();
            }
        });
    }

    public void exportCaCertificate(final Callback cb) {
        run("EXPORT_CA", cb, new Op() {
            @Override
            public String run() throws Exception {
                return doExportCa();
            }
        });
    }

    public void repair(final Callback cb) {
        run("REPAIR", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doRepair();
            }
        });
    }

    public void getPrefs(final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                Model.Prefs p = new Model.Prefs();
                p.developerMode = state.developerMode();
                p.preferVpn = state.capabilityData(KEY_PREFER_VPN) != null;
                p.hideNotification = Notifications.ongoingHidden(context);
                for (Map.Entry<String, String> e : builtInKeys().entrySet()) {
                    p.trustedKeys.add(trustedKey(e.getKey(), e.getValue(), true));
                }
                for (Map.Entry<String, String> e : userKeys().snapshot().entrySet()) {
                    p.trustedKeys.add(trustedKey(e.getKey(), labelOf(e.getValue()), false));
                }
                return ModelJson.write(p);
            }
        });
    }

    public void setDeveloperMode(final boolean enabled, final Callback cb) {
        run("SET_DEVELOPER_MODE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                state.setDeveloperMode(enabled);
                state.save();
                return "developer mode " + (enabled ? "on" : "off");
            }
        });
    }

    /** Hides or shows the ongoing "engine running" notification; applied at once to the running services. */
    public void setHideNotification(final boolean hidden, final Callback cb) {
        run("SET_HIDE_NOTIFICATION", cb, new Op() {
            @Override
            public String run() throws Exception {
                Notifications.setOngoingHidden(context, hidden);
                context.startService(new android.content.Intent(context, EngineService.class)
                        .setAction(EngineService.ACTION_APPLY_NOTIFICATION));
                if (android.os.Build.VERSION.SDK_INT >= 14) {
                    net.ple.engine.vpn.PleVpnService.applyNotification();
                }
                return "engine notification " + (hidden ? "hidden" : "shown");
            }
        });
    }

    /** Prefer VPN mode even when root is available (ADR-0014). Allowed only while no tweak is enabled. */
    public void setPreferVpn(final boolean enabled, final Callback cb) {
        run("SET_PREFER_VPN", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                if (!loaded.isEmpty()) {
                    throw new IllegalStateException("disable all tweaks before switching the interception mode");
                }
                state.setCapabilityData(KEY_PREFER_VPN, enabled ? "1" : null);
                state.save();
                updateMode();
                return "interception mode: " + mode;
            }
        });
    }

    /**
     * Turns an optional feature of a tweak on or off (ADR-0015). The toggle is persisted; a running tweak is reloaded
     * so it can apply or undo the feature in onEnable/onDisable.
     */
    public void setFeatureEnabled(final String id, final String featureId, final boolean enabled, final Callback cb) {
        run("SET_FEATURE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                Manifest m = requireManifest(id);
                net.ple.format.manifest.Feature f = m.feature(featureId);
                if (f == null) {
                    throw new IllegalArgumentException(id + " has no feature '" + featureId + "'");
                }
                tweaks.featureToggles(id).put(featureId, enabled ? null : "false");
                if (loaded.containsKey(id)) {
                    stop(id);
                    start(m);
                    applySystem();
                }
                boolean active = featureGate(m).isEnabled(featureId);
                return f.label() + (enabled ? (active ? " turned on" : " turned on, but unavailable on this phone")
                        : " turned off");
            }
        });
    }

    /**
     * Deletes a tweak's disk cache and reloads a running tweak so in-memory caches go too. By convention a tweak
     * caches under {@code java.io.tmpdir/ple-<last id segment>} (or {@code ple-<id>}); settings and storage are kept.
     */
    public void clearCache(final String id, final Callback cb) {
        run("CLEAR_CACHE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                Manifest m = requireManifest(id);
                boolean running = loaded.containsKey(id);
                if (running) {
                    stop(id);
                }
                int files = 0;
                String tmp = System.getProperty("java.io.tmpdir");
                if (tmp != null && tmp.length() > 0) {
                    String last = id.substring(id.lastIndexOf('.') + 1);
                    files += deleteTree(new File(tmp, "ple-" + last));
                    if (!last.equals(id)) {
                        files += deleteTree(new File(tmp, "ple-" + id));
                    }
                }
                if (running) {
                    start(m);
                    applySystem();
                }
                log.info(SRC, "cache of " + id + " cleared (" + files + " files)");
                return "Cache cleared (" + files + (files == 1 ? " file)" : " files)");
            }
        });
    }

    private static int deleteTree(File f) {
        int n = 0;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                n += deleteTree(c);
            }
        }
        if (f.exists() && f.delete() && children == null) {
            n++;
        }
        return n;
    }

    /** Features of a tweak with their availability and the user's toggle. */
    private List<Model.FeatureInfo> featureInfos(Manifest m) {
        List<Model.FeatureInfo> out = new ArrayList<Model.FeatureInfo>();
        if (m.features().isEmpty()) {
            return out;
        }
        StringMapFile toggles = null;
        try {
            toggles = state.tweak(m.id()) != null ? tweaks.featureToggles(m.id()) : null;
        } catch (IOException e) {
            log.warn(SRC, "cannot read feature toggles of " + m.id(), e);
        }
        for (Installability.FeatureAvailability a : Installability.features(m, deviceProfile())) {
            Model.FeatureInfo fi = new Model.FeatureInfo();
            fi.id = a.feature.id();
            fi.label = a.feature.label();
            fi.description = a.feature.description();
            fi.requires.addAll(a.feature.requires());
            fi.available = a.available;
            fi.reason = a.reason;
            fi.withoutNote = a.feature.withoutNote();
            fi.enabled = a.available && (toggles == null || !"false".equals(toggles.get(fi.id)));
            out.add(fi);
        }
        return out;
    }

    /** Which features run for this load, with scoped root access for root features (ADR-0015). */
    private FeatureGate featureGate(Manifest m) {
        Set<String> on = new HashSet<String>();
        for (Model.FeatureInfo fi : featureInfos(m)) {
            if (fi.enabled) {
                on.add(fi.id);
            }
        }
        if (on.isEmpty()) {
            return FeatureGate.NONE;
        }
        return new FeatureGate(on, new FeatureGate.ShellSupplier() {
            @Override
            public net.ple.root.RootShell shell() throws net.ple.root.RootShellException {
                return rootAccess.shell();
            }
        });
    }

    /**
     * Opens the root shell and runs {@code id}: on SuperSU/Magisk this shows the grant dialog. Used by the setup
     * wizard so the user grants root before the first tweak is enabled. Does not change any system file.
     */
    public void requestRoot(final Callback cb) {
        run("REQUEST_ROOT", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                net.ple.root.SuDetector.Result su = rootAccess.detect();
                if (!su.found) {
                    throw new IllegalStateException("no su binary found: this phone is not rooted");
                }
                net.ple.root.CommandResult r = rootAccess.shell().run("id", 60000);
                if (!r.isSuccess() || !r.stdoutText().contains("uid=0")) {
                    throw new IllegalStateException("root was not granted (" + r.stdoutText().trim() + ")");
                }
                updateMode();
                return "root granted (" + su.flavor + ")";
            }
        });
    }

    /** {@code root}, {@code vpn} or {@code none} (ADR-0014). */
    private String computeMode() {
        boolean vpnPossible = android.os.Build.VERSION.SDK_INT >= 14;
        if (vpnPossible && state != null && state.capabilityData(KEY_PREFER_VPN) != null) {
            return MODE_VPN;
        }
        if (rootAccess.detect().found) {
            return MODE_ROOT;
        }
        return vpnPossible ? MODE_VPN : MODE_NONE;
    }

    private void updateMode() {
        mode = computeMode();
        for (Capability c : capabilities) {
            if (c instanceof CaTrustCapability) {
                ((CaTrustCapability) c).setUserStoreMode(MODE_VPN.equals(mode));
            }
        }
    }

    public void addTrustedKey(final String publicKeyFile, final String label, final Callback cb) {
        run("ADD_TRUSTED_KEY", cb, new Op() {
            @Override
            public String run() throws Exception {
                if (publicKeyFile == null) {
                    throw new IllegalArgumentException("no key given");
                }
                KeyFiles.ParsedPublicKey k = KeyFiles.parsePublic((publicKeyFile.trim() + "\n").getBytes("UTF-8"));
                String name = label != null && label.trim().length() > 0 ? label.trim()
                        : k.comment().length() > 0 ? k.comment() : k.key().keyId();
                if (name.indexOf('\n') >= 0) {
                    throw new IllegalArgumentException("label must be a single line");
                }
                userKeys().put(k.key().keyId(), name + "\n" + publicKeyFile.trim());
                signatures.clear();
                return "trusted key " + k.key().keyId() + " (" + name + ")";
            }
        });
    }

    public void removeTrustedKey(final String keyId, final Callback cb) {
        run("REMOVE_TRUSTED_KEY", cb, new Op() {
            @Override
            public String run() throws Exception {
                if (builtInKeys().containsKey(keyId)) {
                    throw new IllegalArgumentException("built-in key " + keyId + " cannot be removed");
                }
                StringMapFile keys = userKeys();
                if (keys.get(keyId) == null) {
                    throw new IllegalArgumentException("unknown key " + keyId);
                }
                keys.put(keyId, null);
                signatures.clear();
                return "removed key " + keyId;
            }
        });
    }


    // ---------------------------------------------------------------------------------------------------------
    // Repositories (Phase 4, format spec §7)

    public void listRepos(final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                return ModelJson.write(repoManager().list());
            }
        });
    }

    public void addRepo(final String url, final String label, final Callback cb) {
        run("ADD_REPO", cb, new Op() {
            @Override
            public String run() throws Exception {
                return "added repository " + repoManager().add(url, label);
            }
        });
    }

    public void removeRepo(final String url, final Callback cb) {
        run("REMOVE_REPO", cb, new Op() {
            @Override
            public String run() throws Exception {
                repoManager().remove(url);
                return "removed repository " + url;
            }
        });
    }

    public void refreshRepos(final Callback cb) {
        run("REFRESH_REPOS", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                List<String> lines = repoManager().refresh(trustStore(), state.developerMode());
                notifyUpdates();
                if (lines.isEmpty()) {
                    return "no repositories configured";
                }
                StringBuilder sb = new StringBuilder();
                for (String l : lines) {
                    sb.append(sb.length() > 0 ? "\n" : "").append(l);
                }
                return sb.toString();
            }
        });
    }

    public void browse(final String queryText, final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return ModelJson.write(doBrowse(queryText));
            }
        });
    }

    public void planInstall(final String id, final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                Map<String, RepoManager.Source> sources = new HashMap<String, RepoManager.Source>();
                Resolution res = resolveWithRepos(Request.builder().install(id).build(), sources);
                if (!res.isPlan()) {
                    throw new IllegalStateException("cannot install: " + res.refusal());
                }
                List<String> lines = new ArrayList<String>();
                for (Action a : res.plan().actions()) {
                    lines.add(describeAction(a));
                }
                for (Issue w : res.plan().warnings()) {
                    lines.add("WARNING " + w.message());
                }
                return ModelJson.write(lines);
            }
        });
    }

    public void installFromRepo(final String id, final boolean allowAllTraffic, final Callback cb) {
        run("INSTALL_FROM_REPO", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return withConsent(allowAllTraffic, new Op() {
                    @Override
                    public String run() throws Exception {
                        return executeRepoRequest(Request.builder().install(id).build(), "install " + id);
                    }
                });
            }
        });
    }

    public void checkUpdates(final Callback cb) {
        query(cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return ModelJson.write(pendingUpdates());
            }
        });
    }

    private List<Model.AvailableTweak> pendingUpdates() throws Exception {
        Map<String, RepoManager.Source> sources = new HashMap<String, RepoManager.Source>();
        Resolution res = resolveWithRepos(Request.builder().updateAll().build(), sources);
        List<Model.AvailableTweak> out = new ArrayList<Model.AvailableTweak>();
        if (res.isPlan()) {
            for (Action a : res.plan().actions()) {
                if (a.type() != Action.Type.UPGRADE || a.to() == null) {
                    continue;
                }
                RepoManager.Source src = sources.get(key(a.to()));
                Model.AvailableTweak t = available(a.to(), src);
                t.installedVersion = a.from() != null ? a.from().version().toString() : null;
                t.updateAvailable = true;
                out.add(t);
            }
        }
        return out;
    }

    /** Shows (or clears) the "updates available" notification from the cached indexes; never throws. */
    private void notifyUpdates() {
        try {
            List<String> names = new ArrayList<String>();
            for (Model.AvailableTweak t : pendingUpdates()) {
                names.add(t.name != null ? t.name : t.id);
            }
            Notifications.updates(context, names);
        } catch (Throwable e) {
            log.warn(SRC, "update check failed: " + e, null);
        }
    }

    /**
     * Refreshes the repositories and checks for a newer PLE release: a few minutes after start, then whenever
     * {@link UpdateCheckReceiver}'s wall-clock alarm finds the last check over 6 hours old, and when the UI opens
     * after an hour. The in-process timer stays as a backup; its delays only count while the phone is awake.
     */
    private void scheduleUpdateChecks() {
        try {
            UpdateCheckReceiver.schedule(context);
        } catch (RuntimeException e) {
            log.warn(SRC, "update alarm not set: " + e, null);
        }
        java.util.concurrent.ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
                new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "ple-update-check");
                        t.setDaemon(true);
                        return t;
                    }
                });
        timer.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                checkUpdatesIfDue(UpdateCheckReceiver.DUE_AFTER_MS);
                flushErrorReports();
            }
        }, 3, 60, java.util.concurrent.TimeUnit.MINUTES);
        timer.schedule(new Runnable() {
            @Override
            public void run() {
                flushErrorReports(); // crashes queued before the last restart
            }
        }, 1, java.util.concurrent.TimeUnit.MINUTES);
    }

    /** Queues an anonymous error report (if the user did not turn them off) and sends the queue. */
    private void reportError(String tweakId, Throwable error) {
        try {
            if (!net.ple.engine.crash.ErrorReports.enabled(context)) {
                return;
            }
            Manifest m = tweaks.manifest(tweakId);
            String target = m != null && !m.targets().isEmpty() ? m.targets().get(0).packageName() : null;
            StringBuilder recent = new StringBuilder();
            List<EngineLogImpl.Entry> entries = log.snapshot();
            for (int i = Math.max(0, entries.size() - 200); i < entries.size(); i++) {
                recent.append(entries.get(i)).append('\n');
            }
            net.ple.engine.crash.ErrorReports.tweakError(context, tweakId,
                    m != null ? String.valueOf(m.version()) : null, target, error, recent.toString());
            flushErrorReports();
        } catch (Throwable ignored) {
            // Reporting must never break the engine.
        }
    }

    private void flushErrorReports() {
        try {
            if (net.ple.engine.crash.ErrorReports.enabled(context)) {
                net.ple.engine.crash.ErrorReports.flush(context, upstream.client());
            }
        } catch (Throwable ignored) {
            // retried at the next flush
        }
    }

    private final Object updateCheckLock = new Object();
    private boolean updateCheckQueued;

    /**
     * Runs the update checks on the worker if the last one (wall clock, kept across restarts) is older than
     * {@code minAgeMs}. Never more than one queued at a time.
     */
    void checkUpdatesIfDue(long minAgeMs) {
        final android.content.SharedPreferences prefs =
                context.getSharedPreferences("ple-app-update", Context.MODE_PRIVATE);
        long last = prefs.getLong("last_check", 0);
        long now = System.currentTimeMillis();
        // A clock set back (last in the future) counts as due.
        if (last <= now && now - last < minAgeMs) {
            return;
        }
        synchronized (updateCheckLock) {
            if (updateCheckQueued) {
                return;
            }
            updateCheckQueued = true;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    try {
                        ensureRestored();
                        repoManager().refresh(trustStore(), state.developerMode());
                    } catch (Throwable e) {
                        log.warn(SRC, "background repository refresh failed: " + e, null);
                    }
                    notifyUpdates();
                    AppUpdate.check(context, upstream, log);
                    prefs.edit().putLong("last_check", System.currentTimeMillis()).commit();
                } finally {
                    synchronized (updateCheckLock) {
                        updateCheckQueued = false;
                    }
                }
            }
        });
    }

    public void update(final String id, final boolean allowAllTraffic, final Callback cb) {
        run("UPDATE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return withConsent(allowAllTraffic, new Op() {
                    @Override
                    public String run() throws Exception {
                        String done = executeRepoRequest(Request.builder().update(id).build(), "update " + id);
                        notifyUpdates();
                        return done;
                    }
                });
            }
        });
    }

    public void updateAll(final boolean allowAllTraffic, final Callback cb) {
        run("UPDATE_ALL", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return withConsent(allowAllTraffic, new Op() {
                    @Override
                    public String run() throws Exception {
                        String done = executeRepoRequest(Request.builder().updateAll().build(), "update all");
                        notifyUpdates();
                        return done;
                    }
                });
            }
        });
    }

    private RepoManager repoManager() throws IOException {
        if (repoManager == null) {
            repoManager = new RepoManager(root, upstream, log);
        }
        return repoManager;
    }

    private static String key(Manifest m) {
        return m.id() + "@" + m.version();
    }

    private static String describeAction(Action a) {
        Manifest m = a.to() != null ? a.to() : a.from();
        return a.type() + " " + a.id() + (m != null ? " " + m.version() : "");
    }

    /** Resolver over installed packages plus every cached repository index; fills {@code sources} by id@version. */
    private Resolution resolveWithRepos(Request request, Map<String, RepoManager.Source> sources) throws Exception {
        List<AvailablePackage> available = new ArrayList<AvailablePackage>();
        for (RepoManager.Source s : repoManager().available()) {
            String k = key(s.entry.manifest());
            if (!sources.containsKey(k)) {
                sources.put(k, s);
                available.add(new AvailablePackage(s.entry.manifest(), s.repoUrl));
            }
        }
        return new Resolver(installedPackages(), available, filter()).resolve(request);
    }

    /**
     * Resolves, downloads and verifies every package the plan needs, then applies the plan in order. Nothing on the
     * device changes until all downloads passed size, SHA-256, signature and index-mismatch checks (spec §7.1).
     */
    private String executeRepoRequest(Request request, String what) throws Exception {
        Map<String, RepoManager.Source> sources = new HashMap<String, RepoManager.Source>();
        Resolution res = resolveWithRepos(request, sources);
        if (!res.isPlan()) {
            throw new IllegalStateException("cannot " + what + ": " + res.refusal());
        }
        List<Action> actions = res.plan().actions();
        if (actions.isEmpty()) {
            return what + ": nothing to do";
        }
        File downloads = new File(root, "downloads");
        if (!downloads.isDirectory() && !downloads.mkdirs()) {
            throw new IOException("Cannot create " + downloads);
        }
        TrustStore trust = trustStore();
        Map<String, File> files = new HashMap<String, File>();
        Map<String, Manifest> verified = new HashMap<String, Manifest>();
        try {
            for (Action a : actions) {
                if (!needsPackage(a)) {
                    continue;
                }
                RepoManager.Source src = sources.get(key(a.to()));
                if (src == null) {
                    throw new IllegalStateException("no repository offers " + key(a.to()));
                }
                File f = new File(downloads, a.id() + ".ple");
                repoManager().download(src, f);
                VerificationReport report = tweaks.verify(f, trust);
                if (!report.isAcceptable(state.developerMode())) {
                    throw new SecurityException(a.id() + " rejected: " + (report.hasErrors() ? report.issues()
                            : "signature " + report.signature() + " (enable developer mode for untrusted packages)"));
                }
                if (!src.entry.matchesPackage(report.manifest())) {
                    throw new SecurityException("index-mismatch: " + key(a.to())
                            + " differs from the repository index entry");
                }
                files.put(a.id(), f);
                verified.put(a.id(), report.manifest());
            }
            List<String> done = new ArrayList<String>();
            try {
                for (Action a : actions) {
                    applyAction(a, files.get(a.id()), verified.get(a.id()));
                    done.add(describeAction(a));
                }
            } catch (Exception e) {
                state.save();
                applySystemQuietly();
                throw new IllegalStateException(what + " stopped after " + done + ": " + e.getMessage(), e);
            }
            state.save();
            applySystem();
            return what + ": " + done;
        } finally {
            for (File f : files.values()) {
                f.delete();
            }
        }
    }

    private static boolean needsPackage(Action a) {
        switch (a.type()) {
            case INSTALL:
            case UPGRADE:
            case DOWNGRADE:
            case REINSTALL:
                return true;
            default:
                return false;
        }
    }

    private void applyAction(Action a, File file, Manifest m) throws Exception {
        String id = a.id();
        switch (a.type()) {
            case INSTALL:
                tweaks.store(file, m);
                state.putTweak(id, m.version().toString(), true);
                start(m);
                break;
            case UPGRADE:
            case DOWNGRADE:
            case REINSTALL: {
                EngineState.TweakRecord r = state.tweak(id);
                boolean enabled = loaded.containsKey(id) || (r != null && r.enabled);
                stop(id);
                tweaks.store(file, m);
                state.putTweak(id, m.version().toString(), enabled);
                if (enabled) {
                    start(m);
                }
                break;
            }
            case ENABLE: {
                Manifest installed = tweaks.manifest(id);
                start(installed);
                state.putTweak(id, installed.version().toString(), true);
                break;
            }
            case DISABLE:
                stop(id);
                if (state.tweak(id) != null) {
                    state.tweak(id).enabled = false;
                }
                break;
            case REMOVE:
                stop(id);
                tweaks.delete(id);
                state.removeTweak(id);
                break;
            default:
                throw new IllegalStateException("unsupported action " + a);
        }
    }

    private List<Model.AvailableTweak> doBrowse(String queryText) throws Exception {
        String q = queryText != null ? queryText.trim().toLowerCase(java.util.Locale.US) : "";
        Map<String, List<RepoManager.Source>> byId = new LinkedHashMap<String, List<RepoManager.Source>>();
        for (RepoManager.Source s : repoManager().available()) {
            String id = s.entry.manifest().id();
            if (!byId.containsKey(id)) {
                byId.put(id, new ArrayList<RepoManager.Source>());
            }
            byId.get(id).add(s);
        }
        CandidateFilter f = filter();
        List<Model.AvailableTweak> out = new ArrayList<Model.AvailableTweak>();
        for (Map.Entry<String, List<RepoManager.Source>> e : byId.entrySet()) {
            RepoManager.Source bestOk = null;
            RepoManager.Source bestAny = null;
            String reason = null;
            for (RepoManager.Source s : e.getValue()) {
                Version v = s.entry.manifest().version();
                if (bestAny == null || v.compareTo(bestAny.entry.manifest().version()) > 0) {
                    bestAny = s;
                }
                String err = firstError(f.rejectReasons(s.entry.manifest()));
                if (err == null) {
                    if (bestOk == null || v.compareTo(bestOk.entry.manifest().version()) > 0) {
                        bestOk = s;
                    }
                } else if (reason == null) {
                    reason = err;
                }
            }
            RepoManager.Source pick = bestOk != null ? bestOk : bestAny;
            Model.AvailableTweak t = available(pick.entry.manifest(), pick);
            if (bestOk == null) {
                t.incompatibleReason = reason;
            }
            EngineState.TweakRecord r = state.tweak(e.getKey());
            if (r != null) {
                t.installedVersion = r.version;
                try {
                    t.updateAvailable = bestOk != null
                            && bestOk.entry.manifest().version().compareTo(Version.parse(r.version)) > 0;
                } catch (IllegalArgumentException ex) {
                    t.updateAvailable = false;
                }
            }
            if (q.length() == 0 || contains(t.id, q) || contains(t.name, q) || contains(t.description, q)) {
                out.add(t);
            }
        }
        Collections.sort(out, new java.util.Comparator<Model.AvailableTweak>() {
            @Override
            public int compare(Model.AvailableTweak a, Model.AvailableTweak b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private Model.AvailableTweak available(Manifest m, RepoManager.Source src) throws IOException {
        Model.AvailableTweak t = new Model.AvailableTweak();
        t.id = m.id();
        t.name = m.name();
        t.description = m.description();
        t.author = m.author().name();
        t.version = m.version().toString();
        if (src != null) {
            t.repoUrl = src.repoUrl;
            t.repoName = src.repoName;
            t.repoOfficial = RepoManager.isOfficial(src.repoUrl);
            t.size = src.entry.size();
            File icon = repoManager().iconFile(src.entry);
            t.iconPath = icon != null ? icon.getAbsolutePath() : null;
        }
        for (net.ple.format.manifest.Dependency d : m.depends()) {
            t.depends.add(d.id());
        }
        t.allTraffic = m.requires().contains(TlsFixCapability.ID);
        return t;
    }

    private static String firstError(List<Issue> issues) {
        for (Issue i : issues) {
            if (i.isError()) {
                return i.message();
            }
        }
        return null;
    }

    private static boolean contains(String hay, String needle) {
        return hay != null && hay.toLowerCase(java.util.Locale.US).contains(needle);
    }

    /** Like {@link #run} but does not log the (JSON) result on success. */
    private void query(final Callback cb, final Op op) {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    cb.done(true, op.run());
                } catch (Throwable e) {
                    log.warn(SRC, "query failed", e);
                    cb.done(false, e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            }
        });
    }

    private Manifest requireManifest(String id) {
        Manifest m = id != null ? tweaks.manifest(id) : null;
        if (m == null) {
            throw new IllegalArgumentException("not installed: " + id);
        }
        return m;
    }

    private Model.SystemInfo buildSystemInfo() throws Exception {
        Model.SystemInfo s = new Model.SystemInfo();
        s.sdkInt = android.os.Build.VERSION.SDK_INT;
        SuDetector.Result su = rootAccess.detect();
        s.rootState = su.found ? (activeInProcess.contains(RootCapability.ID) ? "available" : "needs_setup")
                : "unsupported";
        s.suType = su.found ? String.valueOf(su.flavor) : null;
        for (Capability c : capabilities) {
            boolean active = activeInProcess.contains(c.id());
            Capability.Status st = active ? null : c.check();
            s.capabilities.add(c.id() + " " + (active ? "ACTIVE" : st.availability + (st.reason != null
                    ? " " + st.reason : "")));
            if (c instanceof RedirectCapability) {
                s.redirectMode = ((RedirectCapability) c).mode().name().toLowerCase(java.util.Locale.US);
            }
            if (c instanceof HostsCapability && active) {
                s.hostsTarget = ((HostsCapability) c).target();
            }
            if (c instanceof CaTrustCapability && ((CaTrustCapability) c).restartRequired()) {
                s.restartRequired = true;
            }
        }
        s.caInstalledIn = state.capabilityData("ca_trust.file") != null ? "system-dir"
                : state.capabilityData("ca_trust.bks") != null ? "system-bks" : "none";
        s.mode = mode;
        if (MODE_VPN.equals(mode)) {
            s.vpnState = android.os.Build.VERSION.SDK_INT < 14 ? "unsupported"
                    : VpnController.isRunning() ? "running"
                    : VpnController.hasConsent(context) ? "stopped" : "needs_consent";
            s.vpnError = VpnController.lastError();
            s.vpnStats = VpnController.stats();
            for (Capability c : capabilities) {
                if (c instanceof CaTrustCapability && ((CaTrustCapability) c).isInUserStore()) {
                    s.caInstalledIn = "user";
                }
            }
        }
        s.caFingerprintSha256 = colons(pki.fingerprintIfPresent());
        s.upstream = upstream.describe();
        return s;
    }

    private Model.TweakInfo describe(Manifest m, SignatureStatus sig) {
        Model.TweakInfo t = new Model.TweakInfo();
        t.id = m.id();
        t.name = m.name();
        t.version = m.version().toString();
        t.description = m.description();
        t.author = m.author().name();
        File icon = tweaks.iconFile(m.id());
        t.iconPath = icon != null ? icon.getAbsolutePath() : null;
        AtomicLong n = requestCounts.get(m.id());
        t.requestCount = n != null ? n.get() : 0;
        if (sig != null) {
            t.signature = sig.kind().name();
            t.signatureKeyId = sig.keyId();
            t.signatureLabel = sig.label();
        }
        for (InterceptRule r : m.intercept()) {
            t.intercepts.add(r.mode().json() + " " + r.host() + " " + r.schemes() + " " + r.ports() + " " + r.paths());
        }
        t.requires.addAll(m.requires());
        t.allTraffic = m.requires().contains(TlsFixCapability.ID);
        for (net.ple.format.manifest.Dependency d : m.depends()) {
            t.depends.add(d.toString());
        }
        android.content.pm.PackageManager pm = context.getPackageManager();
        for (net.ple.format.manifest.Target target : m.targets()) {
            Model.Target mt = new Model.Target();
            mt.packageName = target.packageName();
            try {
                int code = pm.getPackageInfo(target.packageName(), 0).versionCode;
                mt.installed = true;
                mt.installedVersionCode = code;
                mt.versionMatches = target.matchesVersionCode(code);
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                mt.installed = false;
            }
            t.targets.add(mt);
        }
        t.remoteEndpoint = m.remote().allowed() ? m.remote().defaultEndpoint() : null;
        t.minSdk = m.android().minSdk();
        t.maxSdk = m.android().maxSdk();
        t.features.addAll(featureInfos(m));
        return t;
    }

    /** Signature status of an installed package, re-verified once per process (cached; cleared on key changes). */
    private SignatureStatus signatureOf(String id) {
        SignatureStatus s = signatures.get(id);
        if (s == null) {
            try {
                s = tweaks.verify(tweaks.packageFile(id), trustStore()).signature();
            } catch (IOException e) {
                log.warn(SRC, "cannot re-verify " + id, e);
            }
            if (s != null) {
                signatures.put(id, s);
            }
        }
        return s;
    }

    private Model.InstallPreview buildPreview(File source) throws Exception {
        Model.InstallPreview p = new Model.InstallPreview();
        if (!source.isFile()) {
            p.issues.add("ERROR no-such-file " + source);
            return p;
        }
        File copy = new File(root, "inspect.ple");
        copyFile(source, copy);
        try {
            VerificationReport report = tweaks.verify(copy, trustStore());
            for (Issue i : report.issues()) {
                p.issues.add(i.severity() + " " + i.code() + " " + i.message());
            }
            Manifest m = report.manifest();
            if (m == null) {
                return p;
            }
            SignatureStatus sig = report.signature();
            p.tweak = describe(m, sig);
            p.tweak.state = state.tweak(m.id()) == null ? "new" : "update";
            if (sig != null && sig.kind() == SignatureStatus.Kind.UNSIGNED) {
                p.warnings.add("This package is not signed. Anyone could have changed it.");
            } else if (sig != null && sig.kind() == SignatureStatus.Kind.UNKNOWN_KEY) {
                p.warnings.add("Signed with a key you do not trust yet (" + sig.keyId() + ").");
            }
            if (p.tweak.remoteEndpoint != null) {
                p.warnings.add("This tweak may send data through " + p.tweak.remoteEndpoint + ".");
            }
            if (!p.tweak.intercepts.isEmpty()) {
                p.warnings.add("It will intercept the traffic of the hosts listed.");
            }
            if (m.requires().contains(TlsFixCapability.ID)) {
                if (sig == null || sig.kind() != SignatureStatus.Kind.TRUSTED) {
                    p.issues.add("ERROR untrusted-all-traffic " + TlsFixCapability.ID
                            + " is allowed only for packages signed by a trusted key");
                }
            }
            DeviceProfile device = deviceProfile();
            Set<String> caps = implicitCapabilities(m);
            caps.addAll(m.requires());
            for (String cap : caps) {
                CapabilityStatus cs = device.capability(cap);
                p.capabilities.add(cap + " " + cs.state() + (cs.reason() != null ? " " + cs.reason() : ""));
            }
            Resolution res = new Resolver(installedPackages(), Collections.<AvailablePackage>emptyList(), filter())
                    .resolve(Request.builder().installFile(new AvailablePackage(m, source.getPath())).build());
            if (res.isPlan()) {
                for (Action a : res.plan().actions()) {
                    p.plan.add(a.type() + " " + a.id() + (a.to() != null ? " " + a.to().version() : ""));
                }
            } else {
                p.issues.add("ERROR cannot-install " + res.refusal());
            }
            boolean acceptable = report.isAcceptable(state.developerMode());
            if (!acceptable && !report.hasErrors()) {
                p.issues.add("ERROR untrusted-signature enable developer mode to install untrusted packages");
            }
            p.installable = acceptable && res.isPlan() && !p.issues.toString().contains("untrusted-all-traffic");
            return p;
        } finally {
            copy.delete();
        }
    }

    private String doUninstallCascade(String id, boolean cascade) throws Exception {
        if (state.tweak(id) == null) {
            throw new IllegalArgumentException("not installed: " + id);
        }
        Resolution res = new Resolver(installedPackages(), Collections.<AvailablePackage>emptyList(), filter())
                .resolve(Request.builder().uninstall(id).cascade(cascade).build());
        if (!res.isPlan()) {
            throw new IllegalStateException("cannot uninstall: " + refusalText(id, res));
        }
        List<String> done = new ArrayList<String>();
        for (Action a : res.plan().actions()) {
            if (a.type() == Action.Type.DISABLE) {
                stop(a.id());
                state.tweak(a.id()).enabled = false;
                done.add("disabled " + a.id());
            } else if (a.type() == Action.Type.REMOVE) {
                stop(a.id());
                tweaks.delete(a.id());
                state.removeTweak(a.id());
                signatures.remove(a.id());
                requestCounts.remove(a.id());
                done.add("uninstalled " + a.id());
            }
        }
        state.save();
        applySystem();
        return done.isEmpty() ? "nothing to do" : done.toString();
    }

    private List<Model.SettingValue> settingValues(Manifest m) throws IOException {
        StringMapFile user = tweaks.userSettings(m.id());
        StringMapFile secrets = tweaks.secrets(m.id());
        List<Model.SettingValue> out = new ArrayList<Model.SettingValue>();
        for (Setting s : m.settings()) {
            Model.SettingValue v = new Model.SettingValue();
            v.key = s.key();
            v.type = s.type().json();
            v.label = s.label();
            v.description = s.description();
            v.required = s.required();
            if (s.values() != null) {
                v.values.addAll(s.values());
            }
            v.min = s.min();
            v.max = s.max();
            v.maxLength = s.maxLength();
            v.defaultValue = s.defaultValue() != null ? String.valueOf(s.defaultValue()) : null;
            if (s.isSecret()) {
                v.secretSet = secrets.get(s.key()) != null;
            } else {
                v.value = user.get(s.key());
            }
            out.add(v);
        }
        if (isScoped(m)) {
            Model.SettingValue v = new Model.SettingValue();
            v.key = SCOPE_APPS_KEY;
            v.type = "string";
            v.label = "Also intercept for these apps";
            v.description = "With root, only the tweak's own apps are redirected. Pick other apps that should be too.";
            v.value = user.get(SCOPE_APPS_KEY);
            out.add(v);
        }
        return out;
    }

    /** True if the tweak's interception is limited to its apps (it has targets and intercepts hosts). */
    private static boolean isScoped(Manifest m) {
        return !m.targets().isEmpty() && !m.intercept().isEmpty();
    }

    /** Packages (or {@code @mediaserver}) of a {@link #SCOPE_APPS_KEY} value; invalid entries are dropped. */
    static List<String> scopeApps(String value) {
        List<String> out = new ArrayList<String>();
        if (value != null) {
            for (String pkg : value.split("[,;\\s]+")) {
                if (pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
                        || net.ple.engine.caps.TlsFixCapability.MEDIA_SERVER.equals(pkg)) {
                    out.add(pkg);
                }
            }
        }
        return out;
    }

    private String doSetSettings(Manifest m, Map<String, String> values) throws Exception {
        Map<String, Setting> declared = new LinkedHashMap<String, Setting>();
        for (Setting s : m.settings()) {
            declared.put(s.key(), s);
        }
        if (values.containsKey(SCOPE_APPS_KEY) && isScoped(m)) {
            Map<String, String> rest = new LinkedHashMap<String, String>(values);
            String v = rest.remove(SCOPE_APPS_KEY);
            StringBuilder clean = new StringBuilder();
            for (String pkg : scopeApps(v)) {
                clean.append(clean.length() > 0 ? "," : "").append(pkg);
            }
            tweaks.userSettings(m.id()).put(SCOPE_APPS_KEY, clean.length() == 0 ? null : clean.toString());
            String msg = rest.isEmpty() ? "saved app scope of " + m.id() : doSetSettings(m, rest);
            if (loaded.containsKey(m.id())) {
                applySystem(); // ADR-0019: new uids for the iptables owner rules
            }
            return msg;
        }
        for (Map.Entry<String, String> e : values.entrySet()) {
            Setting s = declared.get(e.getKey());
            if (s == null) {
                throw new IllegalArgumentException("unknown setting '" + e.getKey() + "'");
            }
            if (e.getValue() != null && e.getValue().length() > 0) {
                validateSetting(s, e.getValue());
            }
        }
        StringMapFile user = tweaks.userSettings(m.id());
        StringMapFile secrets = tweaks.secrets(m.id());
        int changed = 0;
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            Setting s = declared.get(e.getKey());
            String v = e.getValue().length() == 0 ? null : e.getValue();
            if (s.isSecret()) {
                log.addSecret(v);
                secrets.put(s.key(), v);
            } else {
                user.put(s.key(), v);
            }
            changed++;
        }
        if (loaded.containsKey(m.id())) {
            // The running tweak read its settings at load time: reload it so the new values apply.
            stop(m.id());
            start(m);
            if (m.requires().contains(TlsFixCapability.ID)) {
                applySystem(); // re-applies the TLSFix app selection (ADR-0016)
            }
        }
        return "saved " + changed + " setting(s) of " + m.id();
    }

    /** Checks one non-empty value against its manifest declaration (format spec §2.10). */
    static void validateSetting(Setting s, String v) {
        switch (s.type()) {
            case BOOL:
                if (!v.equals("true") && !v.equals("false")) {
                    throw new IllegalArgumentException(s.key() + ": expected true or false");
                }
                break;
            case INT:
                long n;
                try {
                    n = Long.parseLong(v);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(s.key() + ": not a whole number");
                }
                if ((s.min() != null && n < s.min()) || (s.max() != null && n > s.max())) {
                    throw new IllegalArgumentException(s.key() + ": out of range " + s.min() + ".." + s.max());
                }
                break;
            case ENUM:
                if (s.values() == null || !s.values().contains(v)) {
                    throw new IllegalArgumentException(s.key() + ": must be one of " + s.values());
                }
                break;
            default:
                if (s.maxLength() != null && v.length() > s.maxLength()) {
                    throw new IllegalArgumentException(s.key() + ": longer than " + s.maxLength() + " characters");
                }
                if (v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
                    throw new IllegalArgumentException(s.key() + ": must be a single line");
                }
        }
    }

    private String doCleanup() throws Exception {
        for (String id : new ArrayList<String>(loaded.keySet())) {
            stop(id);
        }
        for (EngineState.TweakRecord r : state.tweaks()) {
            r.enabled = false;
        }
        state.save();
        applySystem();
        List<String> left = new ArrayList<String>();
        boolean restart = false;
        for (Capability c : capabilities) {
            if (activeInProcess.contains(c.id()) || state.activeCapabilities().contains(c.id())) {
                left.add(c.id());
            }
            if (c instanceof CaTrustCapability && ((CaTrustCapability) c).restartRequired()) {
                restart = true;
            }
        }
        if (!left.isEmpty()) {
            throw new IllegalStateException("could not tear down " + left + "; see the log");
        }
        return "all tweaks disabled; hosts, redirect and CA store restored"
                + (restart ? ". Restart the phone so running apps stop trusting the PLE CA" : "");
    }

    private String doRegenerateCa() throws Exception {
        CaTrustCapability ca = null;
        for (Capability c : capabilities) {
            if (c instanceof CaTrustCapability) {
                ca = (CaTrustCapability) c;
            }
        }
        boolean active = ca != null && activeInProcess.contains(CaTrustCapability.ID);
        if (active) {
            ca.teardown();
        }
        pki.regenerate();
        if (server != null) {
            server.clearTlsCache();
        }
        if (active) {
            ca.setup();
        }
        state.save();
        return "new device CA " + pki.fingerprintIfPresent() + (active ? " installed" : "");
    }

    // Deliberately world-readable: it is the PUBLIC CA certificate, exported so the user can install or inspect it.
    @android.annotation.SuppressLint("SetWorldReadable")
    private String doExportCa() throws Exception {
        File dir = context.getExternalCacheDir();
        if (dir == null) {
            dir = context.getCacheDir();
        }
        File out = new File(dir, "ple-device-ca.pem");
        JsonFiles.writeAtomically(out, pki.certificatePem().getBytes("UTF-8"));
        if (!out.setReadable(true, false)) {
            log.warn(SRC, "could not make " + out + " world-readable", null);
        }
        return out.getPath();
    }

    private String doRepair() throws Exception {
        List<String> fixed = new ArrayList<String>();
        for (Capability c : capabilities) {
            if (activeInProcess.contains(c.id()) && !c.isInPlace()) {
                log.warn(SRC, c.id() + " is not in place; setting it up again", null);
                c.setup();
                fixed.add(c.id());
            }
        }
        applySystem();
        return fixed.isEmpty() ? "everything in place" : "repaired " + fixed;
    }

    /**
     * Refusal text for the UI. For dependency refusals it starts with {@code has-dependents: [ids]} so the manager can
     * offer a cascade (the UI matches on that code).
     */
    private String refusalText(String id, Resolution res) {
        if (!res.refusal().hasCode(net.ple.format.resolve.Reason.HAS_DEPENDENTS)) {
            return res.refusal().toString();
        }
        Manifest target = tweaks.manifest(id);
        Set<String> names = new HashSet<String>();
        names.add(id);
        if (target != null) {
            names.addAll(target.provides());
        }
        List<String> dependents = new ArrayList<String>();
        for (EngineState.TweakRecord r : state.tweaks()) {
            Manifest m = r.enabled && !r.id.equals(id) ? tweaks.manifest(r.id) : null;
            if (m == null) {
                continue;
            }
            for (net.ple.format.manifest.Dependency d : m.depends()) {
                if (names.contains(d.id())) {
                    dependents.add(r.id);
                    break;
                }
            }
        }
        return net.ple.format.resolve.Reason.HAS_DEPENDENTS + ": " + dependents + " depend on " + id + "\n"
                + res.refusal();
    }

    /** {@code ab12cd...} to {@code AB:12:CD:...}; {@code null} stays {@code null}. */
    static String colons(String hex) {
        if (hex == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(hex.length() * 3 / 2);
        for (int i = 0; i + 1 < hex.length(); i += 2) {
            if (sb.length() > 0) {
                sb.append(':');
            }
            sb.append(hex.substring(i, i + 2).toUpperCase(java.util.Locale.US));
        }
        return sb.toString();
    }

    private StringMapFile userKeys() throws IOException {
        return new StringMapFile(new File(root, "trusted-keys.json"));
    }

    private static String labelOf(String stored) {
        int nl = stored.indexOf('\n');
        return nl >= 0 ? stored.substring(0, nl) : stored;
    }

    private static Model.TrustedKey trustedKey(String keyId, String label, boolean builtIn) {
        Model.TrustedKey k = new Model.TrustedKey();
        k.keyId = keyId;
        k.label = label;
        k.builtIn = builtIn;
        return k;
    }

    /** keyId to label of keys bundled in assets/trusted-keys (repository keys; the e2e key in debug builds). */
    private Map<String, String> builtInKeys() throws IOException {
        Map<String, String> out = new LinkedHashMap<String, String>();
        AssetManager assets = context.getAssets();
        String[] names = assets.list("trusted-keys");
        if (names != null) {
            for (String n : names) {
                if (!n.endsWith(".pub")) {
                    continue;
                }
                try {
                    KeyFiles.ParsedPublicKey k = KeyFiles.parsePublic(readAsset(assets, "trusted-keys/" + n));
                    out.put(k.key().keyId(), k.comment().length() > 0 ? k.comment() : n);
                } catch (FormatException e) {
                    log.warn(SRC, "ignoring bad trusted key " + n, e);
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Worker-thread implementation

    private interface Op {
        String run() throws Exception;
    }

    private void run(final String name, final Callback cb, final Op op) {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String msg = op.run();
                    log.info(SRC, name + ": " + msg);
                    cb.done(true, msg);
                } catch (Throwable e) {
                    log.error(SRC, name + " failed", e);
                    cb.done(false, e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            }
        });
    }

    private void ensureRestored() throws Exception {
        if (restored) {
            return;
        }
        state = EngineState.load(new File(root, "state.json"));
        File backups = new File(root, "backup");
        capabilities.clear();
        capabilities.add(new RootCapability(rootAccess));
        capabilities.add(new CaTrustCapability(rootAccess, pki, state, backups, log));
        capabilities.add(new RedirectCapability(rootAccess, context.getApplicationInfo().sourceDir, TLS_PORT,
                HTTP_PORT, log));
        capabilities.add(new HostsCapability(rootAccess, backups, log));
        capabilities.add(new VpnCapability(context, log));
        capabilities.add(tlsFix = new TlsFixCapability(context, rootAccess, pki, upstream, log, new TlsFixCapability.Mode() {
            @Override
            public boolean vpn() {
                return MODE_VPN.equals(mode);
            }
        }));
        updateMode();
        log.info(SRC, "interception mode: " + mode);
        restored = true;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                // With root the full debuggerd backtrace of an earlier crash is readable; no new su prompt.
                net.ple.root.RootShell shell = MODE_ROOT.equals(mode) ? rootAccess.existingShell() : null;
                java.io.File report = net.ple.engine.crash.CrashReports.scanAndNotify(context, shell);
                if (report != null) {
                    log.warn(SRC, "previous crash found, report saved: " + report.getName(), null);
                }
            }
        });
        for (EngineState.TweakRecord r : state.tweaks()) {
            if (!r.enabled) {
                continue;
            }
            Manifest m = tweaks.manifest(r.id);
            try {
                if (m == null) {
                    throw new IOException("package files missing");
                }
                restoring = true; // consent was given when the tweak was enabled (ADR-0016)
                start(m);
            } catch (Exception e) {
                log.error(r.id, "cannot reload; disabling", e);
                reportError(r.id, e);
                r.enabled = false;
            } finally {
                restoring = false;
            }
        }
        if (MODE_VPN.equals(mode) && !loaded.isEmpty() && !VpnController.hasConsent(context)) {
            // Android before 5.0 forgets at every restart that the user allowed the VPN, and only a screen can ask.
            log.warn(SRC, "the VPN has to be allowed again; waiting for the user", null);
            Notifications.allowVpn(context);
            return;
        }
        applySystem();
    }

    private TrustStore trustStore() throws IOException {
        TrustStore trust = TrustStore.EMPTY;
        AssetManager assets = context.getAssets();
        String[] names = assets.list("trusted-keys");
        if (names != null) {
            for (String n : names) {
                if (!n.endsWith(".pub")) {
                    continue;
                }
                try {
                    KeyFiles.ParsedPublicKey k = KeyFiles.parsePublic(readAsset(assets, "trusted-keys/" + n));
                    trust = trust.with(k.key(), k.comment().length() > 0 ? k.comment() : n);
                } catch (FormatException e) {
                    log.warn(SRC, "ignoring bad trusted key " + n, e);
                }
            }
        }
        for (Map.Entry<String, String> e : userKeys().snapshot().entrySet()) {
            String stored = e.getValue();
            int nl = stored.indexOf('\n');
            try {
                KeyFiles.ParsedPublicKey k = KeyFiles.parsePublic((stored.substring(nl + 1) + "\n").getBytes("UTF-8"));
                trust = trust.with(k.key(), labelOf(stored));
            } catch (FormatException ex) {
                log.warn(SRC, "ignoring bad user key " + e.getKey(), ex);
            }
        }
        return trust;
    }

    private static byte[] readAsset(AssetManager assets, String name) throws IOException {
        InputStream in = assets.open(name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private DeviceProfile deviceProfile() {
        Map<String, CapabilityStatus> caps = new HashMap<String, CapabilityStatus>();
        for (Capability c : capabilities) {
            Capability.Status s = activeInProcess.contains(c.id())
                    ? new Capability.Status(Capability.Availability.AVAILABLE, null) : c.check();
            switch (s.availability) {
                case AVAILABLE:
                    caps.put(c.id(), CapabilityStatus.available());
                    break;
                case NEEDS_SETUP:
                    caps.put(c.id(), CapabilityStatus.needsSetup());
                    break;
                default:
                    caps.put(c.id(), CapabilityStatus.unsupported(s.reason != null ? s.reason : "unsupported"));
            }
        }
        caps.put("xposed", CapabilityStatus.unsupported("Xposed bridge arrives in Phase 6"));
        return new DeviceProfile(android.os.Build.VERSION.SDK_INT, Sdk.VERSION, caps);
    }

    private CandidateFilter filter() {
        final DeviceProfile device = deviceProfile();
        return new CandidateFilter() {
            @Override
            public List<Issue> rejectReasons(Manifest manifest) {
                List<Issue> issues = new ArrayList<Issue>(Installability.check(manifest, device));
                if (!MODE_VPN.equals(mode)) {
                    for (InterceptRule r : manifest.intercept()) {
                        if (r.isWildcard()) {
                            issues.add(Issue.error("$.intercept", Installability.WILDCARD_NEEDS_VPN,
                                    "wildcard host " + r.host() + " works only in VPN mode"));
                            break;
                        }
                    }
                }
                for (String cap : implicitCapabilities(manifest)) {
                    CapabilityStatus s = device.capability(cap);
                    if (!s.isUsable()) {
                        issues.add(Issue.error("$.intercept", Installability.CAPABILITY_UNSUPPORTED,
                                "root mode needs '" + cap + "': " + s.reason()));
                    }
                }
                return issues;
            }
        };
    }

    private List<InstalledPackage> installedPackages() {
        List<InstalledPackage> out = new ArrayList<InstalledPackage>();
        for (EngineState.TweakRecord r : state.tweaks()) {
            Manifest m = tweaks.manifest(r.id);
            if (m != null) {
                out.add(new InstalledPackage(m, r.enabled));
            }
        }
        return out;
    }

    private String doInstallFile(File source) throws Exception {
        if (!source.isFile()) {
            throw new IOException("no such file: " + source);
        }
        // Work on a private copy so the verified bytes are the stored bytes.
        File copy = new File(root, "incoming.ple");
        copyFile(source, copy);
        try {
            VerificationReport report = tweaks.verify(copy, trustStore());
            if (!report.isAcceptable(state.developerMode())) {
                throw new SecurityException("package rejected: " + (report.hasErrors() ? report.issues()
                        : "signature " + report.signature() + " (enable developer mode for untrusted packages)"));
            }
            Manifest m = report.manifest();
            if (m.requires().contains(TlsFixCapability.ID)
                    && report.signature().kind() != SignatureStatus.Kind.TRUSTED) {
                throw new SecurityException(TlsFixCapability.ID + " is allowed only for packages signed by a trusted key");
            }
            if (m.requires().contains(TlsFixCapability.ID) && !opAllowsAllTraffic) {
                throw new SecurityException(m.id() + " needs access to all network traffic; the user has not allowed it");
            }
            Resolution res = new Resolver(installedPackages(), Collections.<AvailablePackage>emptyList(), filter())
                    .resolve(Request.builder().installFile(new AvailablePackage(m, source.getPath())).build());
            if (!res.isPlan()) {
                throw new IllegalStateException("cannot install: " + res.refusal());
            }
            for (Action a : res.plan().actions()) {
                if (!a.id().equals(m.id())) {
                    throw new IllegalStateException("install " + a.id() + " first (repositories arrive in Phase 4)");
                }
            }
            boolean wasEnabled = loaded.containsKey(m.id());
            if (wasEnabled) {
                stop(m.id());
            }
            tweaks.store(copy, m);
            state.putTweak(m.id(), m.version().toString(), wasEnabled);
            if (wasEnabled) {
                start(m);
            }
            state.save();
            applySystem();
            return "installed " + m + " (signature " + report.signature().kind() + ")";
        } finally {
            copy.delete();
        }
    }

    private String doEnable(String id) throws Exception {
        if (state.tweak(id) == null) {
            throw new IllegalArgumentException("not installed: " + id);
        }
        Resolution res = new Resolver(installedPackages(), Collections.<AvailablePackage>emptyList(), filter())
                .resolve(Request.builder().enable(id).build());
        if (!res.isPlan()) {
            throw new IllegalStateException("cannot enable: " + res.refusal());
        }
        List<String> started = new ArrayList<String>();
        try {
            for (Action a : res.plan().actions()) {
                if (a.type() != Action.Type.ENABLE) {
                    throw new IllegalStateException("plan needs " + a + " (repositories arrive in Phase 4)");
                }
                Manifest m = tweaks.manifest(a.id());
                start(m);
                state.putTweak(m.id(), m.version().toString(), true);
                started.add(m.id());
            }
            applySystem();
        } catch (Exception e) {
            for (String s : started) {
                stop(s);
                state.tweak(s).enabled = false;
            }
            applySystemQuietly();
            throw e;
        } finally {
            state.save();
        }
        return "enabled " + started;
    }

    private String doDisable(String id, boolean cascade) throws Exception {
        if (state.tweak(id) == null) {
            throw new IllegalArgumentException("not installed: " + id);
        }
        Resolution res = new Resolver(installedPackages(), Collections.<AvailablePackage>emptyList(),
                filter()).resolve(Request.builder().disable(id).cascade(cascade).build());
        if (!res.isPlan()) {
            throw new IllegalStateException("cannot disable: " + refusalText(id, res));
        }
        List<String> stopped = new ArrayList<String>();
        for (Action a : res.plan().actions()) {
            if (a.type() == Action.Type.DISABLE) {
                stop(a.id());
                state.tweak(a.id()).enabled = false;
                allTrafficConsent.remove(a.id());
                stopped.add(a.id());
            }
        }
        state.save();
        applySystem();
        return "disabled " + stopped;
    }

    private String doUninstall(String id) throws Exception {
        EngineState.TweakRecord r = state.tweak(id);
        if (r == null) {
            throw new IllegalArgumentException("not installed: " + id);
        }
        if (r.enabled || loaded.containsKey(id)) {
            doDisable(id, false);
        }
        tweaks.delete(id);
        allTrafficConsent.remove(id);
        state.removeTweak(id);
        state.save();
        return "uninstalled " + id;
    }

    private void start(Manifest m) throws Exception {
        if (loaded.containsKey(m.id())) {
            return;
        }
        if (m.requires().contains(TlsFixCapability.ID) && !allTrafficConsent.contains(m.id())) {
            // ADR-0016: the user must have confirmed (twice, in the UI) for this very operation.
            if (!opAllowsAllTraffic && !restoring) {
                throw new SecurityException(m.id() + " needs access to all network traffic ("
                        + TlsFixCapability.ID + "); the user has not allowed it");
            }
            allTrafficConsent.add(m.id());
        }
        TweakManager.Loaded t = tweaks.load(m, featureGate(m));
        loaded.put(m.id(), t);
        routes.publish(m.id(), t.extendsIds, counted(m.id(), t.routes));
    }

    /** Wraps each route's handler so handled requests are counted per tweak. */
    private List<Route> counted(String id, List<Route> in) {
        AtomicLong counter = requestCounts.get(id);
        if (counter == null) {
            counter = new AtomicLong();
            requestCounts.put(id, counter);
        }
        final AtomicLong c = counter;
        List<Route> out = new ArrayList<Route>(in.size());
        for (final Route r : in) {
            out.add(new Route(r.tweakId(), r.method(), r.host(), r.pattern(), new net.ple.sdk.Handler() {
                @Override
                public Response handle(net.ple.sdk.Request request) throws Exception {
                    c.incrementAndGet();
                    return r.handler().handle(request);
                }
            }));
        }
        return out;
    }

    private void stop(String id) {
        TweakManager.Loaded t = loaded.remove(id);
        routes.remove(id);
        tweakHost.forget(id);
        if (t != null) {
            tweaks.unload(t);
        }
    }

    /** Interception plumbing a manifest needs in the current mode (declared {@code requires} come on top). */
    Set<String> implicitCapabilities(Manifest m) {
        return implicitCapabilities(m, MODE_VPN.equals(mode));
    }

    /** Capabilities a manifest needs: root mode uses root + redirect + hosts, VPN mode uses vpn (ADR-0014). */
    static Set<String> implicitCapabilities(Manifest m, boolean vpnMode) {
        Set<String> caps = new LinkedHashSet<String>();
        if (!m.intercept().isEmpty() && vpnMode) {
            caps.add(VpnCapability.ID);
        } else if (!m.intercept().isEmpty()) {
            caps.add(RootCapability.ID);
            caps.add(RedirectCapability.ID);
            caps.add(HostsCapability.ID);
        }
        for (InterceptRule r : m.intercept()) {
            if (r.schemes().contains("https") && r.mode() == InterceptRule.Mode.HANDLE) {
                caps.add(CaTrustCapability.ID);
            }
        }
        return caps;
    }

    /**
     * Makes the system match the enabled tweaks: sets up needed capabilities (in order), rebuilds the server for
     * the current hosts, syncs redirect and hosts, tears down what is no longer needed (in reverse order).
     */
    private void applySystem() throws Exception {
        Set<String> needed = new HashSet<String>();
        Map<String, String> hosts = new LinkedHashMap<String, String>();
        List<List<InterceptRule>> interceptedRules = new ArrayList<List<InterceptRule>>();
        Map<String, Set<String>> scopedApps = new HashMap<String, Set<String>>();
        Set<String> unscopedHosts = new HashSet<String>();
        for (TweakManager.Loaded t : loaded.values()) {
            needed.addAll(implicitCapabilities(t.manifest));
            needed.addAll(t.manifest.requires());
            // Capabilities of optional features only when the feature is on (ADR-0015).
            needed.addAll(t.features.requiredCapabilities(t.manifest));
            List<InterceptRule> rules = new ArrayList<InterceptRule>();
            for (InterceptRule r : t.manifest.intercept()) {
                if (!r.isWildcard() || MODE_VPN.equals(mode)) {
                    hosts.put(r.host(), state.addressFor(r.host()));
                    rules.add(r);
                    // ADR-0019: a host is intercepted only for its tweaks' targets (plus apps), unless a tweak
                    // without targets intercepts it too.
                    if (t.manifest.targets().isEmpty()) {
                        unscopedHosts.add(r.host());
                    } else {
                        Set<String> apps = scopedApps.get(r.host());
                        if (apps == null) {
                            apps = new HashSet<String>();
                            scopedApps.put(r.host(), apps);
                        }
                        for (net.ple.format.manifest.Target target : t.manifest.targets()) {
                            apps.add(target.packageName());
                        }
                        apps.addAll(r.apps());
                        apps.addAll(scopeApps(tweaks.userSettings(t.manifest.id()).get(SCOPE_APPS_KEY)));
                    }
                }
            }
            interceptedRules.add(rules);
        }
        // Unmatched paths of a host go to the real server unless a handle rule claims the whole host (ADR-0009).
        Set<String> passthrough = net.ple.engine.core.route.PassthroughPolicy.passthroughHosts(interceptedRules);
        if (tlsFix != null) {
            tlsFix.setIncludedPackages(tlsFixSelection());
        }
        for (Capability c : capabilities) {
            if (needed.contains(c.id()) && !activeInProcess.contains(c.id())) {
                log.info(SRC, "setting up capability " + c.id());
                c.setup();
                activeInProcess.add(c.id());
                state.setCapabilityActive(c.id(), true);
                state.save();
            }
        }
        addressToHost.clear();
        for (Map.Entry<String, String> e : hosts.entrySet()) {
            addressToHost.put(e.getValue(), e.getKey());
        }
        passthroughHosts.clear();
        passthroughHosts.addAll(passthrough);
        rebuildServer(hosts);
        Map<String, Set<Integer>> scopes = scopes(hosts, scopedApps, unscopedHosts);
        for (int i = capabilities.size() - 1; i >= 0; i--) {
            Capability c = capabilities.get(i);
            if (c instanceof RedirectCapability) {
                ((RedirectCapability) c).setScopes(scopes, net.ple.engine.net.PassthroughServer.TLS_PORT,
                        net.ple.engine.net.PassthroughServer.HTTP_PORT);
            }
            if (activeInProcess.contains(c.id())) {
                c.sync(hosts);
            }
        }
        for (int i = capabilities.size() - 1; i >= 0; i--) {
            Capability c = capabilities.get(i);
            boolean persisted = state.activeCapabilities().contains(c.id());
            if (!needed.contains(c.id()) && (activeInProcess.contains(c.id()) || persisted)) {
                log.info(SRC, "tearing down capability " + c.id());
                if (!activeInProcess.contains(c.id()) && c.check().availability
                        == Capability.Availability.UNSUPPORTED) {
                    log.warn(SRC, c.id() + " left from an earlier run but unavailable now", null);
                } else {
                    c.teardown();
                }
                activeInProcess.remove(c.id());
                state.setCapabilityActive(c.id(), false);
                state.save();
            }
        }
        state.save();
    }

    /** Per 127.80 address: uids allowed to reach the engine (ADR-0019). Unscoped hosts are left out. */
    private Map<String, Set<Integer>> scopes(Map<String, String> hosts, Map<String, Set<String>> scopedApps,
            Set<String> unscopedHosts) {
        Map<String, Set<Integer>> out = new HashMap<String, Set<Integer>>();
        android.content.pm.PackageManager pm = context.getPackageManager();
        for (Map.Entry<String, Set<String>> e : scopedApps.entrySet()) {
            String ip = hosts.get(e.getKey());
            if (ip == null || unscopedHosts.contains(e.getKey())) {
                continue;
            }
            Set<Integer> uids = new HashSet<Integer>();
            for (String pkg : e.getValue()) {
                if (net.ple.engine.caps.TlsFixCapability.MEDIA_SERVER.equals(pkg)) {
                    uids.add(Integer.valueOf(MEDIA_SERVER_UID));
                    continue;
                }
                try {
                    uids.add(Integer.valueOf(pm.getApplicationInfo(pkg, 0).uid));
                } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                    // not installed: nothing of it to intercept
                }
            }
            out.put(ip, uids);
        }
        return out;
    }

    /** Packages selected in the {@code includedApps} setting of every enabled TLSFix tweak (ADR-0016). */
    private Set<String> tlsFixSelection() throws IOException {
        Set<String> out = new LinkedHashSet<String>();
        for (TweakManager.Loaded t : loaded.values()) {
            if (!t.manifest.requires().contains(TlsFixCapability.ID)) {
                continue;
            }
            for (Model.SettingValue v : settingValues(t.manifest)) {
                if (!"includedApps".equals(v.key)) {
                    continue;
                }
                String value = v.value != null ? v.value : v.defaultValue;
                if (value != null) {
                    for (String pkg : value.split("[,;\\s]+")) {
                        if (pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
                                || net.ple.engine.caps.TlsFixCapability.MEDIA_SERVER.equals(pkg)) {
                            out.add(pkg);
                        }
                    }
                }
            }
        }
        return out;
    }

    private void applySystemQuietly() {
        try {
            applySystem();
        } catch (Exception e) {
            log.error(SRC, "rollback could not restore the system state", e);
        }
    }

    private void rebuildServer(Map<String, String> hosts) throws IOException {
        if (server != null) {
            server.stop();
            server = null;
        }
        if (passthroughServer != null) {
            passthroughServer.stop();
            passthroughServer = null;
        }
        if (hosts.isEmpty()) {
            return;
        }
        EngineServer.Builder b = new EngineServer.Builder()
                .certificates(pki)
                .hostMap(new HostAddressMap() {
                    @Override
                    public String hostFor(InetAddress localAddress) {
                        return addressToHost.get(localAddress.getHostAddress());
                    }
                })
                .dispatcher(new RequestDispatcher(routes, invoker, unmatched(), log))
                .rawStreams(new net.ple.engine.core.server.RawStreamDispatcher() {
                    @Override
                    public boolean serve(String host, java.io.InputStream in, java.io.OutputStream out)
                            throws IOException {
                        return tweakHost.serveRaw(host, in, out);
                    }
                })
                .log(log)
                // A connection holds its thread while idle (keep-alive, up to the idle timeout) and
                // for the whole of a streamed answer. Apps such as YouTube 14.x keep several TLS
                // connections open at once, the media server streams video over others and a chat
                // tweak may hold one for good: with the default eight, a new connection waited in
                // the queue until the app gave up its TLS handshake (verified on the Galaxy S4).
                .workers(64, 64);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        b.tlsEndpoint(new InetSocketAddress(loopback, TLS_PORT));
        b.httpEndpoint(new InetSocketAddress(loopback, HTTP_PORT));
        for (String ip : new LinkedHashSet<String>(hosts.values())) {
            InetAddress a = InetAddress.getByName(ip);
            b.tlsEndpoint(new InetSocketAddress(a, TLS_PORT));
            b.httpEndpoint(new InetSocketAddress(a, HTTP_PORT));
        }
        server = b.build();
        server.start();
        if (MODE_ROOT.equals(mode)) {
            // Tunnel for apps outside a host's scope (ADR-0019); unused unless iptables scopes the address.
            passthroughServer = new net.ple.engine.net.PassthroughServer(upstream,
                    new net.ple.engine.net.PassthroughServer.Hosts() {
                        @Override
                        public String hostFor(InetAddress localAddress) {
                            return addressToHost.get(localAddress.getHostAddress());
                        }
                    }, log);
            passthroughServer.start(new LinkedHashSet<String>(hosts.values()));
        }
        log.info(SRC, "server listening on " + hosts.values() + " + 127.0.0.1, ports " + TLS_PORT + "/" + HTTP_PORT);
    }

    /**
     * Passthrough for unmatched requests on hosts no tweak claims whole (explicit passthrough rules, or handle rules
     * with narrower path prefixes — see PassthroughPolicy); 404 + log on hosts a handle rule owns from "/".
     */
    private UnmatchedHandler unmatched() {
        final UnmatchedHandler notFound = RequestDispatcher.notFound(log);
        return new UnmatchedHandler() {
            private PassthroughHandler passthrough;

            @Override
            public Response handle(RequestImpl request) throws Exception {
                if (!passthroughHosts.contains(request.host())) {
                    return notFound.handle(request);
                }
                synchronized (this) {
                    if (passthrough == null) {
                        passthrough = new PassthroughHandler(upstream.client(), log);
                    }
                }
                Response out = passthrough.handle(request);
                tweakHost.passedThrough(request, out); // ADR-0017: headers only, never changes the answer
                return out;
            }
        };
    }

    private void recordFailure(final String tweakId, String kind) {
        boolean trip;
        synchronized (failures) {
            LinkedList<Long> times = failures.get(tweakId);
            if (times == null) {
                times = new LinkedList<Long>();
                failures.put(tweakId, times);
            }
            long now = System.currentTimeMillis();
            times.addLast(now);
            while (!times.isEmpty() && now - times.getFirst() > WATCHDOG_WINDOW_MS) {
                times.removeFirst();
            }
            trip = times.size() >= WATCHDOG_FAILURES;
            if (trip) {
                times.clear();
            }
        }
        if (trip) {
            log.error(tweakId, "watchdog: " + WATCHDOG_FAILURES + " failures in 60 s (last: " + kind
                    + "), disabling", null);
            disable(tweakId, new Callback() {
                @Override
                public void done(boolean ok, String message) {
                    Notifications.alert(context, "PLE: tweak disabled",
                            tweakId + " kept failing and was turned off");
                }
            });
        }
    }

    private static void copyFile(File from, File to) throws IOException {
        InputStream in = new java.io.FileInputStream(from);
        try {
            File dir = to.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("Cannot create " + dir);
            }
            java.io.OutputStream out = new java.io.FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }
}
