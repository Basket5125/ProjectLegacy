package net.ple.format.manifest;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Grammar checks shared by the manifest parser, the package reader and {@code ple-cli}
 * (format spec §2.2, §2.5, §2.6, §2.8, §2.10). All methods are null-safe and return {@code false} for null.
 */
public final class Identifiers {

    /** Maximum length of a package id (spec §2.2). */
    public static final int MAX_PACKAGE_ID_LENGTH = 128;
    /** Maximum length of a host name (spec §2.6). */
    public static final int MAX_HOST_LENGTH = 253;

    private static final Set<String> JAVA_KEYWORDS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null")));

    private Identifiers() {
    }

    /**
     * Package id: {@code segment 1*("." segment)}, {@code segment = lower *(lower / digit) *("-" 1*(lower / digit))},
     * at most {@value #MAX_PACKAGE_ID_LENGTH} chars. Example: {@code net.ple.core-oauth}.
     */
    public static boolean isValidPackageId(String id) {
        if (id == null || id.length() == 0 || id.length() > MAX_PACKAGE_ID_LENGTH) {
            return false;
        }
        String[] segments = splitDots(id);
        if (segments == null || segments.length < 2) {
            return false;
        }
        for (String segment : segments) {
            if (!isLower(segment.charAt(0)) || !isHyphenatedLowerDigits(segment)) {
                return false;
            }
        }
        return true;
    }

    /** Virtual package name: {@code virtual:} followed by {@code [a-z0-9]+(-[a-z0-9]+)*} (spec §2.8). */
    public static boolean isValidVirtualName(String name) {
        if (name == null || !name.startsWith(Dependency.VIRTUAL_PREFIX)) {
            return false;
        }
        String rest = name.substring(Dependency.VIRTUAL_PREFIX.length());
        return rest.length() > 0 && rest.length() <= MAX_PACKAGE_ID_LENGTH && isHyphenatedLowerDigits(rest);
    }

    /** True for a valid package id or a valid virtual name. */
    public static boolean isValidDependencyId(String id) {
        return isValidPackageId(id) || isValidVirtualName(id);
    }

    /** Host name as allowed in {@code intercept[].host}, including a leading {@code *.} wildcard (spec §2.6). */
    public static boolean isValidHost(String host) {
        return hostProblem(host) == null;
    }

    /**
     * Explains why {@code host} is not a valid intercept host.
     *
     * @return {@code null} if valid, {@code "ip"} if it is an IP address literal, otherwise an English reason
     */
    public static String hostProblem(String host) {
        if (host == null || host.length() == 0) {
            return "host is empty";
        }
        if (host.length() > MAX_HOST_LENGTH) {
            return "host is longer than " + MAX_HOST_LENGTH + " characters";
        }
        String name = host;
        if (host.startsWith("*.")) {
            name = host.substring(2);
        }
        if (name.indexOf(':') >= 0 || (name.startsWith("[") && name.endsWith("]"))) {
            return "ip";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '*') {
                return "wildcard '*' is only allowed as the whole first label ('*.example.com')";
            }
            if (c >= 'A' && c <= 'Z') {
                return "host must be lower-case";
            }
            if (!(isLower(c) || isDigit(c) || c == '-' || c == '.')) {
                return "host may contain only a-z, 0-9, '-' and '.' (use punycode 'xn--' for IDN)";
            }
        }
        String[] labels = splitDots(name);
        if (labels == null) {
            return "host has an empty label";
        }
        if (isAllDigits(labels[labels.length - 1])) {
            return "ip";
        }
        if (labels.length < 2) {
            return "host must have at least two labels";
        }
        for (String label : labels) {
            if (label.length() > 63) {
                return "host label longer than 63 characters";
            }
            if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') {
                return "host label must not start or end with '-'";
            }
        }
        return null;
    }

    /** Android application package: segments {@code [a-zA-Z][a-zA-Z0-9_]*}, at least two (spec §2.5). */
    public static boolean isValidAndroidPackage(String pkg) {
        if (pkg == null || pkg.length() == 0 || pkg.length() > 255) {
            return false;
        }
        String[] segments = splitDots(pkg);
        if (segments == null || segments.length < 2) {
            return false;
        }
        for (String s : segments) {
            char c0 = s.charAt(0);
            if (!((c0 >= 'a' && c0 <= 'z') || (c0 >= 'A' && c0 <= 'Z'))) {
                return false;
            }
            for (int i = 1; i < s.length(); i++) {
                char c = s.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || isDigit(c) || c == '_')) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Fully qualified Java class name with a package ({@code net.example.MyTweak}); segments are Java
     * identifiers and not keywords. Nested classes use {@code $}.
     */
    public static boolean isValidJavaClassName(String name) {
        if (name == null || name.length() == 0 || name.length() > 1024) {
            return false;
        }
        String[] segments = splitDots(name);
        if (segments == null || segments.length < 2) {
            return false;
        }
        for (String s : segments) {
            if (JAVA_KEYWORDS.contains(s) || !Character.isJavaIdentifierStart(s.charAt(0))) {
                return false;
            }
            for (int i = 1; i < s.length(); i++) {
                if (!Character.isJavaIdentifierPart(s.charAt(i)) || Character.isIdentifierIgnorable(s.charAt(i))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Setting key: {@code [a-zA-Z][a-zA-Z0-9_]{0,63}} (spec §2.10). */
    public static boolean isValidSettingKey(String key) {
        if (key == null || key.length() == 0 || key.length() > 64) {
            return false;
        }
        char c0 = key.charAt(0);
        if (!((c0 >= 'a' && c0 <= 'z') || (c0 >= 'A' && c0 <= 'Z'))) {
            return false;
        }
        for (int i = 1; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || isDigit(c) || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /** Splits on '.'; returns {@code null} if any segment is empty. */
    private static String[] splitDots(String s) {
        int count = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '.') {
                count++;
            }
        }
        String[] out = new String[count];
        int start = 0;
        int n = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == '.') {
                if (i == start) {
                    return null;
                }
                out[n++] = s.substring(start, i);
                start = i + 1;
            }
        }
        return out;
    }

    /** {@code [a-z0-9]+(-[a-z0-9]+)*}. */
    private static boolean isHyphenatedLowerDigits(String s) {
        if (s.length() == 0 || s.charAt(0) == '-' || s.charAt(s.length() - 1) == '-') {
            return false;
        }
        char prev = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '-') {
                if (prev == '-') {
                    return false;
                }
            } else if (!isLower(c) && !isDigit(c)) {
                return false;
            }
            prev = c;
        }
        return true;
    }

    private static boolean isAllDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!isDigit(s.charAt(i))) {
                return false;
            }
        }
        return s.length() > 0;
    }

    private static boolean isLower(char c) {
        return c >= 'a' && c <= 'z';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
