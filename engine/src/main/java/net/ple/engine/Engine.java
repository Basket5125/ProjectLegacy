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
import net.ple.engine.caps.CaTrustCapability;
import net.ple.engine.caps.Capability;
import net.ple.engine.caps.HostsCapability;
import net.ple.engine.caps.RedirectCapability;
import net.ple.engine.caps.RootCapability;
import net.ple.engine.core.dispatch.HandlerInvoker;
import net.ple.engine.core.dispatch.RequestDispatcher;
import net.ple.engine.core.dispatch.UnmatchedHandler;
import net.ple.engine.core.http.RequestImpl;
import net.ple.engine.core.route.RouteTable;
import net.ple.engine.core.server.EngineServer;
import net.ple.engine.core.spi.HostAddressMap;
import net.ple.engine.core.spi.TweakFailureListener;
import net.ple.engine.core.upstream.PassthroughHandler;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.pki.PkiStore;
import net.ple.engine.root.RootAccess;
import net.ple.engine.state.EngineState;
import net.ple.engine.tweak.TweakManager;
import net.ple.format.FormatException;
import net.ple.format.Issue;
import net.ple.format.install.CapabilityStatus;
import net.ple.format.install.DeviceProfile;
import net.ple.format.install.Installability;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.resolve.Action;
import net.ple.format.resolve.AvailablePackage;
import net.ple.format.resolve.CandidateFilter;
import net.ple.format.resolve.InstalledPackage;
import net.ple.format.resolve.Request;
import net.ple.format.resolve.Resolution;
import net.ple.format.resolve.Resolver;
import net.ple.format.sign.KeyFiles;
import net.ple.format.sign.TrustStore;
import net.ple.format.verify.VerificationReport;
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

    private static Engine instance;

    private final Context context;
    private final EngineLogImpl log = new EngineLogImpl();
    private final ExecutorService worker;
    private final File root;
    private final RootAccess rootAccess;
    private final PkiStore pki;
    private final UpstreamStack upstream;
    private final TweakManager tweaks;
    private final RouteTable routes = new RouteTable();
    private final HandlerInvoker invoker;
    /** Setup order; teardown runs in reverse. Hosts last: DNS points at us only once everything else is ready. */
    private final List<Capability> capabilities = new ArrayList<Capability>();
    private final Set<String> activeInProcess = new HashSet<String>();
    private final Map<String, TweakManager.Loaded> loaded = new LinkedHashMap<String, TweakManager.Loaded>();
    private final Map<String, String> addressToHost = new ConcurrentHashMap<String, String>();
    private final Set<String> passthroughHosts = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, LinkedList<Long>> failures = new HashMap<String, LinkedList<Long>>();
    private EngineState state;
    private EngineServer server;
    private boolean restored;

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
        this.invoker = new HandlerInvoker(4, HandlerInvoker.DEFAULT_TIMEOUT_MS, log, new TweakFailureListener() {
            @Override
            public void onHandlerFailure(String tweakId, String kind, Throwable error) {
                recordFailure(tweakId, kind);
            }
        });
        // The capability list is built in ensureRestored(): CaTrustCapability keeps its bookkeeping in the state.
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

    public void installFile(final String path, final Callback cb) {
        run("INSTALL_FILE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doInstallFile(new File(path));
            }
        });
    }

    public void enable(final String id, final Callback cb) {
        run("ENABLE", cb, new Op() {
            @Override
            public String run() throws Exception {
                ensureRestored();
                return doEnable(id);
            }
        });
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
        restored = true;
        for (EngineState.TweakRecord r : state.tweaks()) {
            if (!r.enabled) {
                continue;
            }
            Manifest m = tweaks.manifest(r.id);
            try {
                if (m == null) {
                    throw new IOException("package files missing");
                }
                start(m);
            } catch (Exception e) {
                log.error(r.id, "cannot reload; disabling", e);
                r.enabled = false;
            }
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
        caps.put("vpn", CapabilityStatus.unsupported("VPN mode arrives in Phase 5"));
        caps.put("xposed", CapabilityStatus.unsupported("Xposed bridge arrives in Phase 6"));
        return new DeviceProfile(android.os.Build.VERSION.SDK_INT, Sdk.VERSION, caps);
    }

    private CandidateFilter filter() {
        final DeviceProfile device = deviceProfile();
        return new CandidateFilter() {
            @Override
            public List<Issue> rejectReasons(Manifest manifest) {
                List<Issue> issues = new ArrayList<Issue>(Installability.check(manifest, device));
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
            throw new IllegalStateException("cannot disable: " + res.refusal());
        }
        List<String> stopped = new ArrayList<String>();
        for (Action a : res.plan().actions()) {
            if (a.type() == Action.Type.DISABLE) {
                stop(a.id());
                state.tweak(a.id()).enabled = false;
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
        state.removeTweak(id);
        state.save();
        return "uninstalled " + id;
    }

    private void start(Manifest m) throws Exception {
        if (loaded.containsKey(m.id())) {
            return;
        }
        TweakManager.Loaded t = tweaks.load(m);
        loaded.put(m.id(), t);
        routes.publish(m.id(), t.extendsIds, t.routes);
    }

    private void stop(String id) {
        TweakManager.Loaded t = loaded.remove(id);
        routes.remove(id);
        if (t != null) {
            tweaks.unload(t);
        }
    }

    /** Capabilities a manifest needs in root mode: declared {@code requires} plus the interception plumbing. */
    static Set<String> implicitCapabilities(Manifest m) {
        Set<String> caps = new LinkedHashSet<String>();
        if (!m.intercept().isEmpty()) {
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
        Set<String> passthrough = new HashSet<String>();
        for (TweakManager.Loaded t : loaded.values()) {
            needed.addAll(implicitCapabilities(t.manifest));
            needed.addAll(t.manifest.requires());
            for (InterceptRule r : t.manifest.intercept()) {
                if (!r.isWildcard()) {
                    hosts.put(r.host(), state.addressFor(r.host()));
                    if (r.mode() == InterceptRule.Mode.PASSTHROUGH) {
                        passthrough.add(r.host());
                    }
                }
            }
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
        for (int i = capabilities.size() - 1; i >= 0; i--) {
            Capability c = capabilities.get(i);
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
                .log(log);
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
        log.info(SRC, "server listening on " + hosts.values() + " + 127.0.0.1, ports " + TLS_PORT + "/" + HTTP_PORT);
    }

    /** Passthrough for hosts declared {@code mode: passthrough}; 404 + log for unmatched requests on handled hosts. */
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
                return passthrough.handle(request);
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
                    Notifications.alert(context, "P:Le: tweak disabled",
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
