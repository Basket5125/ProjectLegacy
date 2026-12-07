package net.ple.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.ple.format.FormatException;
import net.ple.format.Issue;
import net.ple.format.json.JsonNode;
import net.ple.format.json.JsonTree;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParser;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageLayout;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.repo.RepoEntry;
import net.ple.format.repo.RepoIndex;
import net.ple.format.repo.RepoIndexParseResult;
import net.ple.format.repo.RepoSignature;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.SigningKey;
import net.ple.format.sign.TrustStore;
import net.ple.format.util.Hex;
import net.ple.format.verify.VerificationReport;
import net.ple.sdk.json.JsonWriter;

/**
 * {@code ple repo}: repository tooling (format spec §7).
 * <ul>
 *   <li>{@code init <repo-dir> --name n --key k [--description d]} — creates a managed repository: a
 *       {@code packages/} directory, a {@code ple-repo.json} config (name, description and the <em>path</em> of the
 *       signing key, never the key itself) and an empty signed index;</li>
 *   <li>{@code add <repo-dir> <tweak.ple>... [--force]} — verifies each package, copies it into {@code packages/}
 *       as {@code <id>-<version>.ple} and re-signs the index;</li>
 *   <li>{@code remove <repo-dir> <id>[@version]} — deletes the package(s) and re-signs the index;</li>
 *   <li>{@code list <repo-dir>} — prints the packages of the index;</li>
 *   <li>{@code index <packages-dir> --key k [--name n] [--description d] [--url-prefix p] [--trust pub]...} —
 *       verifies every {@code .ple} in the directory and writes a signed {@code index.json} +
 *       {@code index.json.sig} into its parent directory (the repository base);</li>
 *   <li>{@code verify <repo-dir|base-url> --trust pub...} — checks the index signature, the index and every
 *       package (size, SHA-256, full verification, index-mismatch).</li>
 * </ul>
 * Package icons ({@code icon.png}, spec §1) are copied to {@code icons/<id>-<version>.png} next to the index and
 * referenced by the entry's {@code icon}/{@code iconSha256} fields, so clients can show them without downloading
 * the package.
 */
final class RepoCommand implements Command {

    private static final int HTTP_TIMEOUT_MS = 15000;
    static final String CONFIG = "ple-repo.json";
    static final String PACKAGES = "packages";
    static final String ICONS = "icons";

    @Override
    public String name() {
        return "repo";
    }

    @Override
    public String summary() {
        return "create, edit, build or verify a signed tweak repository";
    }

    @Override
    public String usage() {
        return "init <repo-dir> --name <name> --key <secret.key> [--description <text>]\n"
                + "           ple repo add <repo-dir> <tweak.ple>... [--key <secret.key>] [--trust <key.pub>]... [--force]\n"
                + "           ple repo remove <repo-dir> <id>[@<version>] [--key <secret.key>]\n"
                + "           ple repo list <repo-dir>\n"
                + "           ple repo index <packages-dir> --key <secret.key> [--name <name>] [--description <text>]"
                + " [--url-prefix <prefix/>] [--trust <key.pub>]...\n"
                + "           ple repo verify <repo-dir|base-url> --trust <key.pub>...";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("key", "name", "url-prefix", "trust", "description"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        List<String> pos = args.positional();
        try {
            args.checkFlags(new HashSet<String>(Arrays.asList("force")));
            if (pos.isEmpty()) {
                throw new Args.UsageException("missing subcommand");
            }
            String sub = pos.get(0);
            boolean ok = sub.equals("add") ? pos.size() >= 3 : pos.size() == (sub.equals("remove") ? 3 : 2);
            if (!ok) {
                throw new Args.UsageException("wrong number of arguments for '" + sub + "'");
            }
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple repo " + usage());
        }
        switch (pos.get(0)) {
            case "index":
                return index(Paths.get(pos.get(1)), args, out, err);
            case "verify":
                return verify(pos.get(1), args, out, err);
            case "init":
                return init(Paths.get(pos.get(1)), args, out, err);
            case "add":
                return add(Paths.get(pos.get(1)), pos.subList(2, pos.size()), args, out, err);
            case "remove":
                return remove(Paths.get(pos.get(1)), pos.get(2), args, out, err);
            case "list":
                return list(Paths.get(pos.get(1)), out, err);
            default:
                throw new CliException(Main.USAGE, "unknown subcommand '" + pos.get(0) + "'\nusage: ple repo " + usage());
        }
    }

    private int index(Path dir, Args args, PrintStream out, PrintStream err) throws CliException {
        String keyPath;
        try {
            keyPath = args.required("key");
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage());
        }
        if (!Files.isDirectory(dir)) {
            throw new CliException(Main.NO_INPUT, "not a directory: " + dir);
        }
        Path base = dir.toAbsolutePath().getParent();
        String prefix = args.value("url-prefix") != null ? args.value("url-prefix") : dir.getFileName() + "/";
        String repoName = args.value("name") != null ? args.value("name") : base.getFileName().toString();
        build(dir, base, repoName, args.value("description"), prefix, keyPath, args.all("trust"), false, out, err);
        return Main.OK;
    }

    // ------------------------------------------------------------------ managed repository (init/add/remove/list)

    private int init(Path repo, Args args, PrintStream out, PrintStream err) throws CliException {
        String name;
        String keyPath;
        try {
            name = args.required("name");
            keyPath = args.required("key");
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage());
        }
        if (Files.exists(repo.resolve(CONFIG))) {
            throw new CliException(Main.CANT_CREATE, repo.resolve(CONFIG) + " already exists");
        }
        Path key = Paths.get(keyPath).toAbsolutePath().normalize();
        Keys.secret(key.toString()).destroy(); // fail early on a missing or unreadable key
        RepoConfig cfg = new RepoConfig(name, args.value("description"), key.toString());
        try {
            Files.createDirectories(repo.resolve(PACKAGES));
            Files2.writeAtomically(repo.resolve(CONFIG), cfg.toJson());
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot create " + repo + ": " + e.getMessage(), e);
        }
        out.println("Created repository '" + name + "' in " + repo + " (key " + key + ")");
        rebuild(repo, cfg, args, out, err);
        return Main.OK;
    }

    private int add(Path repo, List<String> files, Args args, PrintStream out, PrintStream err) throws CliException {
        RepoConfig cfg = RepoConfig.load(repo);
        List<String> trustFiles = args.all("trust");
        TrustStore trust = Keys.trust(trustFiles);
        Map<String, Path> existing = packagesById(repo.resolve(PACKAGES));
        for (String file : files) {
            Path f = Paths.get(file);
            VerificationReport report = VerifyCommand.check(f, trust, err).report;
            if (report.hasErrors()) {
                throw new CliException(Main.DATA_ERR, f + " failed verification");
            }
            if (!trustFiles.isEmpty() && report.signature().kind() != SignatureStatus.Kind.TRUSTED) {
                throw new CliException(Main.VERIFY_FAILED, f + ": signature not trusted: "
                        + VerifyCommand.describe(report.signature()));
            }
            Manifest m = report.manifest();
            String key = m.id() + "@" + m.version();
            byte[] bytes = read(f);
            Path old = existing.get(key);
            if (old != null && Arrays.equals(read(old), bytes)) {
                out.println("  = " + key + " is already in the repository");
                continue;
            }
            if (old != null && !args.flag("force")) {
                throw new CliException(Main.CANT_CREATE, key + " is already in the repository with different content ("
                        + old.getFileName() + "); bump the version or pass --force to replace it");
            }
            Path target = repo.resolve(PACKAGES).resolve(m.id() + "-" + m.version() + ".ple");
            try {
                if (old != null) {
                    Files.delete(old);
                }
                Files2.writeAtomically(target, bytes);
            } catch (IOException e) {
                throw new CliException(Main.CANT_CREATE, "cannot copy " + f + ": " + e.getMessage(), e);
            }
            existing.put(key, target);
            out.println("  + " + key + "  " + m.name() + " (" + m.author().name() + ")  "
                    + VerifyCommand.describe(report.signature()));
        }
        rebuild(repo, cfg, args, out, err);
        return Main.OK;
    }

    private int remove(Path repo, String spec, Args args, PrintStream out, PrintStream err) throws CliException {
        RepoConfig cfg = RepoConfig.load(repo);
        int at = spec.indexOf('@');
        String id = at >= 0 ? spec.substring(0, at) : spec;
        String version = at >= 0 ? spec.substring(at + 1) : null;
        int removed = 0;
        for (Map.Entry<String, Path> e : packagesById(repo.resolve(PACKAGES)).entrySet()) {
            String[] idVer = e.getKey().split("@", 2);
            if (idVer[0].equals(id) && (version == null || idVer[1].equals(version))) {
                try {
                    Files.delete(e.getValue());
                } catch (IOException ex) {
                    throw new CliException(Main.IO_ERR, "cannot delete " + e.getValue() + ": " + ex.getMessage(), ex);
                }
                out.println("  - " + e.getKey());
                removed++;
            }
        }
        if (removed == 0) {
            throw new CliException(Main.NO_INPUT, "no package " + spec + " in " + repo);
        }
        rebuild(repo, cfg, args, out, err);
        return Main.OK;
    }

    private int list(Path repo, PrintStream out, PrintStream err) throws CliException {
        RepoIndexParseResult parsed = RepoIndex.parse(read(repo.resolve("index.json")));
        Manifests.printIssues("index.json", parsed.issues(), err);
        if (parsed.hasErrors()) {
            return Main.DATA_ERR;
        }
        RepoIndex index = parsed.index();
        out.println(index.name() + (index.description() != null ? " — " + index.description() : ""));
        for (RepoEntry e : index.entries()) {
            Manifest m = e.manifest();
            out.println(String.format("  %-32s %-12s %s (%s)%s", m.id(), m.version(), m.name(), m.author().name(),
                    e.iconUrl() != null ? "  [icon]" : ""));
        }
        out.println(index.entries().size() + " package(s)");
        return Main.OK;
    }

    private void rebuild(Path repo, RepoConfig cfg, Args args, PrintStream out, PrintStream err) throws CliException {
        String keyPath = args.value("key") != null ? args.value("key") : cfg.key;
        if (keyPath == null) {
            throw new CliException(Main.USAGE, "no signing key: pass --key or set \"key\" in " + CONFIG);
        }
        build(repo.resolve(PACKAGES), repo.toAbsolutePath(), cfg.name, cfg.description, PACKAGES + "/", keyPath,
                args.all("trust"), true, out, err);
    }

    /** id@version of every .ple in {@code dir}, read from each package's manifest. */
    private static Map<String, Path> packagesById(Path dir) throws CliException {
        Map<String, Path> out = new TreeMap<>();
        for (Path f : listPackages(dir)) {
            Manifest m = ManifestParser.parse(manifestBytes(f)).manifest();
            if (m != null) {
                out.put(m.id() + "@" + m.version(), f);
            }
        }
        return out;
    }

    private static List<Path> listPackages(Path dir) throws CliException {
        if (!Files.isDirectory(dir)) {
            throw new CliException(Main.NO_INPUT, "not a directory: " + dir);
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".ple")).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + dir + ": " + e.getMessage(), e);
        }
    }

    /**
     * Verifies every package of {@code dir}, copies their icons to {@code base/icons/} and writes the signed
     * {@code index.json} + {@code index.json.sig} into {@code base}.
     */
    private static void build(Path dir, Path base, String repoName, String description, String prefix,
            String keyPath, List<String> trustFiles, boolean allowEmpty, PrintStream out, PrintStream err)
            throws CliException {
        TrustStore trust = Keys.trust(trustFiles);
        List<Path> files = listPackages(dir);
        if (files.isEmpty() && !allowEmpty) {
            throw new CliException(Main.NO_INPUT, "no .ple files in " + dir);
        }
        List<RepoEntry> entries = new ArrayList<>();
        List<byte[]> manifests = new ArrayList<>();
        Set<String> icons = new HashSet<>();
        for (Path f : files) {
            VerificationReport report = VerifyCommand.check(f, trust, err).report;
            if (report.hasErrors()) {
                throw new CliException(Main.DATA_ERR, f + " failed verification");
            }
            if (!trustFiles.isEmpty() && report.signature().kind() != SignatureStatus.Kind.TRUSTED) {
                throw new CliException(Main.VERIFY_FAILED, f + ": signature not trusted: "
                        + VerifyCommand.describe(report.signature()));
            }
            byte[] bytes = read(f);
            manifests.add(manifestBytes(f));
            Manifest m = report.manifest();
            String iconUrl = null;
            String iconSha = null;
            byte[] icon = iconBytes(f, err);
            if (icon != null) {
                String name = m.id() + "-" + m.version() + ".png";
                try {
                    Files.createDirectories(base.resolve(ICONS));
                    Files2.writeAtomically(base.resolve(ICONS).resolve(name), icon);
                } catch (IOException e) {
                    throw new CliException(Main.CANT_CREATE, "cannot write icon " + name + ": " + e.getMessage(), e);
                }
                icons.add(name);
                iconUrl = ICONS + "/" + name;
                iconSha = sha256(icon);
            }
            entries.add(new RepoEntry(m, prefix + f.getFileName(), bytes.length, sha256(bytes), iconUrl, iconSha));
            out.println("  * " + m + "  " + VerifyCommand.describe(report.signature())
                    + (icon != null ? "  [icon]" : ""));
        }
        deleteStaleIcons(base.resolve(ICONS), icons);
        byte[] index = RepoIndex.write(repoName, description, System.currentTimeMillis() / 1000 * 1000, entries,
                manifests);
        RepoIndexParseResult self = RepoIndex.parse(index);
        if (self.hasErrors()) {
            Manifests.printIssues("index.json", self.issues(), err);
            throw new CliException(Main.SOFTWARE, "generated index does not validate");
        }
        SigningKey key = Keys.secret(keyPath);
        try {
            Files2.writeAtomically(base.resolve("index.json"), index);
            Files2.writeAtomically(base.resolve("index.json.sig"), RepoSignature.sign(index, key));
            out.println("Wrote " + base.resolve("index.json") + " (" + entries.size() + " packages, signed by "
                    + key.publicKey().keyId() + ")");
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot write index: " + e.getMessage(), e);
        } finally {
            key.destroy();
        }
    }

    /** The package's icon.png if it is a PNG of at most {@link RepoIndex#MAX_ICON_BYTES}; else null (with a note). */
    private static byte[] iconBytes(Path f, PrintStream err) throws CliException {
        try {
            PackageReadResult r = PackageReader.read(f.toFile());
            if (!r.isOk()) {
                return null;
            }
            try (PackageContents c = r.contents()) {
                if (!c.files().contains(PackageLayout.ICON)) {
                    return null;
                }
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                c.extract(PackageLayout.ICON, buf);
                byte[] b = buf.toByteArray();
                if (b.length > RepoIndex.MAX_ICON_BYTES || !isPng(b)) {
                    err.println("warning: " + f.getFileName() + ": icon.png is not a PNG of at most "
                            + RepoIndex.MAX_ICON_BYTES + " bytes; not listed");
                    return null;
                }
                return b;
            }
        } catch (IOException | FormatException e) {
            throw new CliException(Main.IO_ERR, "cannot read icon of " + f + ": " + e.getMessage(), e);
        }
    }

    static boolean isPng(byte[] b) {
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
        return b.length > sig.length && Arrays.equals(Arrays.copyOf(b, sig.length), sig);
    }

    private static void deleteStaleIcons(Path iconsDir, Set<String> keep) throws CliException {
        if (!Files.isDirectory(iconsDir)) {
            return;
        }
        try (Stream<Path> s = Files.list(iconsDir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (n.endsWith(".png") && !keep.contains(n)) {
                    Files.delete(p);
                }
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot clean " + iconsDir + ": " + e.getMessage(), e);
        }
    }

    /** {@code ple-repo.json}: repository name, description and the path of the signing key (never the key). */
    static final class RepoConfig {
        final String name;
        final String description;
        final String key;

        RepoConfig(String name, String description, String key) {
            this.name = name;
            this.description = description;
            this.key = key;
        }

        byte[] toJson() {
            java.io.StringWriter sw = new java.io.StringWriter();
            JsonWriter w = new JsonWriter(sw);
            w.setIndent("  ");
            try {
                w.beginObject();
                w.name("name").value(name);
                if (description != null) {
                    w.name("description").value(description);
                }
                w.name("key").value(key);
                w.endObject();
                w.close();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return (sw + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }

        static RepoConfig load(Path repo) throws CliException {
            Path p = repo.resolve(CONFIG);
            if (!Files.isRegularFile(p)) {
                throw new CliException(Main.NO_INPUT, "not a managed repository (no " + CONFIG + "): " + repo
                        + "\nrun: ple repo init " + repo + " --name <name> --key <secret.key>");
            }
            JsonTree t = JsonTree.parse(read(p), 4, 4096);
            if (!(t.root() instanceof JsonNode.Obj)) {
                throw new CliException(Main.DATA_ERR, p + ": not a JSON object");
            }
            JsonNode.Obj o = (JsonNode.Obj) t.root();
            String name = str(o, "name");
            if (name == null) {
                throw new CliException(Main.DATA_ERR, p + ": missing \"name\"");
            }
            return new RepoConfig(name, str(o, "description"), str(o, "key"));
        }

        private static String str(JsonNode.Obj o, String k) {
            JsonNode n = o.get(k);
            return n instanceof JsonNode.Str ? ((JsonNode.Str) n).value() : null;
        }
    }

    // ------------------------------------------------------------------ verify

    private int verify(String where, Args args, PrintStream out, PrintStream err) throws CliException {
        if (args.all("trust").isEmpty()) {
            throw new CliException(Main.USAGE, "repo verify needs at least one --trust <key.pub>");
        }
        TrustStore trust = Keys.trust(args.all("trust"));
        boolean remote = where.startsWith("http://") || where.startsWith("https://");
        byte[] index = remote ? fetch(RepoIndex.resolveUrl(where, "index.json"))
                : read(Paths.get(where).resolve("index.json"));
        byte[] sig = remote ? fetch(RepoIndex.resolveUrl(where, "index.json.sig"))
                : read(Paths.get(where).resolve("index.json.sig"));
        SignatureStatus status = RepoSignature.verify(index, sig, trust);
        out.println("index signature: " + VerifyCommand.describe(status));
        if (status.kind() != SignatureStatus.Kind.TRUSTED) {
            return Main.VERIFY_FAILED;
        }
        RepoIndexParseResult parsed = RepoIndex.parse(index);
        Manifests.printIssues("index.json", parsed.issues(), err);
        if (parsed.hasErrors()) {
            out.println("FAIL: index.json is invalid");
            return Main.VERIFY_FAILED;
        }
        int failures = 0;
        for (RepoEntry e : parsed.index().entries()) {
            String url = RepoIndex.resolveUrl(where, e.url());
            byte[] bytes = url.startsWith("http") ? fetch(url) : read(Paths.get(url));
            String problem = null;
            if (bytes.length != e.size()) {
                problem = "size " + bytes.length + " != index " + e.size();
            } else if (!sha256(bytes).equals(e.sha256())) {
                problem = "sha256 differs from index";
            } else {
                problem = checkPackage(bytes, e, trust, err);
            }
            if (problem == null && e.iconUrl() != null) {
                String iconUrl = RepoIndex.resolveUrl(where, e.iconUrl());
                byte[] icon = iconUrl.startsWith("http") ? fetch(iconUrl) : read(Paths.get(iconUrl));
                problem = sha256(icon).equals(e.iconSha256()) ? null : "icon sha256 differs from index";
            }
            out.println((problem == null ? "  ok    " : "  FAIL  ") + e.manifest() + "  " + e.url()
                    + (problem == null ? "" : "  — " + problem));
            failures += problem == null ? 0 : 1;
        }
        out.println(failures == 0 ? "OK" : "FAIL: " + failures + " package(s)");
        return failures == 0 ? Main.OK : Main.VERIFY_FAILED;
    }

    /** Full package verification plus the index-mismatch rule; returns a problem description or null. */
    private static String checkPackage(byte[] bytes, RepoEntry e, TrustStore trust, PrintStream err)
            throws CliException {
        Path tmp = null;
        try {
            tmp = Files.createTempFile("ple-repo-", ".ple");
            Files.write(tmp, bytes);
            VerificationReport report = VerifyCommand.check(tmp, trust, err).report;
            if (report.hasErrors()) {
                return "package verification failed";
            }
            Manifest m = report.manifest();
            if (!e.matchesPackage(m)) {
                return "index-mismatch: package manifest differs from its index entry";
            }
            return report.signature().kind() == SignatureStatus.Kind.TRUSTED ? null
                    : "package signature not trusted: " + VerifyCommand.describe(report.signature());
        } catch (IOException ex) {
            throw new CliException(Main.IO_ERR, "temp file: " + ex.getMessage(), ex);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // temp file cleanup is best effort
                }
            }
        }
    }

    private static byte[] manifestBytes(Path f) throws CliException {
        try {
            PackageReadResult r = PackageReader.read(f.toFile());
            if (!r.isOk()) {
                for (Issue i : r.issues()) {
                    throw new CliException(Main.DATA_ERR, f + ": " + i);
                }
            }
            try (PackageContents c = r.contents()) {
                return c.manifestBytes();
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + f + ": " + e.getMessage(), e);
        }
    }

    private static byte[] read(Path p) throws CliException {
        try {
            return Files.readAllBytes(p);
        } catch (NoSuchFileException e) {
            throw new CliException(Main.NO_INPUT, "missing " + p);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot read " + p + ": " + e.getMessage(), e);
        }
    }

    private static byte[] fetch(String url) throws CliException {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(HTTP_TIMEOUT_MS);
            c.setReadTimeout(HTTP_TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            if (c.getResponseCode() != 200) {
                throw new CliException(Main.IO_ERR, url + ": HTTP " + c.getResponseCode());
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                    if (buf.size() > RepoIndex.MAX_PACKAGE_BYTES) {
                        throw new CliException(Main.DATA_ERR, url + ": larger than " + RepoIndex.MAX_PACKAGE_BYTES);
                    }
                }
                return buf.toByteArray();
            }
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, url + ": " + e.getMessage(), e);
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return Hex.encode(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
