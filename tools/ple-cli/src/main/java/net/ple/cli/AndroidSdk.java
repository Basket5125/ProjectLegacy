package net.ple.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Locates the Android SDK pieces {@code ple build} needs: d8 and an {@code android.jar} for desugaring. */
final class AndroidSdk {

    private final Path d8Jar;
    private final Path androidJar;

    private AndroidSdk(Path d8Jar, Path androidJar) {
        this.d8Jar = d8Jar;
        this.androidJar = androidJar;
    }

    Path d8Jar() {
        return d8Jar;
    }

    Path androidJar() {
        return androidJar;
    }

    /** Uses {@code explicitHome}, else {@code ANDROID_HOME}, else {@code ANDROID_SDK_ROOT}. */
    static AndroidSdk locate(String explicitHome) throws CliException {
        String home = explicitHome;
        if (home == null) {
            home = System.getenv("ANDROID_HOME");
        }
        if (home == null) {
            home = System.getenv("ANDROID_SDK_ROOT");
        }
        if (home == null) {
            throw new CliException(Main.NO_INPUT,
                    "Android SDK not found: pass --android-home or set ANDROID_HOME (needs build-tools with d8)");
        }
        Path root = Paths.get(home);
        Path d8 = highest(root.resolve("build-tools"), "lib/d8.jar");
        Path platform = highest(root.resolve("platforms"), "android.jar");
        if (d8 == null) {
            throw new CliException(Main.NO_INPUT, "no build-tools/*/lib/d8.jar under " + root);
        }
        if (platform == null) {
            throw new CliException(Main.NO_INPUT, "no platforms/android-*/android.jar under " + root);
        }
        return new AndroidSdk(d8, platform);
    }

    /** Child of {@code dir} with the highest version-like name that contains {@code relative}. */
    private static Path highest(Path dir, String relative) throws CliException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        List<Path> candidates = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> Files.isRegularFile(p.resolve(relative))).forEach(candidates::add);
        } catch (IOException e) {
            throw new CliException(Main.IO_ERR, "cannot list " + dir + ": " + e.getMessage(), e);
        }
        candidates.sort((a, b) -> compareVersionNames(a.getFileName().toString(), b.getFileName().toString()));
        return candidates.isEmpty() ? null : candidates.get(candidates.size() - 1).resolve(relative);
    }

    /** Compares names like {@code 36.0.0}, {@code android-34}, {@code android-37.0} numerically by segments. */
    static int compareVersionNames(String a, String b) {
        String[] x = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] y = b.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long xi = i < x.length && !x[i].isEmpty() ? Long.parseLong(x[i]) : 0;
            long yi = i < y.length && !y[i].isEmpty() ? Long.parseLong(y[i]) : 0;
            if (xi != yi) {
                return Long.compare(xi, yi);
            }
        }
        return a.compareTo(b);
    }
}
