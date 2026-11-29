package net.ple.root;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds an {@code su} binary and identifies the root solution WITHOUT asking for root (so no grant dialog
 * appears): checks known paths and {@code PATH}, then reads the version banner ({@code su -v}), which SuperSU and
 * Magisk print without elevation, and matches manager packages.
 */
public final class SuDetector {

    /** Known su locations, most specific first. */
    public static final List<String> KNOWN_PATHS = Collections.unmodifiableList(Arrays.asList(
            "/sbin/su", "/su/bin/su", "/magisk/.core/bin/su", "/system/xbin/su", "/system/bin/su",
            "/system/sbin/su", "/vendor/bin/su"));

    /** Which root solution was found. */
    public enum Flavor { SUPERSU, MAGISK, SUPERUSER_KOUSH, SUPERUSER_CWM, TEST_SU, LEGACY, UNKNOWN }

    /** Environment access, injectable for tests. */
    public interface Probe {
        boolean isFile(String path);

        /** Value of an environment variable, or {@code null}. */
        String env(String name);

        /**
         * Runs {@code argv} WITHOUT root and returns stdout+stderr, or {@code null} if it could not run or timed out.
         */
        String runUnprivileged(List<String> argv, long timeoutMillis);
    }

    /** Detection result. */
    public static final class Result {
        public final boolean found;
        public final String path;
        public final Flavor flavor;
        public final String version;
        /** Human-readable explanation, shown in the System screen. */
        public final String reason;

        Result(boolean found, String path, Flavor flavor, String version, String reason) {
            this.found = found;
            this.path = path;
            this.flavor = flavor;
            this.version = version;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return found ? flavor + " " + version + " at " + path : "no su: " + reason;
        }
    }

    private SuDetector() {
    }

    /**
     * @param installedPackages package names installed on the device (from PackageManager)
     */
    public static Result detect(Probe probe, Set<String> installedPackages) {
        List<String> candidates = new ArrayList<String>(KNOWN_PATHS);
        String path = probe.env("PATH");
        if (path != null) {
            for (String dir : path.split(":")) {
                if (dir.length() > 0) {
                    String p = dir + "/su";
                    if (!candidates.contains(p)) {
                        candidates.add(p);
                    }
                }
            }
        }
        String found = null;
        for (String c : candidates) {
            if (probe.isFile(c)) {
                found = c;
                break;
            }
        }
        if (found == null) {
            return new Result(false, null, null, null, "su binary not found (device is not rooted)");
        }
        String banner = probe.runUnprivileged(Arrays.asList(found, "-v"), 3000);
        String version = banner == null ? "" : firstLine(banner);
        Flavor flavor = classify(version, installedPackages);
        return new Result(true, found, flavor, version, "found " + found);
    }

    static Flavor classify(String banner, Set<String> packages) {
        String b = banner.toUpperCase(Locale.US);
        if (b.contains("MAGISKSU") || b.contains("MAGISK")) {
            return Flavor.MAGISK;
        }
        if (b.contains("SUPERSU")) {
            return Flavor.SUPERSU;
        }
        if (b.contains("PLE-TEST-SU")) {
            return Flavor.TEST_SU;
        }
        if (packages.contains("com.topjohnwu.magisk")) {
            return Flavor.MAGISK;
        }
        if (packages.contains("eu.chainfire.supersu") || packages.contains("eu.chainfire.supersu.pro")) {
            return Flavor.SUPERSU;
        }
        if (packages.contains("com.koushikdutta.superuser")) {
            return Flavor.SUPERUSER_KOUSH;
        }
        if (packages.contains("com.noshufou.android.su") || packages.contains("com.noshufou.android.su.elite")) {
            return Flavor.SUPERUSER_CWM;
        }
        if (b.length() == 0 || b.contains("NOT ALLOWED") || b.contains("UNKNOWN")) {
            return Flavor.LEGACY;
        }
        return Flavor.UNKNOWN;
    }

    private static String firstLine(String s) {
        String t = s.trim();
        int nl = t.indexOf('\n');
        return nl < 0 ? t : t.substring(0, nl).trim();
    }
}
