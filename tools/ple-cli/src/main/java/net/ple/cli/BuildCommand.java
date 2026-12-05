package net.ple.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import net.ple.format.manifest.Manifest;
import net.ple.sdk.Tweak;

/**
 * {@code ple build}: compiles {@code src/main/java} against the SDK (Java 8 bytecode) and dexes it with d8,
 * {@code --min-api} = manifest {@code android.minSdk} (ADR-0010), into {@code build/ple/classes.dex}. Uses its own
 * {@code build/ple} directory so it never clobbers Gradle outputs in {@code build/}.
 */
final class BuildCommand implements Command {

    private static final long D8_TIMEOUT_MINUTES = 5;

    @Override
    public String name() {
        return "build";
    }

    @Override
    public String summary() {
        return "compile a tweak project to build/ple/classes.dex";
    }

    @Override
    public String usage() {
        return "<dir> [--android-home <sdk>] [--strict]";
    }

    @Override
    public Set<String> flags() {
        return new HashSet<>(Collections.singletonList("android-home"));
    }

    @Override
    public int run(Args args, PrintStream out, PrintStream err) throws CliException {
        Path dir;
        try {
            args.checkFlags(Collections.singleton("strict"));
            dir = Paths.get(args.positional(1).get(0));
        } catch (Args.UsageException e) {
            throw new CliException(Main.USAGE, e.getMessage() + "\nusage: ple build " + usage());
        }
        Manifest manifest = Manifests.load(dir, args.flag("strict"), err);
        AndroidSdk sdk = AndroidSdk.locate(args.value("android-home"));

        Path src = dir.resolve("src/main/java");
        Path build = outputDir(dir);
        Path classes = build.resolve("classes");
        Path dexOut = build.resolve("dex");
        List<String> sources = javaSources(src);
        if (sources.isEmpty()) {
            throw new CliException(Main.NO_INPUT, "no .java files under " + src);
        }
        try {
            deleteRecursively(build);
            Files.createDirectories(classes);
            Files.createDirectories(dexOut);
        } catch (IOException e) {
            throw new CliException(Main.CANT_CREATE, "cannot prepare " + build + ": " + e.getMessage(), e);
        }

        String sdkClasspath = sdkClasspath();
        // android.jar too: tweaks may use framework classes the engine exposes to them (android.*, org.json, org.xml).
        compile(sources, sdkClasspath + java.io.File.pathSeparator + sdk.androidJar(), classes, err);
        Path entry = classes.resolve(manifest.entryPoint().replace('.', '/') + ".class");
        if (!Files.isRegularFile(entry)) {
            throw new CliException(Main.DATA_ERR, "entryPoint " + manifest.entryPoint() + " was not compiled from "
                    + src);
        }
        dex(sdk, sdkClasspath, classes, dexOut, manifest.android().minSdk(), err);

        Path dex = dexOut.resolve("classes.dex");
        Path target = build.resolve("classes.dex");
        try {
            if (!Files.isRegularFile(dex)) {
                throw new CliException(Main.SOFTWARE, "d8 did not produce " + dex);
            }
            try (Stream<Path> s = Files.list(dexOut)) {
                if (s.count() != 1) {
                    throw new CliException(Main.DATA_ERR, "d8 produced more than one dex file; tweaks must fit one DEX");
                }
            }
            Files.move(dex, target);
            Files.delete(dexOut);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot write " + target + ": " + e.getMessage(), e);
        }
        out.println("Built " + manifest + " -> " + target + " (min-api " + manifest.android().minSdk() + ")");
        return Main.OK;
    }

    /** {@code <dir>/build/ple}: where build writes and pack reads {@code classes.dex}. */
    static Path outputDir(Path projectDir) {
        return projectDir.resolve("build").resolve("ple");
    }

    private static List<String> javaSources(Path src) throws CliException {
        if (!Files.isDirectory(src)) {
            return Collections.emptyList();
        }
        try (Stream<Path> s = Files.walk(src)) {
            return s.filter(p -> p.toString().endsWith(".java") && Files.isRegularFile(p))
                    .map(Path::toString).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + src + ": " + e.getMessage(), e);
        }
    }

    /** Where the SDK classes the CLI itself runs with live (jar in a distribution, directory in tests). */
    static String sdkClasspath() throws CliException {
        try {
            return Paths.get(Tweak.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException | RuntimeException e) {
            throw new CliException(Main.SOFTWARE, "cannot locate the PLE SDK classes: " + e, e);
        }
    }

    private static void compile(List<String> sources, String classpath, Path classes, PrintStream err)
            throws CliException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new CliException(Main.SOFTWARE, "no Java compiler available: run ple with a JDK, not a JRE");
        }
        List<String> argv = new ArrayList<>(Arrays.asList("--release", "8", "-encoding", "UTF-8", "-Xlint:all",
                "-Xlint:-options", "-proc:none", "-classpath", classpath, "-d", classes.toString()));
        argv.addAll(sources);
        int rc = javac.run(null, err, err, argv.toArray(new String[0]));
        if (rc != 0) {
            throw new CliException(Main.DATA_ERR, "javac failed (exit " + rc + ")");
        }
    }

    private static void dex(AndroidSdk sdk, String sdkClasspath, Path classes, Path out, int minApi, PrintStream err)
            throws CliException {
        List<String> classFiles;
        try (Stream<Path> s = Files.walk(classes)) {
            classFiles = s.filter(p -> p.toString().endsWith(".class")).map(Path::toString).sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + classes + ": " + e.getMessage(), e);
        }
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        List<String> cmd = new ArrayList<>(Arrays.asList(java, "-cp", sdk.d8Jar().toString(), "com.android.tools.r8.D8",
                "--release", "--min-api", Integer.toString(minApi), "--lib", sdk.androidJar().toString(),
                "--classpath", sdkClasspath, "--output", out.toString()));
        cmd.addAll(classFiles);
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String output;
            try (InputStream in = p.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!p.waitFor(D8_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new CliException(Main.SOFTWARE, "d8 timed out after " + D8_TIMEOUT_MINUTES + " minutes");
            }
            if (!output.isBlank()) {
                err.print(output);
            }
            if (p.exitValue() != 0) {
                throw new CliException(Main.DATA_ERR, "d8 failed (exit " + p.exitValue() + ")");
            }
        } catch (IOException e) {
            throw new CliException(Main.SOFTWARE, "cannot run d8: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CliException(Main.SOFTWARE, "interrupted while running d8", e);
        }
    }

    private static void deleteRecursively(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (Stream<Path> s = Files.walk(p)) {
            for (Path x : s.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                Files.delete(x);
            }
        }
    }

}
