package net.ple.format.pkg;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.ple.format.FormatException;
import net.ple.format.util.Hex;
import net.ple.format.util.Utf8;

/**
 * Canonical {@code CHECKSUMS} file (format spec §3): {@code <64 lower hex>  <path>\n} per file, sorted by the
 * UTF-8 bytes of the path, LF line endings, trailing LF, no BOM. Paths are ASCII (spec §1.2), so
 * {@link String#compareTo} order equals UTF-8 byte order.
 */
public final class Checksums {

    private static final String FILE_NAME = PackageLayout.CHECKSUMS;
    private static final int MAX_BYTES = PackageLayout.MAX_CHECKSUMS_BYTES;

    private final Map<String, String> entries;

    private Checksums(TreeMap<String, String> entries) {
        this.entries = Collections.unmodifiableMap(entries);
    }

    /**
     * Builds a checksum list.
     *
     * @param sha256ByPath path to lower-case SHA-256 hex
     * @throws IllegalArgumentException for an invalid path, a reserved name, a case collision or a bad digest
     */
    public static Checksums of(Map<String, String> sha256ByPath) {
        TreeMap<String, String> sorted = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : sha256ByPath.entrySet()) {
            String path = e.getKey();
            String problem = PathRules.problem(path);
            if (problem != null) {
                throw new IllegalArgumentException("Invalid path '" + path + "': " + problem);
            }
            if (PackageLayout.isReserved(path)) {
                throw new IllegalArgumentException("Reserved file name: " + path);
            }
            if (!Hex.isLowerHex(e.getValue(), 64)) {
                throw new IllegalArgumentException("Not a lower-case SHA-256 hex digest for " + path);
            }
            sorted.put(path, e.getValue());
        }
        String[] collision = PathRules.caseCollision(sorted.keySet());
        if (collision != null) {
            throw new IllegalArgumentException("Paths differ only in case: " + collision[0] + ", " + collision[1]);
        }
        return new Checksums(sorted);
    }

    /**
     * Parses a CHECKSUMS file, accepting only its canonical form.
     *
     * @throws FormatException code {@code checksums-not-canonical} with the offending line, or
     *         {@code entry-too-large}
     */
    public static Checksums parse(byte[] bytes) throws FormatException {
        if (bytes.length > MAX_BYTES) {
            throw new FormatException(FILE_NAME, "entry-too-large", "CHECKSUMS is larger than " + MAX_BYTES + " bytes");
        }
        if (bytes.length == 0) {
            throw notCanonical(0, "file is empty");
        }
        if (bytes[bytes.length - 1] != '\n') {
            throw notCanonical(0, "missing trailing LF");
        }
        TreeMap<String, String> map = new TreeMap<String, String>();
        String previous = null;
        int line = 1;
        int start = 0;
        while (start < bytes.length) {
            int end = start;
            while (bytes[end] != '\n') {
                end++;
            }
            String path = parseLine(bytes, start, end, line, map);
            if (previous != null && previous.compareTo(path) >= 0) {
                throw notCanonical(line, previous.equals(path) ? "duplicate path " + path : "paths not sorted");
            }
            previous = path;
            start = end + 1;
            line++;
        }
        String[] collision = PathRules.caseCollision(map.keySet());
        if (collision != null) {
            throw new FormatException(FILE_NAME, "case-collision",
                    "Paths differ only in case: " + collision[0] + ", " + collision[1]);
        }
        return new Checksums(map);
    }

    private static String parseLine(byte[] b, int start, int end, int line, Map<String, String> out)
            throws FormatException {
        // 64 hex + 2 spaces + at least 1 path character.
        if (end - start < 67) {
            throw notCanonical(line, "line too short");
        }
        for (int i = start; i < end; i++) {
            int c = b[i] & 0xff;
            if (c == '\r') {
                throw notCanonical(line, "CR character (use LF line endings)");
            }
            if (c < 0x20 || c > 0x7e) {
                throw notCanonical(line, "non-ASCII or control character");
            }
        }
        String text = new String(b, start, end - start, Utf8.UTF_8);
        String digest = text.substring(0, 64);
        if (!Hex.isLowerHex(digest, 64)) {
            throw notCanonical(line, "digest must be 64 lower-case hex characters");
        }
        if (text.charAt(64) != ' ' || text.charAt(65) != ' ' || text.charAt(66) == ' ') {
            throw notCanonical(line, "digest and path must be separated by exactly two spaces");
        }
        String path = text.substring(66);
        String problem = PathRules.problem(path);
        if (problem != null) {
            throw new FormatException(FILE_NAME, "invalid-path", "Line " + line + ": invalid path '" + path + "': " + problem);
        }
        if (PackageLayout.isReserved(path)) {
            throw notCanonical(line, path + " must not be listed");
        }
        out.put(path, digest);
        return path;
    }

    private static FormatException notCanonical(int line, String reason) {
        return new FormatException(FILE_NAME, "checksums-not-canonical",
                (line > 0 ? "Line " + line + ": " : "") + reason);
    }

    /** Canonical bytes of this list. */
    public byte[] render() {
        ByteArrayOutputStream out = new ByteArrayOutputStream(entries.size() * 100);
        for (Map.Entry<String, String> e : entries.entrySet()) {
            byte[] line = Utf8.encode(e.getValue() + "  " + e.getKey() + "\n");
            out.write(line, 0, line.length);
        }
        return out.toByteArray();
    }

    /** Listed paths in canonical order. */
    public List<String> paths() {
        return Collections.unmodifiableList(new ArrayList<String>(entries.keySet()));
    }

    public boolean contains(String path) {
        return entries.containsKey(path);
    }

    /** Lower-case hex SHA-256 of {@code path}, or {@code null} if not listed. */
    public String sha256(String path) {
        return entries.get(path);
    }

    public int size() {
        return entries.size();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Checksums && ((Checksums) o).entries.equals(entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }
}
