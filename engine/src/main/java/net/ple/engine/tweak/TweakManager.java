package net.ple.engine.tweak;

import dalvik.system.DexClassLoader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.ple.engine.core.route.Route;
import net.ple.engine.core.route.TweakRouter;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.state.JsonFiles;
import net.ple.engine.state.StringMapFile;
import net.ple.format.manifest.InterceptRule;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParseResult;
import net.ple.format.manifest.ManifestParser;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.sign.TrustStore;
import net.ple.format.verify.PackageVerifier;
import net.ple.format.verify.VerificationReport;
import net.ple.sdk.Tweak;

/**
 * Installed tweak packages on disk and their loading (prompt §7). Layout under {@code files/ple}:
 * <pre>
 *   tweaks/&lt;id&gt;/code.jar        verified .ple (a zip with classes.dex; loaded by DexClassLoader)
 *   tweaks/&lt;id&gt;/manifest.json   extracted manifest
 *   tweaks/&lt;id&gt;/assets/...      extracted assets
 *   tweakdata/&lt;id&gt;/settings.json, secrets.json, storage.json
 * </pre>
 * Every file is re-hashed against CHECKSUMS while it is extracted ({@link PackageContents#extract}).
 */
public final class TweakManager {

    /** A tweak running in the engine. */
    public static final class Loaded {
        public final Manifest manifest;
        public final Tweak tweak;
        public final List<Route> routes;
        public final Set<String> extendsIds;
        /** Optional features active for this load (ADR-0015). */
        public final FeatureGate features;

        Loaded(Manifest manifest, Tweak tweak, List<Route> routes, Set<String> extendsIds, FeatureGate features) {
            this.features = features;
            this.manifest = manifest;
            this.tweak = tweak;
            this.routes = routes;
            this.extendsIds = extendsIds;
        }
    }

    private final File root;
    private final File dexOptDir;
    private final EngineLogImpl log;
    private final UpstreamStack upstream;
    private volatile TweakHost host = TweakHost.NONE;

    /** Engine services for tweak contexts created from now on (ADR-0017). */
    public void setHost(TweakHost host) {
        this.host = host != null ? host : TweakHost.NONE;
    }

    public TweakManager(File root, File dexOptDir, UpstreamStack upstream, EngineLogImpl log) {
        this.root = root;
        this.dexOptDir = dexOptDir;
        this.upstream = upstream;
        this.log = log;
    }

    public VerificationReport verify(File ple, TrustStore trust) throws IOException {
        return PackageVerifier.verify(ple, trust);
    }

    private File packageDir(String id) {
        return new File(new File(root, "tweaks"), id);
    }

    /** The installed tweak's {@code icon.png}, or null if the package has none. */
    public File iconFile(String id) {
        File f = new File(packageDir(id), "icon.png");
        return f.isFile() ? f : null;
    }

    /** The version before, kept while a new one takes its place. */
    private File previousDir(String id) {
        return new File(packageDir(id).getPath() + ".old");
    }

    /** Puts the version before back if PLE was stopped in the middle of an update. */
    private void recover(String id) {
        File dir = packageDir(id);
        File previous = previousDir(id);
        if (!previous.isDirectory()) {
            return;
        }
        if (new File(dir, "manifest.json").length() > 0) {
            deleteTree(previous);
            return;
        }
        deleteTree(dir);
        log.warn("engine", "the update of " + id + " was interrupted; previous version back: "
                + previous.renameTo(dir), null);
    }

    private File dataDir(String id) {
        return new File(new File(root, "tweakdata"), id);
    }

    /** Stores a verified package, replacing a previous version. */
    public synchronized void store(File ple, Manifest manifest) throws IOException {
        File dir = packageDir(manifest.id());
        File staging = new File(dir.getPath() + ".new");
        deleteTree(staging);
        if (!staging.mkdirs()) {
            throw new IOException("Cannot create " + staging);
        }
        copy(ple, new File(staging, "code.jar"));
        PackageReadResult r = PackageReader.read(ple);
        if (!r.isOk()) {
            throw new IOException("package became unreadable: " + r.issues());
        }
        PackageContents c = r.contents();
        try {
            for (String path : c.files()) {
                if (path.equals("manifest.json") || path.startsWith("assets/") || path.equals("icon.png")) {
                    File out = new File(staging, path);
                    File parent = out.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs()) {
                        throw new IOException("Cannot create " + parent);
                    }
                    OutputStream o = new FileOutputStream(out);
                    try {
                        c.extract(path, o);
                        sync(o);
                    } finally {
                        o.close();
                    }
                }
            }
        } catch (net.ple.format.FormatException e) {
            throw new IOException("extract failed: " + e.getMessage(), e);
        } finally {
            c.close();
        }
        recover(manifest.id());
        File previous = previousDir(manifest.id());
        if (dir.exists() && !dir.renameTo(previous)) {
            throw new IOException("Cannot move " + dir + " to " + previous);
        }
        if (!staging.renameTo(dir)) {
            previous.renameTo(dir);
            throw new IOException("Cannot move " + staging + " to " + dir);
        }
        deleteTree(previous);
    }

    /** A phone restarted right after an install must not find empty files: the list of tweaks is synced as well. */
    private static void sync(OutputStream out) throws IOException {
        out.flush();
        ((FileOutputStream) out).getFD().sync();
    }

    /** User (non-secret) setting values of a tweak. */
    public StringMapFile userSettings(String id) throws IOException {
        return new StringMapFile(new File(dataDir(id), "settings.json"));
    }

    /** Secret setting values of a tweak; never returned to the UI or logged. */
    public StringMapFile secrets(String id) throws IOException {
        return new StringMapFile(new File(dataDir(id), "secrets.json"));
    }

    /** The stored, verified package (re-verifiable for its signature status). */
    public File packageFile(String id) {
        return new File(packageDir(id), "code.jar");
    }

    /** Manifest of an installed package, or {@code null} if missing/corrupt. */
    public synchronized Manifest manifest(String id) {
        recover(id);
        File f = new File(packageDir(id), "manifest.json");
        if (!f.isFile()) {
            return null;
        }
        try {
            ManifestParseResult r = ManifestParser.parse(JsonFiles.readAll(f));
            return r.manifest();
        } catch (IOException e) {
            log.warn("engine", "cannot read manifest of " + id, e);
            return null;
        }
    }

    public void delete(String id) {
        deleteTree(previousDir(id));
        deleteTree(packageDir(id));
        deleteTree(dataDir(id));
        for (File f : listOrEmpty(dexOptDir)) {
            if (f.getName().startsWith(id + "-")) {
                f.delete();
            }
        }
    }

    /** Loads the tweak's dex, calls onLoad and onEnable, and collects its routes. */
    public Loaded load(Manifest m) throws Exception {
        return load(m, FeatureGate.NONE);
    }

    /** Per-feature user toggles of a tweak ("false" = turned off; absent = on). */
    public StringMapFile featureToggles(String id) throws IOException {
        return new StringMapFile(new File(dataDir(id), "features.json"));
    }

    /**
     * Android keeps a jar open once getResourceAsStream has read from it, and finds it again by its path. An updated
     * tweak has the same path, so it would get the files of the version before until PLE is started again.
     */
    private static void uncachedJars() throws IOException {
        new java.net.URL("file:///").openConnection().setDefaultUseCaches(false);
    }

    /** As {@link #load(Manifest)}, with the optional features the engine decided to enable. */
    public Loaded load(Manifest m, FeatureGate features) throws Exception {
        File code = new File(packageDir(m.id()), "code.jar");
        // The optimized-dex directory is keyed by the code's hash: reinstalling (even the same version) while the old
        // dex is still mapped must never rewrite that file in place — doing so killed the engine with SIGBUS.
        String prefix = m.id() + "-";
        File opt = new File(dexOptDir, prefix + m.version() + "-" + sha256Prefix(code));
        if (!opt.isDirectory() && !opt.mkdirs()) {
            throw new IOException("Cannot create " + opt);
        }
        for (File old : listOrEmpty(dexOptDir)) {
            // Older optimized copies of this tweak are unused now; a still-mapped one stays valid after unlink.
            if (old.getName().startsWith(prefix) && !old.equals(opt)) {
                deleteTree(old);
            }
        }
        ClassLoader parent = new SdkOnlyClassLoader(TweakManager.class.getClassLoader());
        uncachedJars();
        DexClassLoader loader = new DexClassLoader(code.getPath(), opt.getPath(), null, parent);
        Class<?> cls = loader.loadClass(m.entryPoint());
        if (!Tweak.class.isAssignableFrom(cls)) {
            throw new IllegalStateException(m.entryPoint() + " does not implement net.ple.sdk.Tweak");
        }
        Tweak tweak = (Tweak) cls.newInstance();
        File data = dataDir(m.id());
        TweakRouter router = new TweakRouter(m.id(), m.intercept());
        TweakContextImpl ctx = new TweakContextImpl(m, router, new StringMapFile(new File(data, "settings.json")),
                new StringMapFile(new File(data, "secrets.json")), new StringMapFile(new File(data, "storage.json")),
                upstream, log, features, host);
        tweak.onLoad(ctx);
        tweak.onEnable();
        Set<String> extendsIds = new HashSet<String>();
        for (InterceptRule r : m.intercept()) {
            if (r.extendsId() != null) {
                extendsIds.add(r.extendsId());
            }
        }
        List<Route> routes = router.routes();
        log.info(m.id(), "loaded " + m + " with " + routes.size() + " route(s)");
        return new Loaded(m, tweak, routes, Collections.unmodifiableSet(extendsIds), features);
    }

    /** onDisable + onUnload; failures are logged, never thrown (disable must always succeed). */
    public void unload(Loaded t) {
        try {
            t.tweak.onDisable();
        } catch (Throwable e) {
            log.warn(t.manifest.id(), "onDisable failed", e);
        }
        try {
            t.tweak.onUnload();
        } catch (Throwable e) {
            log.warn(t.manifest.id(), "onUnload failed", e);
        }
    }

    private static void copy(File from, File to) throws IOException {
        InputStream in = new FileInputStream(from);
        try {
            OutputStream out = new FileOutputStream(to);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                }
                sync(out);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static List<File> listOrEmpty(File dir) {
        File[] files = dir.listFiles();
        List<File> out = new ArrayList<File>();
        if (files != null) {
            Collections.addAll(out, files);
        }
        return out;
    }

    static void deleteTree(File f) {
        if (f.isDirectory()) {
            for (File c : listOrEmpty(f)) {
                deleteTree(c);
            }
        }
        if (f.exists() && !f.delete()) {
            f.deleteOnExit();
        }
    }

    /** First 12 hex chars of the SHA-256 of a file. */
    private static String sha256Prefix(File f) throws IOException {
        java.io.InputStream in = new java.io.FileInputStream(f);
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                sb.append(Character.forDigit((d[i] >> 4) & 15, 16)).append(Character.forDigit(d[i] & 15, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable: " + e);
        } finally {
            in.close();
        }
    }
}
