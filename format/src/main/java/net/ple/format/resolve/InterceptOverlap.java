package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import net.ple.format.manifest.InterceptRule;

/**
 * Geometry of {@code intercept} rules (ADR-0009): whether two rules can match the same request.
 * Pure functions; the resolver applies the mode/extends policy on top, and the engine router (Phase 2)
 * reuses the same host and path semantics.
 */
public final class InterceptOverlap {

    private InterceptOverlap() {
    }

    /** True if some request could match both rules. */
    public static boolean overlaps(InterceptRule a, InterceptRule b) {
        return find(a, b) != null;
    }

    /**
     * Describes the common part of two rules.
     *
     * @return the overlap, or {@code null} if the rules are disjoint
     */
    public static Overlap find(InterceptRule a, InterceptRule b) {
        if (!hostsOverlap(a.host(), b.host())) {
            return null;
        }
        List<String> schemes = new ArrayList<String>();
        for (String s : a.schemes()) {
            if (b.schemes().contains(s)) {
                schemes.add(s);
            }
        }
        if (schemes.isEmpty()) {
            return null;
        }
        List<Integer> ports = new ArrayList<Integer>();
        for (Integer p : a.ports()) {
            if (b.ports().contains(p)) {
                ports.add(p);
            }
        }
        if (ports.isEmpty()) {
            return null;
        }
        TreeSet<String> paths = new TreeSet<String>();
        for (String pa : a.paths()) {
            for (String pb : b.paths()) {
                if (isPathPrefix(pa, pb)) {
                    paths.add(pb);
                } else if (isPathPrefix(pb, pa)) {
                    paths.add(pa);
                }
            }
        }
        if (paths.isEmpty()) {
            return null;
        }
        Collections.sort(schemes);
        Collections.sort(ports);
        return new Overlap(narrowerHost(a.host(), b.host()), schemes, ports, new ArrayList<String>(paths));
    }

    /**
     * Host overlap: equal names; a wildcard {@code *.d} covering a name that ends with {@code .d} (at least one
     * more label — {@code *.d} does not cover {@code d}); or two wildcards where one suffix contains the other.
     */
    public static boolean hostsOverlap(String a, String b) {
        String x = a.toLowerCase(Locale.US);
        String y = b.toLowerCase(Locale.US);
        if (x.equals(y)) {
            return true;
        }
        boolean xw = x.startsWith("*.");
        boolean yw = y.startsWith("*.");
        if (xw && yw) {
            String dx = x.substring(2);
            String dy = y.substring(2);
            return dx.endsWith("." + dy) || dy.endsWith("." + dx);
        }
        if (xw) {
            return y.endsWith(x.substring(1));
        }
        if (yw) {
            return x.endsWith(y.substring(1));
        }
        return false;
    }

    /**
     * True if one path prefix covers the other on a segment boundary ({@code /v3} covers {@code /v3/x},
     * not {@code /v35}).
     */
    public static boolean pathsOverlap(String a, String b) {
        return isPathPrefix(a, b) || isPathPrefix(b, a);
    }

    /** True if {@code prefix} covers {@code path} on a segment boundary. */
    static boolean isPathPrefix(String prefix, String path) {
        if (!path.startsWith(prefix)) {
            return false;
        }
        return prefix.endsWith("/") || path.length() == prefix.length() || path.charAt(prefix.length()) == '/';
    }

    private static String narrowerHost(String a, String b) {
        if (!a.startsWith("*.")) {
            return a.toLowerCase(Locale.US);
        }
        if (!b.startsWith("*.")) {
            return b.toLowerCase(Locale.US);
        }
        return (a.length() >= b.length() ? a : b).toLowerCase(Locale.US);
    }

    /** Common part of two overlapping rules. */
    public static final class Overlap {
        private final String host;
        private final List<String> schemes;
        private final List<Integer> ports;
        private final List<String> paths;

        Overlap(String host, List<String> schemes, List<Integer> ports, List<String> paths) {
            this.host = host;
            this.schemes = Collections.unmodifiableList(schemes);
            this.ports = Collections.unmodifiableList(ports);
            this.paths = Collections.unmodifiableList(paths);
        }

        /** The narrower of the two host patterns. */
        public String host() {
            return host;
        }

        public List<String> schemes() {
            return schemes;
        }

        public List<Integer> ports() {
            return ports;
        }

        /** The more specific path of each overlapping pair, sorted. */
        public List<String> paths() {
            return paths;
        }

        /** E.g. {@code api.example.com https:443 /v3/}. */
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(host).append(' ');
            for (int i = 0; i < schemes.size(); i++) {
                sb.append(i == 0 ? "" : ",").append(schemes.get(i));
            }
            sb.append(':');
            for (int i = 0; i < ports.size(); i++) {
                sb.append(i == 0 ? "" : ",").append(ports.get(i));
            }
            for (String p : paths) {
                sb.append(' ').append(p);
            }
            return sb.toString();
        }
    }
}
