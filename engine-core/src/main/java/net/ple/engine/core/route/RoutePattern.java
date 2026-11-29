package net.ple.engine.core.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Route path pattern such as {@code /v3/users/{id}/pins/}. Segments are literals or whole-segment parameters
 * {@code {name}}; the pattern matches the entire decoded path, and a trailing slash is significant
 * ({@code /a/} does not match {@code /a}). Parameters never match an empty segment.
 */
public final class RoutePattern {

    private final String text;
    private final String[] segments;
    private final String[] paramNames;
    private final int literalCount;

    private RoutePattern(String text, String[] segments, String[] paramNames, int literalCount) {
        this.text = text;
        this.segments = segments;
        this.paramNames = paramNames;
        this.literalCount = literalCount;
    }

    /** @throws IllegalArgumentException for a malformed pattern */
    public static RoutePattern parse(String pattern) {
        if (pattern == null || !pattern.startsWith("/")) {
            throw new IllegalArgumentException("Route pattern must start with '/': " + pattern);
        }
        if (pattern.indexOf('?') >= 0 || pattern.indexOf('#') >= 0) {
            throw new IllegalArgumentException("Route pattern must not contain a query or fragment: " + pattern);
        }
        String[] segs = split(pattern);
        String[] names = new String[segs.length];
        Set<String> seen = new HashSet<String>();
        int literals = 0;
        for (int i = 0; i < segs.length; i++) {
            String s = segs[i];
            boolean open = s.indexOf('{') >= 0;
            boolean close = s.indexOf('}') >= 0;
            if (open || close) {
                if (!(s.startsWith("{") && s.endsWith("}") && s.indexOf('{', 1) < 0 && s.indexOf('}') == s.length() - 1)) {
                    throw new IllegalArgumentException("Parameters must span a whole segment: " + pattern);
                }
                String name = s.substring(1, s.length() - 1);
                if (!isIdentifier(name)) {
                    throw new IllegalArgumentException("Invalid parameter name '" + name + "' in " + pattern);
                }
                if (!seen.add(name)) {
                    throw new IllegalArgumentException("Duplicate parameter '" + name + "' in " + pattern);
                }
                names[i] = name;
            } else {
                literals++;
            }
        }
        return new RoutePattern(pattern, segs, names, literals);
    }

    /** @return captured parameters (possibly empty), or {@code null} if the path does not match */
    public Map<String, String> match(String path) {
        String[] p = split(path);
        if (p.length != segments.length) {
            return null;
        }
        Map<String, String> params = null;
        for (int i = 0; i < p.length; i++) {
            if (paramNames[i] != null) {
                if (p[i].isEmpty()) {
                    return null;
                }
                if (params == null) {
                    params = new HashMap<String, String>();
                }
                params.put(paramNames[i], p[i]);
            } else if (!segments[i].equals(p[i])) {
                return null;
            }
        }
        return params == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(params);
    }

    /**
     * Specificity order for patterns matching the same path: more literal segments first; on a tie, the pattern
     * whose first differing segment is a literal wins. Returns &gt; 0 if {@code this} is more specific.
     */
    public int compareSpecificity(RoutePattern o) {
        if (literalCount != o.literalCount) {
            return literalCount > o.literalCount ? 1 : -1;
        }
        int n = Math.min(segments.length, o.segments.length);
        for (int i = 0; i < n; i++) {
            boolean a = paramNames[i] == null;
            boolean b = o.paramNames[i] == null;
            if (a != b) {
                return a ? 1 : -1;
            }
        }
        if (segments.length != o.segments.length) {
            return segments.length > o.segments.length ? 1 : -1;
        }
        return 0;
    }

    /** Leading literal part up to (excluding) the first parameter, e.g. {@code /v3/users/} for {@code /v3/users/{id}}. */
    public String literalPrefix() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (paramNames[i] != null) {
                sb.append('/');
                return sb.toString();
            }
            sb.append('/').append(segments[i]);
        }
        return sb.toString();
    }

    public List<String> parameterNames() {
        List<String> out = new ArrayList<String>();
        for (String n : paramNames) {
            if (n != null) {
                out.add(n);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return text;
    }

    /** "/a/b/" → ["a","b",""]; "/" → [""]. */
    static String[] split(String path) {
        List<String> out = new ArrayList<String>();
        int start = 1;
        while (true) {
            int slash = path.indexOf('/', start);
            if (slash < 0) {
                out.add(path.substring(start));
                break;
            }
            out.add(path.substring(start, slash));
            start = slash + 1;
        }
        return out.toArray(new String[out.size()]);
    }

    private static boolean isIdentifier(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (i > 0 && c >= '0' && c <= '9');
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
