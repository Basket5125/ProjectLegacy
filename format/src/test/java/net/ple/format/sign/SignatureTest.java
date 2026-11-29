package net.ple.format.sign;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.ple.format.FormatException;
import net.ple.format.pkg.PackageContents;
import net.ple.format.pkg.PackageReadResult;
import net.ple.format.pkg.PackageReader;
import net.ple.format.pkg.PackageWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** SIGNATURE format (spec §4), sign/verify flow and tamper detection (spec §5.1 step 5). */
class SignatureTest {

    @TempDir
    Path dir;

    private final SecureRandom random = new SecureRandom();
    private final SigningKey author = SigningKey.generate(random);
    private final TrustStore trust = TrustStore.EMPTY.with(author.publicKey(), "Test repo");

    private static Map<String, byte[]> files() {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("manifest.json", "{\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8));
        files.put("classes.dex", "dex\n035\0body".getBytes(StandardCharsets.ISO_8859_1));
        files.put("assets/a.txt", "asset".getBytes(StandardCharsets.UTF_8));
        return files;
    }

    private Path unsignedPackage() throws Exception {
        PackageWriter w = new PackageWriter();
        for (Map.Entry<String, byte[]> e : files().entrySet()) {
            w.add(e.getKey(), e.getValue());
        }
        Path p = dir.resolve("unsigned.ple");
        try (OutputStream out = Files.newOutputStream(p)) {
            w.writeTo(out);
        }
        return p;
    }

    private Path signedPackage(SigningKey key) throws Exception {
        Path p = dir.resolve("signed-" + key.publicKey().keyId() + ".ple");
        try (OutputStream out = new FileOutputStream(p.toFile())) {
            PackageSigner.sign(unsignedPackage().toFile(), key, out);
        }
        return p;
    }

    private static SignatureStatus status(Path p, TrustStore trust) throws Exception {
        PackageReadResult r = PackageReader.read(p.toFile());
        assertTrue(r.isOk(), r.issues().toString());
        try (PackageContents c = r.contents()) {
            return SignatureVerifier.verify(c, trust);
        }
    }

    @Test
    void signedPackageIsTrusted() throws Exception {
        SignatureStatus s = status(signedPackage(author), trust);
        assertEquals(SignatureStatus.Kind.TRUSTED, s.kind(), s.toString());
        assertEquals(author.publicKey().keyId(), s.keyId());
        assertEquals("Test repo", s.label());
    }

    @Test
    void unsignedAndUnknownKey() throws Exception {
        assertEquals(SignatureStatus.Kind.UNSIGNED, status(unsignedPackage(), trust).kind());
        SigningKey stranger = SigningKey.generate(random);
        SignatureStatus s = status(signedPackage(stranger), trust);
        assertEquals(SignatureStatus.Kind.UNKNOWN_KEY, s.kind());
        assertEquals(stranger.publicKey().keyId(), s.keyId());
    }

    @Test
    void signingIsDeterministic() throws Exception {
        byte[] a = Files.readAllBytes(signedPackage(author));
        byte[] b = Files.readAllBytes(signedPackage(author));
        assertArrayEquals(a, b, "Ed25519 is deterministic and the writer is deterministic");
    }

    @Test
    void resigningReplacesSignature() throws Exception {
        SigningKey other = SigningKey.generate(random);
        Path once = signedPackage(author);
        Path twice = dir.resolve("twice.ple");
        try (OutputStream out = Files.newOutputStream(twice)) {
            PackageSigner.sign(once.toFile(), other, out);
        }
        SignatureStatus s = status(twice, TrustStore.EMPTY.with(other.publicKey(), "other"));
        assertEquals(SignatureStatus.Kind.TRUSTED, s.kind());
    }

    @Test
    void tamperingAnyByteOfAnyFileIsDetected() throws Exception {
        Path signed = signedPackage(author);
        Map<String, byte[]> original = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(signed.toFile())) {
            for (ZipEntry e : java.util.Collections.list(zip.entries())) {
                original.put(e.getName(), zip.getInputStream(e).readAllBytes());
            }
        }
        int cases = 0;
        for (String victim : original.keySet()) {
            byte[] content = original.get(victim);
            for (int i = 0; i < content.length; i += Math.max(1, content.length / 7)) {
                Map<String, byte[]> copy = new LinkedHashMap<>(original);
                byte[] changed = content.clone();
                changed[i] ^= 0x01;
                copy.put(victim, changed);
                Path p = dir.resolve("tampered.ple");
                rezip(copy, p);
                PackageReadResult r = PackageReader.read(p.toFile());
                if (r.isOk()) {
                    try (PackageContents c = r.contents()) {
                        SignatureStatus s = SignatureVerifier.verify(c, trust);
                        assertFalse(s.kind() == SignatureStatus.Kind.TRUSTED,
                                "flip of byte " + i + " in " + victim + " still TRUSTED");
                    }
                }
                cases++;
            }
        }
        assertTrue(cases > 20, "expected many tamper cases, ran " + cases);
    }

    @Test
    void forgedSignatureWithTrustedKeyIdIsInvalid() throws Exception {
        Path signed = signedPackage(author);
        byte[] checksums;
        try (ZipFile zip = new ZipFile(signed.toFile())) {
            checksums = zip.getInputStream(zip.getEntry("CHECKSUMS")).readAllBytes();
        }
        // Signed by someone else but claiming the trusted key id.
        SigningKey forger = SigningKey.generate(random);
        String forged = "ple-signature-v1\nalgorithm: ed25519\nkey-id: " + author.publicKey().keyId() + "\nsignature: "
                + net.ple.format.util.Base64Strict.encode(forger.sign(SignatureFile.message(checksums))) + "\n";
        SignatureStatus s = SignatureVerifier.verify(checksums, forged.getBytes(StandardCharsets.US_ASCII), trust);
        assertEquals(SignatureStatus.Kind.INVALID, s.kind());
        assertEquals("signature-invalid", s.code());
    }

    @Test
    void signatureIsDomainSeparated() {
        byte[] checksums = "x".getBytes(StandardCharsets.US_ASCII);
        byte[] rawSig = author.sign(checksums); // signature over CHECKSUMS without the domain prefix
        String sig = "ple-signature-v1\nalgorithm: ed25519\nkey-id: " + author.publicKey().keyId() + "\nsignature: "
                + net.ple.format.util.Base64Strict.encode(rawSig) + "\n";
        assertEquals(SignatureStatus.Kind.INVALID,
                SignatureVerifier.verify(checksums, sig.getBytes(StandardCharsets.US_ASCII), trust).kind());
    }

    @Test
    void signatureFileRoundTrip() throws Exception {
        byte[] checksums = "abc".getBytes(StandardCharsets.US_ASCII);
        SignatureFile f = SignatureFile.sign(author, checksums);
        SignatureFile parsed = SignatureFile.parse(f.render());
        assertEquals(author.publicKey().keyId(), parsed.keyId());
        assertTrue(parsed.verify(author.publicKey(), checksums));
        assertEquals(4, new String(f.render(), StandardCharsets.US_ASCII).split("\n").length);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "ple-signature-v1\n",
        "ple-signature-v2\nalgorithm: ed25519\nkey-id: 0011223344556677\nsignature: SIG\n",
        "ple-signature-v1\nalgorithm: ed25519\nkey-id: 0011223344556677\nsignature: SIG",
        "ple-signature-v1\r\nalgorithm: ed25519\r\nkey-id: 0011223344556677\r\nsignature: SIG\r\n",
        "ple-signature-v1\nalgorithm: ed25519\nkey-id: 00112233445566\nsignature: SIG\n",
        "ple-signature-v1\nalgorithm: ed25519\nkey-id: 00112233445566AA\nsignature: SIG\n",
        "ple-signature-v1\nalgorithm: ed25519\nkey-id: 0011223344556677\nsignature: AAAA\n",
        "ple-signature-v1\nalgorithm: ed25519\nkey-id: 0011223344556677\nsignature: SIG\nextra: 1\n",
        "ple-signature-v1\nkey-id: 0011223344556677\nalgorithm: ed25519\nsignature: SIG\n",
        "ple-signature-v1\nalgorithm:ed25519\nkey-id: 0011223344556677\nsignature: SIG\n",
    })
    void rejectsMalformedSignatureFiles(String template) {
        String sig = net.ple.format.util.Base64Strict.encode(new byte[64]);
        String text = template.replace("SIG", sig);
        FormatException e = assertThrows(FormatException.class,
                () -> SignatureFile.parse(text.getBytes(StandardCharsets.US_ASCII)));
        assertEquals("signature-malformed", e.code(), text);
    }

    @Test
    void rejectsUnknownAlgorithm() {
        String text = "ple-signature-v1\nalgorithm: rsa\nkey-id: 0011223344556677\nsignature: AAAA\n";
        FormatException e = assertThrows(FormatException.class,
                () -> SignatureFile.parse(text.getBytes(StandardCharsets.US_ASCII)));
        assertEquals("signature-unknown-algorithm", e.code());
        SignatureStatus s = SignatureVerifier.verify(new byte[0], text.getBytes(StandardCharsets.US_ASCII), trust);
        assertEquals(SignatureStatus.Kind.INVALID, s.kind());
    }

    @Test
    void signerRefusesBrokenInput() throws Exception {
        Path bad = dir.resolve("bad.ple");
        Files.writeString(bad, "not a zip at all but long enough to look at");
        FormatException e = assertThrows(FormatException.class,
                () -> PackageSigner.sign(bad.toFile(), author, new ByteArrayOutputStream()));
        assertEquals("zip-malformed", e.code());
    }

    @Test
    void trustStoreRefusesKeyIdCollisionAndSupportsRemoval() {
        TrustStore t = TrustStore.EMPTY.with(author.publicKey(), "a").with(author.publicKey(), "renamed");
        assertEquals("renamed", t.label(author.publicKey().keyId()));
        assertEquals(1, t.size());
        assertEquals(0, t.without(author.publicKey().keyId()).size());
    }

    private static void rezip(Map<String, byte[]> files, Path target) throws Exception {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
    }
}
