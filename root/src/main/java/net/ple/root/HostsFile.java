package net.ple.root;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure text operations on a hosts file: insert, replace and remove the P:Le managed block (prompt §5.1).
 *
 * <pre>
 * # &gt;&gt;&gt; P:Le managed — do not edit
 * 127.80.0.1 api.pinterest.com
 * # &lt;&lt;&lt; P:Le managed
 * </pre>
 *
 * <p>Guarantees: everything outside the block is preserved byte-for-byte; {@code remove(apply(x, e)) == x} for any
 * text {@code x} without a block (including text without a final newline and CRLF files); applying is idempotent;
 * a half-written block (start marker without end marker, or a stray end marker) is repaired by removal.
 */
public final class HostsFile {

    /** First line of the managed block, exactly as in the prompt §5.1. */
    public static final String BEGIN = "# >>> P:Le managed — do not edit";
    /** Last line of the managed block. */
    public static final String END = "# <<< P:Le managed";

    private HostsFile() {
    }

    /**
     * Returns {@code text} with the managed block set to {@code entries} (host to IP, written in iteration order).
     * An empty map removes the block.
     *
     * @throws IllegalArgumentException if a host or address is empty or contains whitespace or '#'
     */
    public static String apply(String text, Map<String, String> entries) {
        String base = remove(text);
        if (entries.isEmpty()) {
            return base;
        }
        String eol = lineEnding(base);
        StringBuilder block = new StringBuilder();
        block.append(BEGIN).append(eol);
        for (Map.Entry<String, String> e : entries.entrySet()) {
            String host = checkToken(e.getKey(), "host");
            String ip = checkToken(e.getValue(), "address");
            block.append(ip).append(' ').append(host).append(eol);
        }
        block.append(END);
        if (base.isEmpty() || endsWithEol(base)) {
            // Normal case: block becomes the tail, ending with a line break.
            return base + block + eol;
        }
        // The original lacks a final newline: separate with one and keep the block's last line unterminated,
        // so remove() can strip exactly that separator and restore the original bytes.
        return base + eol + block;
    }

    /** Returns {@code text} without any managed block (also repairs half-written blocks). */
    public static String remove(String text) {
        List<int[]> lines = lines(text);
        int begin = -1;
        for (int i = 0; i < lines.size(); i++) {
            String content = content(text, lines.get(i));
            if (content.equals(BEGIN) && begin < 0) {
                begin = i;
            } else if (content.equals(END)) {
                if (begin >= 0) {
                    return remove(cut(text, lines, begin, i));
                }
                // Stray end marker without a beginning: drop just that line.
                return remove(cut(text, lines, i, i));
            }
        }
        if (begin >= 0) {
            // Beginning without an end (interrupted write): the block runs to the end of the file.
            return cut(text, lines, begin, lines.size() - 1);
        }
        return text;
    }

    /** True if the text contains a complete or partial managed block. */
    public static boolean hasManagedBlock(String text) {
        for (int[] line : lines(text)) {
            String c = content(text, line);
            if (c.equals(BEGIN) || c.equals(END)) {
                return true;
            }
        }
        return false;
    }

    /** Host to address entries of the (first complete) managed block; empty if none. */
    public static Map<String, String> managedEntries(String text) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        boolean inside = false;
        for (int[] line : lines(text)) {
            String c = content(text, line);
            if (c.equals(BEGIN)) {
                inside = true;
            } else if (c.equals(END)) {
                break;
            } else if (inside) {
                String[] parts = c.trim().split("\\s+");
                if (parts.length >= 2 && !parts[0].startsWith("#")) {
                    for (int i = 1; i < parts.length; i++) {
                        out.put(parts[i], parts[0]);
                    }
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /** Removes lines {@code from..to} (inclusive) plus, if the block ended the file unterminated, its separator. */
    private static String cut(String text, List<int[]> lines, int from, int to) {
        int start = lines.get(from)[0];
        int[] last = lines.get(to);
        int end = last[2];
        boolean lastUnterminated = last[1] == last[2] && end == text.length();
        if (lastUnterminated && from > 0 && content(text, last).equals(END)) {
            // A complete block ending the file without a newline was written by apply() after a separator
            // line break it added; drop that separator too. (Truncated blocks keep the preceding text intact.)
            start = lines.get(from - 1)[1];
        }
        return text.substring(0, start) + text.substring(end);
    }

    /** Lines as {@code [start, contentEnd, endIncludingEol]}. */
    private static List<int[]> lines(String text) {
        List<int[]> out = new ArrayList<int[]>();
        int pos = 0;
        int n = text.length();
        while (pos < n) {
            int nl = text.indexOf('\n', pos);
            if (nl < 0) {
                out.add(new int[] {pos, n, n});
                break;
            }
            int contentEnd = nl > pos && text.charAt(nl - 1) == '\r' ? nl - 1 : nl;
            out.add(new int[] {pos, contentEnd, nl + 1});
            pos = nl + 1;
        }
        return out;
    }

    private static String content(String text, int[] line) {
        return text.substring(line[0], line[1]);
    }

    private static String lineEnding(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    private static boolean endsWithEol(String text) {
        return text.endsWith("\n");
    }

    private static String checkToken(String s, String what) {
        if (s == null || s.length() == 0) {
            throw new IllegalArgumentException("Empty " + what);
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || c == '#' || c == 0x7f) {
                throw new IllegalArgumentException("Invalid character in " + what + ": " + s);
            }
        }
        return s;
    }
}
