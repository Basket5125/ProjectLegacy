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
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.pkg.PackageContents;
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

/**
 * {@code ple repo}: repository tooling (format spec §7).
 * <ul>
 *   <li>{@code index <packages-dir> --key k [--name n] [--url-prefix p] [--trust pub]...} — verifies every
 *       {@code .ple} in the directory and writes a signed {@code index.json} + {@code index.json.sig} into its
 *       parent directory (the repository base);</li>
 *   <li>{@code verify <repo-dir|base-url> --trust pub...} — checks the index signature, the index and every
 *       package (size, SHA-256, full verification, index-mismatch).</li>
 * </ul>
 */
final class RepoCommand implements Command {

    private static final int HTTP_TIMEOUT_MS = 15000;

    @Override
    public String name() {
        return "repo";
    }

    @Override
    public String summary() {
        return "build or verify a signed tweak repository";
    }

    @Override
    public String usage() {
        return "index <packages-dir> --key <secret.key> [--name <name>] [--url-prefix <prefix/>] [--trust <key.pub>]...\n"
                + "           ple repo verify <repo-dir|base-url> --trust <key.pub>...";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Arrays.asList("key", "name", "url-prefix", "trust"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        List<String> pos;
        try {
            args.checkFlags(new HashSet<String>());
            pos = args.positional(2);
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple repo " + usage());
        }
        if (pos.get(0).equals("index")) {
            return index(Paths.get(pos.get(1)), args, out, err);
        }
        if (pos.get(0).equals("verify")) {
            return verify(pos.get(1), args, out, err);
        }
        throw new CliException(Main.USAGE, "unknown subcommand '" + pos.get(0) + "'\nusage: ple repo " + usage());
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
        List<String> trustFiles = args.all("trust");
        TrustStore trust = Keys.trust(trustFiles);
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".ple")).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + dir + ": " + e.getMessage(), e);
        }
        if (files.isEmpty()) {
            throw new CliException(Main.NO_INPUT, "no .ple files in " + dir);
        }
        List<RepoEntry> entries = new ArrayList<>();
        List<byte[]> manifests = new ArrayList<>();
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
            entries.add(new RepoEntry(report.manifest(), prefix + f.getFileName(), bytes.length, sha256(bytes)));
            out.println("  + " + report.manifest() + "  " + VerifyCommand.describe(report.signature()));
        }
        byte[] index = RepoIndex.write(repoName, System.currentTimeMillis() / 1000 * 1000, entries, manifests);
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
        return Main.OK;
    }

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
