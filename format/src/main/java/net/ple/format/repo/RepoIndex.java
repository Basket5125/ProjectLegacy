package net.ple.format.repo;

import java.util.List;

/**
 * Parsed, validated repository index (spec §7.1).
 *
 * <p>Contract (implemented by fork A of Phase 4):
 * <ul>
 *   <li>{@code static RepoIndexParseResult parse(byte[] json)} — all issues collected; index null on errors;</li>
 *   <li>{@code static byte[] write(String name, long generatedMillis, List<RepoEntry> entries, List<byte[]> manifestJson)}
 *       — deterministic output, manifests embedded verbatim (as parsed JSON objects);</li>
 *   <li>{@code static String resolveUrl(String baseUrl, String entryUrl)}.</li>
 * </ul>
 */
public final class RepoIndex {

    private final String name;
    private final long generatedMillis;
    private final List<RepoEntry> entries;

    public RepoIndex(String name, long generatedMillis, List<RepoEntry> entries) {
        this.name = name;
        this.generatedMillis = generatedMillis;
        this.entries = entries;
    }

    public String name() {
        return name;
    }

    public long generatedMillis() {
        return generatedMillis;
    }

    public List<RepoEntry> entries() {
        return entries;
    }
}
