package net.ple.format.version;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable SemVer 2.0.0 version ({@code MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD]}).
 *
 * <p>Ordering follows SemVer 2.0.0 §11. Build metadata is kept for display but ignored by
 * {@link #compareTo}, {@link #equals} and {@link #hashCode}: two packages differing only in build
 * metadata are the same version (format spec §2.3).
 */
public final class Version implements Comparable<Version> {

    private final long major;
    private final long minor;
    private final long patch;
    private final List<String> prerelease;
    private final String build;

    private Version(long major, long minor, long patch, List<String> prerelease, String build) {
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.prerelease = prerelease;
        this.build = build;
    }

    /** Creates a release version without prerelease or build metadata. */
    public static Version of(long major, long minor, long patch) {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException("Version numbers must be non-negative");
        }
        return new Version(major, minor, patch, Collections.<String>emptyList(), "");
    }

    /**
     * Parses a strict SemVer 2.0.0 string.
     *
     * @throws VersionFormatException with the offending character position
     */
    public static Version parse(String text) {
        if (text == null) {
            throw new VersionFormatException("Version is null", "", 0);
        }
        return new Parser(text, 0, text.length()).parseVersion();
    }

    static Version parse(String source, int start, int end) {
        return new Parser(source, start, end).parseVersion();
    }

    public long major() {
        return major;
    }

    public long minor() {
        return minor;
    }

    public long patch() {
        return patch;
    }

    /** Dot-separated prerelease identifiers; empty for a release version. */
    public List<String> prerelease() {
        return prerelease;
    }

    public boolean isPrerelease() {
        return !prerelease.isEmpty();
    }

    /** Build metadata without the leading {@code +}; empty if absent. */
    public String build() {
        return build;
    }

    /** True if both versions share {@code MAJOR.MINOR.PATCH}. */
    public boolean sameCore(Version other) {
        return major == other.major && minor == other.minor && patch == other.patch;
    }

    /** This version without prerelease and build metadata. */
    public Version release() {
        return isPrerelease() || !build.isEmpty() ? of(major, minor, patch) : this;
    }

    @Override
    public int compareTo(Version o) {
        int c = compareLong(major, o.major);
        if (c != 0) {
            return c;
        }
        c = compareLong(minor, o.minor);
        if (c != 0) {
            return c;
        }
        c = compareLong(patch, o.patch);
        if (c != 0) {
            return c;
        }
        // A release has higher precedence than any prerelease of the same core.
        if (prerelease.isEmpty() && o.prerelease.isEmpty()) {
            return 0;
        }
        if (prerelease.isEmpty()) {
            return 1;
        }
        if (o.prerelease.isEmpty()) {
            return -1;
        }
        int n = Math.min(prerelease.size(), o.prerelease.size());
        for (int i = 0; i < n; i++) {
            c = compareIdentifier(prerelease.get(i), o.prerelease.get(i));
            if (c != 0) {
                return c;
            }
        }
        return compareLong(prerelease.size(), o.prerelease.size());
    }

    private static int compareIdentifier(String a, String b) {
        boolean an = isNumeric(a);
        boolean bn = isNumeric(b);
        if (an && bn) {
            // Lengths first: numeric identifiers have no leading zeros, so longer means larger.
            int c = compareLong(a.length(), b.length());
            return c != 0 ? c : Integer.signum(a.compareTo(b));
        }
        if (an) {
            return -1; // numeric identifiers sort before alphanumeric ones
        }
        if (bn) {
            return 1;
        }
        return Integer.signum(a.compareTo(b));
    }

    private static boolean isNumeric(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    // Long.compare is API 19; Dalvik 2.3 does not have it (ADR-0003).
    private static int compareLong(long a, long b) {
        return a < b ? -1 : (a == b ? 0 : 1);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Version && compareTo((Version) obj) == 0;
    }

    @Override
    public int hashCode() {
        int h = (int) (major ^ (major >>> 32));
        h = 31 * h + (int) (minor ^ (minor >>> 32));
        h = 31 * h + (int) (patch ^ (patch >>> 32));
        return 31 * h + prerelease.hashCode();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder().append(major).append('.').append(minor).append('.').append(patch);
        if (!prerelease.isEmpty()) {
            sb.append('-');
            for (int i = 0; i < prerelease.size(); i++) {
                if (i > 0) {
                    sb.append('.');
                }
                sb.append(prerelease.get(i));
            }
        }
        if (!build.isEmpty()) {
            sb.append('+').append(build);
        }
        return sb.toString();
    }

    /** Hand-written parser: precise error positions, no regex backtracking on hostile input. */
    private static final class Parser {
        private final String s;
        private final int end;
        private int pos;

        Parser(String s, int start, int end) {
            this.s = s;
            this.pos = start;
            this.end = end;
        }

        Version parseVersion() {
            if (pos >= end) {
                throw error("Empty version");
            }
            long major = number("major");
            expect('.');
            long minor = number("minor");
            expect('.');
            long patch = number("patch");
            List<String> pre = Collections.emptyList();
            String build = "";
            if (pos < end && s.charAt(pos) == '-') {
                pos++;
                pre = identifiers(true);
            }
            if (pos < end && s.charAt(pos) == '+') {
                pos++;
                int buildStart = pos;
                identifiers(false);
                build = s.substring(buildStart, pos);
            }
            if (pos != end) {
                throw error("Unexpected character '" + s.charAt(pos) + "'");
            }
            return new Version(major, minor, patch, pre, build);
        }

        private long number(String what) {
            int start = pos;
            while (pos < end && isDigit(s.charAt(pos))) {
                pos++;
            }
            if (start == pos) {
                throw error("Expected " + what + " version number");
            }
            if (pos - start > 1 && s.charAt(start) == '0') {
                throw new VersionFormatException("Leading zero in " + what + " version number", s, start);
            }
            if (pos - start > 15) {
                throw new VersionFormatException("Version number too large", s, start);
            }
            return Long.parseLong(s.substring(start, pos));
        }

        private List<String> identifiers(boolean prerelease) {
            List<String> ids = new ArrayList<String>();
            while (true) {
                int start = pos;
                while (pos < end && isIdentChar(s.charAt(pos))) {
                    pos++;
                }
                if (start == pos) {
                    throw error("Empty " + (prerelease ? "prerelease" : "build") + " identifier");
                }
                String id = s.substring(start, pos);
                if (prerelease && id.length() > 1 && id.charAt(0) == '0' && isNumeric(id)) {
                    throw new VersionFormatException("Leading zero in numeric prerelease identifier", s, start);
                }
                ids.add(id);
                if (pos < end && s.charAt(pos) == '.') {
                    pos++;
                    continue;
                }
                return Collections.unmodifiableList(ids);
            }
        }

        private void expect(char c) {
            if (pos >= end || s.charAt(pos) != c) {
                throw error("Expected '" + c + "'");
            }
            pos++;
        }

        private VersionFormatException error(String message) {
            return new VersionFormatException(message, s, pos);
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private static boolean isIdentChar(char c) {
            return isDigit(c) || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '-';
        }
    }
}
