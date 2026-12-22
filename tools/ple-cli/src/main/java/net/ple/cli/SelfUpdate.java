package net.ple.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Update check at start: when {@code ple} runs in a terminal it asks GitHub for the latest PLE release, and if that
 * has a newer {@code ple-cli-<version>.zip} it offers to install it. The zip is checked against the release's
 * {@code SHA256SUMS.txt}, unpacked over this installation and the command is run again with the new version.
 *
 * <p>{@code PLE_UPDATE_URL} points the check at another release API (for tests). Never in scripts or pipes (no
 * console), with {@code PLE_NO_UPDATE_CHECK=1}, or when {@code ple} does not run
 * from an unpacked distribution (an IDE, Gradle). A check that fails or takes over three seconds is skipped quietly.
 */
final class SelfUpdate {

    static final String REPO = "Basket5125/ProjectLegacy";
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?([^\"]+)\"");
    private static final Pattern ASSET = Pattern.compile(
            "\"browser_download_url\"\\s*:\\s*\"([^\"]*/(ple-cli-[^\"/]+\\.zip|SHA256SUMS\\.txt))\"");

    private SelfUpdate() {
    }

    static String version() {
        try (InputStream in = SelfUpdate.class.getResourceAsStream("ple-cli.properties")) {
            if (in == null) {
                return "0.0.0-dev";
            }
            Properties p = new Properties();
            p.load(in);
            return p.getProperty("version", "0.0.0-dev");
        } catch (IOException e) {
            return "0.0.0-dev";
        }
    }

    /**
     * @return the exit code of the updated {@code ple} run again with {@code args}, or {@code null} to go on with
     *     this one
     */
    static Integer checkAtStart(String[] args, PrintStream err) {
        if (System.console() == null || "1".equals(System.getenv("PLE_NO_UPDATE_CHECK"))) {
            return null;
        }
        Path home = installHome();
        if (home == null) {
            return null;
        }
        String current = version();
        err.print("Checking for updates... ");
        err.flush();
        Release latest;
        try {
            latest = latest();
        } catch (Exception e) {
            err.println("skipped (" + e.getClass().getSimpleName() + ")");
            return null;
        }
        if (latest == null || latest.zip == null || compare(latest.version, current) <= 0) {
            err.println("ple " + current + " is up to date.");
            return null;
        }
        err.println("ple " + latest.version + " is available (you have " + current + ").");
        if (isWindows()) {
            err.println("Download it from https://github.com/" + REPO + "/releases/latest");
            return null;
        }
        String answer = System.console().readLine("Download and install it now? [y/n] ");
        if (answer == null || !answer.trim().toLowerCase(Locale.ROOT).startsWith("y")) {
            return null;
        }
        try {
            install(latest, home, err);
        } catch (Exception e) {
            err.println("Update failed: " + e.getMessage() + " - going on with " + current + ".");
            return null;
        }
        err.println("Updated to " + latest.version + ".");
        err.println();
        return rerun(home, args);
    }

    static final class Release {
        String version;
        String zip;
        String sums;
    }

    private static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    private static Release latest() throws IOException, InterruptedException, URISyntaxException {
        String api = System.getenv("PLE_UPDATE_URL");
        if (api == null || api.isEmpty()) {
            api = "https://api.github.com/repos/" + REPO + "/releases/latest";
        }
        HttpRequest request = HttpRequest.newBuilder(new URI(api)).timeout(TIMEOUT).header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ple-cli/" + version()).build();
        HttpResponse<String> response = client().send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return parse(response.body());
    }

    static Release parse(String json) {
        Matcher tag = TAG.matcher(json);
        if (!tag.find()) {
            return null;
        }
        Release r = new Release();
        r.version = tag.group(1);
        Matcher a = ASSET.matcher(json);
        while (a.find()) {
            if (a.group(2).equals("SHA256SUMS.txt")) {
                r.sums = a.group(1);
            } else {
                r.zip = a.group(1);
            }
        }
        return r;
    }

    /** Numeric comparison of dotted versions; a pre-release suffix ({@code -dev}) sorts below its release. */
    static int compare(String a, String b) {
        String[] x = a.split("[-+]", 2);
        String[] y = b.split("[-+]", 2);
        String[] xs = x[0].split("\\.");
        String[] ys = y[0].split("\\.");
        for (int i = 0; i < Math.max(xs.length, ys.length); i++) {
            int xi = i < xs.length ? number(xs[i]) : 0;
            int yi = i < ys.length ? number(ys[i]) : 0;
            if (xi != yi) {
                return Integer.compare(xi, yi);
            }
        }
        if (x.length != y.length) {
            return x.length > y.length ? -1 : 1;
        }
        return 0;
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D.*", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The unpacked distribution this runs from ({@code <home>/lib/*.jar}, {@code <home>/bin/ple}), or null. */
    static Path installHome() {
        try {
            Path jar = Paths.get(SelfUpdate.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (!Files.isRegularFile(jar) || jar.getParent() == null || !jar.getParent().getFileName().toString()
                    .equals("lib")) {
                return null;
            }
            Path home = jar.getParent().getParent();
            return Files.isRegularFile(home.resolve("bin").resolve("ple")) && Files.isWritable(home) ? home : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void install(Release release, Path home, PrintStream err) throws Exception {
        Path work = Files.createTempDirectory("ple-update");
        try {
            Path zip = work.resolve("ple-cli.zip");
            err.println("Downloading " + release.zip.substring(release.zip.lastIndexOf('/') + 1) + "...");
            HttpResponse<Path> response = client().send(HttpRequest.newBuilder(new URI(release.zip))
                    .timeout(Duration.ofMinutes(5)).header("User-Agent", "ple-cli/" + version()).build(),
                    HttpResponse.BodyHandlers.ofFile(zip));
            if (response.statusCode() != 200) {
                throw new IOException("download answered HTTP " + response.statusCode());
            }
            verify(release, zip);
            Path unpacked = work.resolve("unpacked");
            unzip(zip, unpacked);
            Path root = distributionRoot(unpacked);
            replace(root, home);
        } finally {
            deleteTree(work);
        }
    }

    /** Checks the zip against SHA256SUMS.txt when the release has one (every release since the CLI ships). */
    private static void verify(Release release, Path zip) throws Exception {
        if (release.sums == null) {
            throw new IOException("the release has no SHA256SUMS.txt to check the download against");
        }
        HttpResponse<String> sums = client().send(HttpRequest.newBuilder(new URI(release.sums)).timeout(TIMEOUT)
                .header("User-Agent", "ple-cli/" + version()).build(), HttpResponse.BodyHandlers.ofString());
        String name = release.zip.substring(release.zip.lastIndexOf('/') + 1);
        String expected = null;
        for (String line : sums.body().split("\r?\n")) {
            String[] parts = line.trim().split("\\s+\\*?");
            if (parts.length == 2 && parts[1].equals(name)) {
                expected = parts[0].toLowerCase(Locale.ROOT);
            }
        }
        if (expected == null) {
            throw new IOException(name + " is not listed in SHA256SUMS.txt");
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(zip)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) {
                digest.update(b, 0, n);
            }
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) {
            throw new IOException("checksum mismatch for " + name);
        }
    }

    private static void unzip(Path zip, Path into) throws IOException {
        Path base = into.toAbsolutePath().normalize();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                Path target = base.resolve(e.getName()).normalize();
                if (!target.startsWith(base)) {
                    throw new IOException("unsafe path in the zip: " + e.getName());
                }
                if (e.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** The folder holding {@code bin/} and {@code lib/}: the zip's single top folder ({@code ple-cli-x.y.z/}). */
    private static Path distributionRoot(Path unpacked) throws IOException {
        if (Files.isDirectory(unpacked.resolve("lib"))) {
            return unpacked;
        }
        try (Stream<Path> s = Files.list(unpacked)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (Files.isDirectory(p.resolve("lib")) && Files.isDirectory(p.resolve("bin"))) {
                    return p;
                }
            }
        }
        throw new IOException("the zip holds no ple distribution (bin/ and lib/)");
    }

    /**
     * Puts the new {@code lib/} and {@code bin/} in place. The running JVM keeps its open jars (on Unix a replaced
     * file lives on until it is closed), so the old version finishes cleanly.
     */
    private static void replace(Path from, Path home) throws IOException {
        for (String dir : new String[] {"lib", "bin"}) {
            Path source = from.resolve(dir);
            Path target = home.resolve(dir);
            Path staged = home.resolve(dir + ".new");
            Path old = home.resolve(dir + ".old");
            deleteTree(staged);
            deleteTree(old);
            copyTree(source, staged);
            if (dir.equals("bin")) {
                try (Stream<Path> s = Files.list(staged)) {
                    s.forEach(p -> p.toFile().setExecutable(true, false));
                }
            }
            Files.move(target, old, StandardCopyOption.ATOMIC_MOVE);
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE);
            deleteTree(old);
        }
    }

    private static Integer rerun(Path home, String[] args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(home.resolve("bin").resolve("ple").toString());
        cmd.addAll(List.of(args));
        try {
            ProcessBuilder builder = new ProcessBuilder(cmd).inheritIO();
            builder.environment().put("PLE_NO_UPDATE_CHECK", "1");
            Process p = builder.start();
            return p.waitFor();
        } catch (IOException e) {
            System.err.println("Could not start the new version: " + e.getMessage());
            return Main.IO_ERR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Main.IO_ERR;
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(t);
                } else {
                    Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (Stream<Path> s = Files.walk(p)) {
            List<Path> all = new ArrayList<>();
            s.forEach(all::add);
            for (int i = all.size() - 1; i >= 0; i--) {
                Files.deleteIfExists(all.get(i));
            }
        }
    }
}
