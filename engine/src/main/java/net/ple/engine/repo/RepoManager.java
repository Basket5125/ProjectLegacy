package net.ple.engine.repo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.ple.engine.client.Model;
import net.ple.engine.log.EngineLogImpl;
import net.ple.engine.net.UpstreamStack;
import net.ple.engine.state.StringMapFile;
import net.ple.format.repo.RepoEntry;
import net.ple.format.repo.RepoIndex;
import net.ple.format.repo.RepoIndexParseResult;
import net.ple.format.repo.RepoSignature;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.TrustStore;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Package repositories (format spec §7). Keeps the configured repository list, downloads and verifies each
 * repository's signed index, caches the last good one, and downloads packages pinned by size and SHA-256.
 * All network traffic goes through the engine's upstream stack (own DNS, bundled CA set, Conscrypt where usable).
 *
 * <p>Plain HTTP repositories are accepted: the index is signed and every package is pinned by SHA-256, so the
 * transport cannot change what gets installed — but it does reveal which packages the user downloads, which the
 * UI states ({@code insecureTransport}). {@code http://127.0.0.1:<port>/} works for development via
 * {@code adb reverse}: IP literals bypass DNS and loopback is not intercepted (only 127.80.0.0/16 is).
 *
 * <p>Not thread-safe: called from the engine's single worker thread.
 */
public final class RepoManager {

    /** spec §7.1 */
    public static final long MAX_INDEX_BYTES = 4L * 1024 * 1024;
    public static final long MAX_SIGNATURE_BYTES = 4 * 1024;
    public static final long MAX_PACKAGE_BYTES = 64L * 1024 * 1024;

    private static final String SRC = "repo";

    /** A package from a repository, with the base URL needed to download it. */
    public static final class Source {
        public final String repoUrl;
        /** The repository's index name. */
        public final String repoName;
        public final RepoEntry entry;

        Source(String repoUrl, String repoName, RepoEntry entry) {
            this.repoUrl = repoUrl;
            this.repoName = repoName;
            this.entry = entry;
        }

        public String downloadUrl() {
            return RepoIndex.resolveUrl(repoUrl, entry.url());
        }
    }

    private final File cacheDir;
    private final StringMapFile repos;
    private final StringMapFile status;
    private final UpstreamStack upstream;
    private final EngineLogImpl log;

    /** The PLE Official repository: added by default (once; the user may remove it) and marked official in the UI. */
    public static final String OFFICIAL_URL = "https://raw.githubusercontent.com/Basket5125/ple-official/main/";
    public static final String OFFICIAL_LABEL = "PLE Official";

    public static boolean isOfficial(String url) {
        return url != null && OFFICIAL_URL.equalsIgnoreCase(url.endsWith("/") ? url : url + "/");
    }

    public RepoManager(File root, UpstreamStack upstream, EngineLogImpl log) throws IOException {
        this.cacheDir = new File(root, "repocache");
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
            throw new IOException("Cannot create " + cacheDir);
        }
        this.repos = new StringMapFile(new File(root, "repos.json"));
        this.status = new StringMapFile(new File(root, "repostatus.json"));
        this.upstream = upstream;
        this.log = log;
        // The official repository is added once per installation; after that, removing it is respected.
        File seeded = new File(root, "repos.defaults");
        if (!seeded.exists()) {
            if (repos.get(OFFICIAL_URL) == null) {
                repos.put(OFFICIAL_URL, OFFICIAL_LABEL);
            }
            if (!seeded.createNewFile()) {
                throw new IOException("Cannot create " + seeded);
            }
        }
    }

    /** Normalises a repository base URL: http(s) only, trailing slash, no query or fragment. */
    public static String normalize(String url) {
        if (url == null) {
            throw new IllegalArgumentException("no URL given");
        }
        String u = url.trim();
        String lower = u.toLowerCase(Locale.US);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            throw new IllegalArgumentException("repository URL must start with https:// or http://");
        }
        if (u.indexOf('?') >= 0 || u.indexOf('#') >= 0 || u.indexOf(' ') >= 0) {
            throw new IllegalArgumentException("repository URL must not contain a query, fragment or spaces");
        }
        return u.endsWith("/") ? u : u + "/";
    }

    public String add(String url, String label) throws IOException {
        String u = normalize(url);
        String l = label != null && label.trim().length() > 0 ? label.trim() : u;
        if (l.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("label must be a single line");
        }
        repos.put(u, l);
        return u;
    }

    public void remove(String url) throws IOException {
        String u = normalize(url);
        if (repos.get(u) == null) {
            throw new IllegalArgumentException("unknown repository " + u);
        }
        repos.put(u, null);
        status.put(u, null);
        new File(cacheDir, cacheName(u) + ".json").delete();
        new File(cacheDir, cacheName(u) + ".sig").delete();
    }

    public List<Model.RepoInfo> list() throws IOException {
        List<Model.RepoInfo> out = new ArrayList<Model.RepoInfo>();
        for (Map.Entry<String, String> e : repos.snapshot().entrySet()) {
            Model.RepoInfo r = new Model.RepoInfo();
            r.url = e.getKey();
            r.label = e.getValue();
            r.insecureTransport = r.url.toLowerCase(Locale.US).startsWith("http://");
            r.official = isOfficial(r.url);
            String st = status.get(r.url);
            if (st != null) {
                // "<lastRefreshMillis>\t<packageCount>\t<signature>\t<signatureLabel>\t<lastError>"
                String[] f = st.split("\t", -1);
                r.lastRefreshMillis = parseLong(f, 0);
                r.packageCount = (int) parseLong(f, 1);
                r.signature = field(f, 2);
                r.signatureLabel = field(f, 3);
                r.lastError = field(f, 4);
            }
            out.add(r);
        }
        return out;
    }

    /**
     * Refreshes every repository. A failing repository keeps its last good index.
     *
     * @param developerMode accept indexes signed by unknown keys or unsigned (with a warning)
     * @return one summary line per repository
     */
    public List<String> refresh(TrustStore trust, boolean developerMode) throws IOException {
        List<String> lines = new ArrayList<String>();
        for (String url : repos.snapshot().keySet()) {
            String previous = status.get(url);
            String[] prev = previous != null ? previous.split("\t", -1) : new String[0];
            try {
                byte[] index = fetch(url + "index.json", MAX_INDEX_BYTES);
                byte[] sig = fetchOptional(url + "index.json.sig", MAX_SIGNATURE_BYTES);
                SignatureStatus s = sig != null ? RepoSignature.verify(index, sig, trust) : null;
                SignatureStatus.Kind kind = s != null ? s.kind() : SignatureStatus.Kind.UNSIGNED;
                boolean accepted = kind == SignatureStatus.Kind.TRUSTED
                        || (developerMode && (kind == SignatureStatus.Kind.UNKNOWN_KEY
                                || kind == SignatureStatus.Kind.UNSIGNED));
                if (!accepted) {
                    throw new SecurityException("index signature " + (s != null ? s.toString() : "missing")
                            + (kind == SignatureStatus.Kind.INVALID ? ""
                                    : " (trust the repository key in Settings, or enable developer mode)"));
                }
                RepoIndexParseResult parsed = RepoIndex.parse(index);
                if (parsed.index() == null) {
                    throw new IOException("invalid index: " + parsed.issues());
                }
                writeFile(new File(cacheDir, cacheName(url) + ".json"), index);
                if (sig != null) {
                    writeFile(new File(cacheDir, cacheName(url) + ".sig"), sig);
                }
                fetchIcons(url, parsed.index());
                int count = parsed.index().entries().size();
                status.put(url, System.currentTimeMillis() + "\t" + count + "\t" + kind + "\t"
                        + clean(s != null ? s.label() : null) + "\t");
                if (kind != SignatureStatus.Kind.TRUSTED) {
                    log.warn(SRC, url + ": accepted " + kind + " index in developer mode", null);
                }
                lines.add(url + ": " + count + " package(s), signature " + kind);
            } catch (Exception e) {
                String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
                status.put(url, field(prev, 0, "0") + "\t" + field(prev, 1, "0") + "\t" + field(prev, 2, "") + "\t"
                        + field(prev, 3, "") + "\t" + clean(msg));
                log.warn(SRC, "refresh failed for " + url, e);
                lines.add(url + ": FAILED " + msg);
            }
        }
        return lines;
    }

    /** Every package of every cached (previously verified) index. */
    public List<Source> available() {
        List<Source> out = new ArrayList<Source>();
        for (String url : repos.snapshot().keySet()) {
            File f = new File(cacheDir, cacheName(url) + ".json");
            if (!f.isFile()) {
                continue;
            }
            try {
                RepoIndexParseResult parsed = RepoIndex.parse(readFile(f, MAX_INDEX_BYTES));
                if (parsed.index() == null) {
                    log.warn(SRC, "cached index of " + url + " no longer parses: " + parsed.issues(), null);
                    continue;
                }
                for (RepoEntry e : parsed.index().entries()) {
                    out.add(new Source(url, parsed.index().name(), e));
                }
            } catch (IOException e) {
                log.warn(SRC, "cannot read cached index of " + url, e);
            }
        }
        return out;
    }

    /** Cached icon of an index entry (downloaded at refresh, SHA-256 checked), or null. */
    public File iconFile(RepoEntry e) {
        if (e.iconSha256() == null) {
            return null;
        }
        File f = new File(new File(cacheDir, "icons"), e.iconSha256() + ".png");
        return f.isFile() ? f : null;
    }

    /** Downloads missing list icons; best effort, a failing icon only means the generic icon is shown. */
    private void fetchIcons(String url, RepoIndex index) {
        File dir = new File(cacheDir, "icons");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return;
        }
        for (RepoEntry e : index.entries()) {
            if (e.iconSha256() == null || iconFile(e) != null) {
                continue;
            }
            String iconUrl = RepoIndex.resolveUrl(url, e.iconUrl());
            try {
                byte[] png = fetch(iconUrl, RepoIndex.MAX_ICON_BYTES);
                if (!sha256Hex(png).equals(e.iconSha256())) {
                    throw new SecurityException("SHA-256 mismatch");
                }
                writeFile(new File(dir, e.iconSha256() + ".png"), png);
            } catch (Exception ex) {
                log.warn(SRC, "icon " + iconUrl + ": " + ex.getMessage(), null);
            }
        }
    }

    /** Downloads a package into {@code dest}, enforcing the index's size and SHA-256 (spec §7.1). */
    public void download(Source source, File dest) throws IOException {
        long expected = source.entry.size();
        if (expected < 0 || expected > MAX_PACKAGE_BYTES) {
            throw new IOException("package size out of range: " + expected);
        }
        byte[] data = fetch(source.downloadUrl(), expected);
        if (data.length != expected) {
            throw new IOException("size mismatch for " + source.downloadUrl() + ": got " + data.length
                    + ", index says " + expected);
        }
        String actual = sha256Hex(data);
        if (!actual.equals(source.entry.sha256())) {
            throw new SecurityException("SHA-256 mismatch for " + source.downloadUrl());
        }
        writeFile(dest, data);
    }

    // ---------------------------------------------------------------------------------------------------------

    private byte[] fetch(String url, long max) throws IOException {
        byte[] b = get(url, max, false);
        if (b == null) {
            throw new IOException("HTTP 404 for " + url);
        }
        return b;
    }

    private byte[] fetchOptional(String url, long max) throws IOException {
        return get(url, max, true);
    }

    private byte[] get(String url, long max, boolean notFoundIsNull) throws IOException {
        OkHttpClient client;
        try {
            // Repository traffic is GET only, so retrying on a dead pooled connection is safe. Needed for HTTP/1.0
            // servers (e.g. python -m http.server) that close after each response without "Connection: close":
            // OkHttp 3.12 pools those connections and the next request fails with "unexpected end of stream".
            client = upstream.client().newBuilder().retryOnConnectionFailure(true).build();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("upstream unavailable: " + e.getMessage(), e);
        }
        Response response = client.newCall(new Request.Builder().url(url).get().build()).execute();
        try {
            if (notFoundIsNull && response.code() == 404) {
                return null;
            }
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("empty response for " + url);
            }
            if (body.contentLength() > max) {
                throw new IOException(url + " is larger than " + max + " bytes");
            }
            return readLimited(body.byteStream(), max, url);
        } finally {
            response.close();
        }
    }

    private static byte[] readLimited(InputStream in, long max, String what) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > max) {
                throw new IOException(what + " is larger than " + max + " bytes");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static byte[] readFile(File f, long max) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            return readLimited(in, max, f.getPath());
        } finally {
            in.close();
        }
    }

    private static void writeFile(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(data);
        } finally {
            out.close();
        }
        if (!tmp.renameTo(f)) {
            throw new IOException("Cannot move " + tmp + " to " + f);
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String cacheName(String url) {
        return sha256Hex(utf8(url)).substring(0, 16);
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }

    private static String field(String[] f, int i) {
        return i < f.length && f[i].length() > 0 ? f[i] : null;
    }

    private static String field(String[] f, int i, String dflt) {
        return i < f.length ? f[i] : dflt;
    }

    private static long parseLong(String[] f, int i) {
        try {
            return i < f.length ? Long.parseLong(f[i]) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** For callers that need an immutable snapshot of configured URLs. */
    public List<String> urls() {
        return Collections.unmodifiableList(new ArrayList<String>(repos.snapshot().keySet()));
    }
}
