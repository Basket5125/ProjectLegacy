package net.ple.format.pkg;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** File path rules inside a {@code .ple} package (format spec §1.2). */
public final class PathRules {

    /** Maximum path length in bytes (paths are ASCII, so also in characters). */
    public static final int MAX_LENGTH = 255;

    private PathRules() {
    }

    public static boolean isValid(String path) {
        return problem(path) == null;
    }

    /**
     * @return a human-readable reason why {@code path} is invalid, or {@code null} if it is valid
     */
    public static String problem(String path) {
        if (path == null || path.length() == 0) {
            return "empty path";
        }
        if (path.length() > MAX_LENGTH) {
            return "path longer than " + MAX_LENGTH + " characters";
        }
        if (path.charAt(0) == '/') {
            return "absolute path";
        }
        int segmentStart = 0;
        for (int i = 0; i <= path.length(); i++) {
            if (i == path.length() || path.charAt(i) == '/') {
                String reason = segmentProblem(path, segmentStart, i);
                if (reason != null) {
                    return reason;
                }
                segmentStart = i + 1;
            }
        }
        return null;
    }

    private static String segmentProblem(String path, int start, int end) {
        if (start == end) {
            return "empty path segment";
        }
        if (end - start == 1 && path.charAt(start) == '.') {
            return "'.' segment";
        }
        if (end - start == 2 && path.charAt(start) == '.' && path.charAt(start + 1) == '.') {
            return "'..' segment";
        }
        for (int i = start; i < end; i++) {
            char c = path.charAt(i);
            boolean alnum = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (i == start) {
                if (!alnum && c != '_') {
                    return "segment must start with a letter, digit or '_'";
                }
            } else if (!alnum && c != '_' && c != '.' && c != '-') {
                return c == '\\' ? "backslash in path" : "character '" + printable(c) + "' not allowed";
            }
        }
        return null;
    }

    private static String printable(char c) {
        return c < 0x20 || c > 0x7e ? String.format(Locale.US, "\\u%04x", (int) c) : String.valueOf(c);
    }

    /**
     * Finds two paths differing only in letter case (FAT-formatted SD cards on old Android cannot store both).
     *
     * @return {@code {first, second}} of the first collision in iteration order, or {@code null}
     */
    public static String[] caseCollision(Collection<String> paths) {
        Map<String, String> seen = new HashMap<String, String>();
        for (String p : paths) {
            String key = p.toLowerCase(Locale.US);
            String previous = seen.put(key, p);
            if (previous != null && !previous.equals(p)) {
                return new String[] {previous, p};
            }
        }
        return null;
    }
}
