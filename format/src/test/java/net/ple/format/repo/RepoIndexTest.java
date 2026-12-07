package net.ple.format.repo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.ple.format.Issue;
import net.ple.format.manifest.Manifest;
import net.ple.format.manifest.ManifestParser;
import net.ple.format.sign.SignatureFile;
import net.ple.format.sign.SignatureStatus;
import net.ple.format.sign.SignatureVerifier;
import net.ple.format.sign.SigningKey;
import net.ple.format.sign.TrustStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RepoIndexTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    static String manifest(String id, String version, String extra) {
        return "{\"formatVersion\":1,\"id\":\"" + id + "\",\"name\":\"X\",\"version\":\"" + version + "\","
                + "\"author\":{\"name\":\"A\"},\"sdkVersion\":1,"
                + "\"intercept\":[{\"host\":\"api.legacy-demo.invalid\"}],\"entryPoint\":\"a.B\"" + extra + "}";
    }

    static String entry(String manifestJson, String url, String size, String sha) {
        return "{\"manifest\":" + manifestJson + ",\"url\":" + url + ",\"size\":" + size + ",\"sha256\":" + sha + "}";
    }

    static String index(String... entries) {
        return "{\"formatVersion\":1,\"name\":\"Demo\",\"generated\":\"2026-12-04T12:00:00Z\",\"packages\":["
                + String.join(",", entries) + "]}";
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static List<String> codes(RepoIndexParseResult r) {
        List<String> out = new ArrayList<>();
        for (Issue i : r.issues()) {
            out.add(i.severity() + " " + i.code() + " " + i.path());
        }
        return out;
    }

    @Test
    void parsesValidIndex() {
        RepoIndexParseResult r = RepoIndex.parse(utf8(index(
                entry(manifest("net.ple.a", "1.0.0", ""), "\"packages/a-1.0.0.ple\"", "10", "\"" + SHA + "\""),
                entry(manifest("net.ple.a", "1.1.0", ""), "\"https://cdn.example/a.ple\"", "11", "\"" + SHA + "\""))));
        assertFalse(r.hasErrors(), codes(r)::toString);
        assertEquals("Demo", r.index().name());
        assertEquals(1796385600000L, r.index().generatedMillis());
        assertEquals(2, r.index().entries().size());
        assertEquals("1.1.0", r.index().entries().get(1).manifest().version().toString());
    }

    @Test
    void reportsEntryProblemsWithPaths() {
        RepoIndexParseResult r = RepoIndex.parse(utf8(index(
                entry(manifest("net.ple.a", "1.0.0", ""), "\"../a.ple\"", "0", "\"ABC\""),
                entry(manifest("Bad Id", "1.0.0", ""), "\"a.ple\"", "1", "\"" + SHA + "\""))));
        assertNull(r.index());
        List<String> c = codes(r);
        assertTrue(c.contains("ERROR invalid-url $.packages[0].url"), c::toString);
        assertTrue(c.contains("ERROR invalid-size $.packages[0].size"), c::toString);
        assertTrue(c.contains("ERROR invalid-sha256 $.packages[0].sha256"), c::toString);
        assertTrue(c.contains("ERROR invalid-id $.packages[1].manifest.id"), c::toString);
    }

    @Test
    void rejectsDuplicatePackagesAndBadHeader() {
        String e = entry(manifest("net.ple.a", "1.0.0", ""), "\"a.ple\"", "1", "\"" + SHA + "\"");
        RepoIndexParseResult r = RepoIndex.parse(utf8(index(e, e)));
        assertTrue(codes(r).contains("ERROR duplicate-package $.packages[1]"), codes(r)::toString);
        r = RepoIndex.parse(utf8("{\"formatVersion\":2,\"name\":\"\",\"generated\":\"2026-13-01T00:00:00Z\",\"packages\":[],\"x\":1}"));
        List<String> c = codes(r);
        assertTrue(c.contains("ERROR unsupported-format-version $.formatVersion"), c::toString);
        assertTrue(c.contains("ERROR invalid-name $.name"), c::toString);
        assertTrue(c.contains("ERROR invalid-date $.generated"), c::toString);
        assertTrue(c.contains("WARNING unknown-field $.x"), c::toString);
    }

    @Test
    void rejectsOversizedIndex() {
        byte[] big = new byte[RepoIndex.MAX_INDEX_BYTES + 1];
        assertTrue(codes(RepoIndex.parse(big)).contains("ERROR too-large $"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a.ple", "packages/a-1.0.0.ple", "https://x.example/a.ple", "http://x.example/p/a.ple"})
    void acceptsUrls(String url) {
        assertTrue(RepoIndex.isValidUrl(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/a.ple", "../a.ple", "a/../b.ple", "a//b.ple", "ftp://x/a", "file:///a", "a b.ple",
        "a\\b.ple", "a.ple?x=1", "https:///a.ple"})
    void rejectsUrls(String url) {
        assertFalse(RepoIndex.isValidUrl(url));
    }

    @Test
    void resolvesUrls() {
        assertEquals("https://r.example/repo/packages/a.ple", RepoIndex.resolveUrl("https://r.example/repo", "packages/a.ple"));
        assertEquals("https://r.example/repo/a.ple", RepoIndex.resolveUrl("https://r.example/repo/", "a.ple"));
        assertEquals("https://cdn/a.ple", RepoIndex.resolveUrl("https://r.example/repo/", "https://cdn/a.ple"));
    }

    @Test
    void writeIsDeterministicSortedAndRoundTrips() {
        byte[] m2 = utf8(manifest("net.ple.b", "2.0.0", ",\"depends\":[{\"id\":\"net.ple.a\",\"version\":\">=1.0.0\"}]"));
        byte[] m1 = utf8(manifest("net.ple.a", "1.0.0", ""));
        RepoEntry e2 = new RepoEntry(ManifestParser.parse(m2).manifest(), "b.ple", 5, SHA);
        RepoEntry e1 = new RepoEntry(ManifestParser.parse(m1).manifest(), "a.ple", 7, SHA);
        byte[] out = RepoIndex.write("Demo", 1796385600000L, Arrays.asList(e2, e1), Arrays.asList(m2, m1));
        byte[] again = RepoIndex.write("Demo", 1796385600000L, Arrays.asList(e1, e2), Arrays.asList(m1, m2));
        assertArrayEquals(out, again);
        RepoIndexParseResult r = RepoIndex.parse(out);
        assertFalse(r.hasErrors(), codes(r)::toString);
        assertEquals("net.ple.a", r.index().entries().get(0).manifest().id());
        assertEquals(">=1.0.0", r.index().entries().get(1).manifest().depends().get(0).range().toString());
        assertTrue(new String(out, StandardCharsets.UTF_8).contains("\"generated\": \"2026-12-04T12:00:00Z\""));
    }

    @Test
    void writesAndParsesDescriptionAndIcons() {
        byte[] m1 = utf8(manifest("net.ple.a", "1.0.0", ""));
        RepoEntry e1 = new RepoEntry(ManifestParser.parse(m1).manifest(), "a.ple", 7, SHA, "icons/a.png", SHA);
        byte[] out = RepoIndex.write("Demo", "Demo tweaks", 1796385600000L, Arrays.asList(e1), Arrays.asList(m1));
        RepoIndexParseResult r = RepoIndex.parse(out);
        assertTrue(r.issues().isEmpty(), codes(r)::toString);
        assertEquals("Demo tweaks", r.index().description());
        assertEquals("icons/a.png", r.index().entries().get(0).iconUrl());
        assertEquals(SHA, r.index().entries().get(0).iconSha256());

        String bad = new String(out, StandardCharsets.UTF_8).replace("\"icons/a.png\"", "\"../a.png\"");
        RepoIndexParseResult r2 = RepoIndex.parse(utf8(bad));
        assertFalse(r2.hasErrors(), codes(r2)::toString);
        assertNull(r2.index().entries().get(0).iconUrl());
    }

    @Test
    void matchesPackageDetectsDrift() {
        Manifest indexed = ManifestParser.parse(utf8(manifest("net.ple.a", "1.0.0",
                ",\"depends\":[{\"id\":\"net.ple.lib\",\"version\":\">=1.0.0\"}]"))).manifest();
        RepoEntry e = new RepoEntry(indexed, "a.ple", 1, SHA);
        assertTrue(e.matchesPackage(indexed));
        assertFalse(e.matchesPackage(ManifestParser.parse(utf8(manifest("net.ple.a", "1.0.0", ""))).manifest()));
        assertFalse(e.matchesPackage(ManifestParser.parse(utf8(manifest("net.ple.a", "1.0.0+b2",
                ",\"depends\":[{\"id\":\"net.ple.lib\",\"version\":\">=1.0.0\"}]"))).manifest()));
        assertFalse(e.matchesPackage(ManifestParser.parse(utf8(manifest("net.ple.a", "1.0.0",
                ",\"depends\":[{\"id\":\"net.ple.lib\",\"version\":\">=1.0.0\"}],\"android\":{\"minSdk\":16}"))).manifest()));
    }

    @Test
    void indexSignatureVerifiesAndCannotBeConfusedWithPackageSignature() {
        SigningKey key = new SigningKey(new byte[32]);
        SigningKey other = new SigningKey(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
            20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32});
        TrustStore trust = TrustStore.EMPTY.with(key.publicKey(), "repo");
        byte[] content = utf8(index());

        byte[] indexSig = RepoSignature.sign(content, key);
        assertEquals(SignatureStatus.Kind.TRUSTED, RepoSignature.verify(content, indexSig, trust).kind());
        byte[] tampered = content.clone();
        tampered[5] ^= 1;
        assertEquals(SignatureStatus.Kind.INVALID, RepoSignature.verify(tampered, indexSig, trust).kind());
        assertEquals(SignatureStatus.Kind.UNKNOWN_KEY,
                RepoSignature.verify(content, RepoSignature.sign(content, other), trust).kind());
        assertEquals(SignatureStatus.Kind.UNSIGNED, RepoSignature.verify(content, null, trust).kind());

        // A package SIGNATURE over the same bytes must not pass as an index signature, and vice versa.
        byte[] packageSig = SignatureFile.sign(key, content).render();
        assertEquals(SignatureStatus.Kind.INVALID, RepoSignature.verify(content, packageSig, trust).kind());
        assertEquals(SignatureStatus.Kind.INVALID, SignatureVerifier.verify(content, indexSig, trust).kind());
        assertNotNull(SignatureVerifier.verify(content, packageSig, trust));
        assertEquals(SignatureStatus.Kind.TRUSTED, SignatureVerifier.verify(content, packageSig, trust).kind());
    }
}
