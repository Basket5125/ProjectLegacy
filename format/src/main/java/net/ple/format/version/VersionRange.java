package net.ple.format.version;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Version range as defined in the format spec §2.4: alternatives separated by {@code ||}, each a
 * space-separated conjunction of comparators ({@code >=}, {@code <=}, {@code >}, {@code <}, {@code =},
 * bare version, {@code ^}, {@code ~}, {@code *}).
 *
 * <p>Prerelease rule (npm semantics): a prerelease version satisfies a comparator set only if some
 * comparator in that same set names a prerelease with the same {@code MAJOR.MINOR.PATCH}.
 */
public final class VersionRange {

    /** Matches every release version (prereleases excluded, as with {@code *}). */
    public static final VersionRange ANY = new VersionRange("*",
            Collections.singletonList(Collections.<Comparator>emptyList()));

    private final String text;
    private final List<List<Comparator>> alternatives;

    private VersionRange(String text, List<List<Comparator>> alternatives) {
        this.text = text;
        this.alternatives = alternatives;
    }

    /**
     * Parses a range.
     *
     * @throws VersionFormatException with the offending character position
     */
    public static VersionRange parse(String text) {
        if (text == null) {
            throw new VersionFormatException("Range is null", "", 0);
        }
        List<List<Comparator>> alternatives = new ArrayList<List<Comparator>>();
        int start = 0;
        while (true) {
            int bar = text.indexOf("||", start);
            int stop = bar < 0 ? text.length() : bar;
            alternatives.add(parseSet(text, start, stop));
            if (bar < 0) {
                break;
            }
            start = bar + 2;
        }
        return new VersionRange(text, Collections.unmodifiableList(alternatives));
    }

    /** Exact-match range for one version. */
    public static VersionRange exactly(Version version) {
        List<Comparator> set = Collections.singletonList(new Comparator(Op.EQ, version));
        return new VersionRange("=" + version, Collections.singletonList(set));
    }

    public boolean isSatisfiedBy(Version version) {
        for (List<Comparator> set : alternatives) {
            if (setMatches(set, version)) {
                return true;
            }
        }
        return false;
    }

    private static boolean setMatches(List<Comparator> set, Version v) {
        for (Comparator c : set) {
            if (!c.test(v)) {
                return false;
            }
        }
        if (!v.isPrerelease()) {
            return true;
        }
        for (Comparator c : set) {
            if (c.version.isPrerelease() && c.version.sameCore(v)) {
                return true;
            }
        }
        return false;
    }

    private static List<Comparator> parseSet(String text, int start, int end) {
        List<Comparator> set = new ArrayList<Comparator>();
        int pos = start;
        boolean sawToken = false;
        while (pos < end) {
            char ch = text.charAt(pos);
            if (ch == ' ' || ch == '\t') {
                pos++;
                continue;
            }
            int tokenEnd = pos;
            while (tokenEnd < end && text.charAt(tokenEnd) != ' ' && text.charAt(tokenEnd) != '\t') {
                tokenEnd++;
            }
            addToken(text, pos, tokenEnd, set);
            sawToken = true;
            pos = tokenEnd;
        }
        if (!sawToken) {
            throw new VersionFormatException("Empty comparator set", text, start);
        }
        return Collections.unmodifiableList(set);
    }

    private static void addToken(String text, int start, int end, List<Comparator> out) {
        if (end - start == 1 && text.charAt(start) == '*') {
            return; // '*' adds no constraint; prereleases stay excluded by the set rule
        }
        char c0 = text.charAt(start);
        char c1 = end - start > 1 ? text.charAt(start + 1) : '\0';
        if (c0 == '^' || c0 == '~') {
            requireVersionAfter(text, start + 1, end);
            Version lo = Version.parse(text, start + 1, end);
            out.add(new Comparator(Op.GE, lo));
            out.add(new Comparator(Op.LT, c0 == '^' ? caretUpper(lo) : Version.of(lo.major(), lo.minor() + 1, 0)));
            return;
        }
        Op op;
        int vStart;
        if (c0 == '>' && c1 == '=') {
            op = Op.GE;
            vStart = start + 2;
        } else if (c0 == '<' && c1 == '=') {
            op = Op.LE;
            vStart = start + 2;
        } else if (c0 == '>') {
            op = Op.GT;
            vStart = start + 1;
        } else if (c0 == '<') {
            op = Op.LT;
            vStart = start + 1;
        } else if (c0 == '=') {
            op = Op.EQ;
            vStart = start + 1;
        } else if (c0 >= '0' && c0 <= '9') {
            op = Op.EQ;
            vStart = start;
        } else {
            throw new VersionFormatException("Unknown comparator '" + text.substring(start, end) + "'", text, start);
        }
        requireVersionAfter(text, vStart, end);
        out.add(new Comparator(op, Version.parse(text, vStart, end)));
    }

    private static void requireVersionAfter(String text, int pos, int end) {
        if (pos >= end) {
            throw new VersionFormatException("Operator must be directly followed by a version", text, pos);
        }
    }

    private static Version caretUpper(Version v) {
        if (v.major() > 0) {
            return Version.of(v.major() + 1, 0, 0);
        }
        if (v.minor() > 0) {
            return Version.of(0, v.minor() + 1, 0);
        }
        return Version.of(0, 0, v.patch() + 1);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof VersionRange && ((VersionRange) obj).alternatives.equals(alternatives);
    }

    @Override
    public int hashCode() {
        return alternatives.hashCode();
    }

    /** The original range text. */
    @Override
    public String toString() {
        return text;
    }

    private enum Op {
        EQ("="), GT(">"), GE(">="), LT("<"), LE("<=");

        final String symbol;

        Op(String symbol) {
            this.symbol = symbol;
        }
    }

    private static final class Comparator {
        final Op op;
        final Version version;

        Comparator(Op op, Version version) {
            this.op = op;
            this.version = version;
        }

        boolean test(Version v) {
            int c = v.compareTo(version);
            switch (op) {
                case EQ:
                    return c == 0;
                case GT:
                    return c > 0;
                case GE:
                    return c >= 0;
                case LT:
                    return c < 0;
                case LE:
                    return c <= 0;
                default:
                    throw new AssertionError(op);
            }
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Comparator && ((Comparator) obj).op == op && ((Comparator) obj).version.equals(version);
        }

        @Override
        public int hashCode() {
            return 31 * op.hashCode() + version.hashCode();
        }

        @Override
        public String toString() {
            return op.symbol + version;
        }
    }
}
