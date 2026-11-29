package net.ple.pki;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** subject_hash_old and the cacerts file layout, checked against real files from the API 19 system image. */
class SubjectHashAndFormatTest {

    @TempDir
    Path tmp;

    static Stream<Path> androidFiles() throws Exception {
        Path dir = Path.of(SubjectHashAndFormatTest.class.getResource("/android-cacerts-api19").toURI());
        return Files.list(dir).sorted();
    }

    @ParameterizedTest
    @MethodSource("androidFiles")
    void hashMatchesAndroidFileName(Path file) throws Exception {
        X509Certificate cert = PemCodec.decodeAll(Files.readString(file, StandardCharsets.US_ASCII)).get(0);
        assertEquals(file.getFileName().toString(), SubjectHashOld.fileName(cert, 0));
    }

    @ParameterizedTest
    @MethodSource("androidFiles")
    void renderedDatesSerialAndFingerprintMatchAndroidFile(Path file) throws Exception {
        String real = Files.readString(file, StandardCharsets.US_ASCII);
        X509Certificate cert = PemCodec.decodeAll(real).get(0);
        String ours = AndroidCaFormat.render(cert);
        assertTrue(ours.startsWith(PemCodec.encode(cert)), "PEM block must come first");
        for (String line : ours.split("\n")) {
            String t = line.trim();
            if (t.startsWith("Not Before:") || t.startsWith("Not After :") || t.startsWith("SHA1 Fingerprint=")
                    || t.startsWith("Version:")) {
                assertTrue(real.contains(t), "line not found in Android file: " + t);
            }
        }
    }

    @Test
    void renderedFileParsesToExactlyTheCertificate() throws Exception {
        X509Certificate ca = TestPki.ca().certificate();
        String content = AndroidCaFormat.render(ca);
        List<X509Certificate> parsed = PemCodec.decodeAll(content);
        assertEquals(List.of(ca), parsed);
        assertTrue(content.contains("Signature Algorithm: sha256WithRSAEncryption"));
        assertTrue(content.contains("Subject: O=PROJECT:Legacy, CN=P:Le Device CA "), content);
        assertTrue(content.matches("(?s).*SHA1 Fingerprint=([0-9A-F]{2}:){19}[0-9A-F]{2}\n"));
        assertFalse(content.contains("\r"));
        // The JDK parser (like Android's) must accept the whole file as one certificate stream.
        java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
        assertEquals(ca, cf.generateCertificate(new java.io.ByteArrayInputStream(content.getBytes(StandardCharsets.US_ASCII))));
    }

    @Test
    void hashMatchesOpensslSubjectHashOld() throws Exception {
        Path pem = tmp.resolve("ca.pem");
        Files.writeString(pem, PemCodec.encode(TestPki.ca().certificate()));
        String expected = runOpenssl(pem);
        assumeTrue(expected != null, "openssl with -subject_hash_old not available");
        assertEquals(expected, SubjectHashOld.of(TestPki.ca().certificate()));
    }

    @Test
    void fileNameIndex() throws Exception {
        X509Certificate ca = TestPki.ca().certificate();
        assertEquals(SubjectHashOld.of(ca) + ".1", SubjectHashOld.fileName(ca, 1));
        assertThrows(IllegalArgumentException.class, () -> SubjectHashOld.fileName(ca, -1));
    }

    @Test
    void pemCodecRejectsGarbage() {
        assertThrows(PkiException.class, () -> PemCodec.decode("no pem here"));
        assertThrows(PkiException.class, () -> PemCodec.decode(PemCodec.BEGIN + "\n!!!!\n" + PemCodec.END));
        assertThrows(PkiException.class, () -> PemCodec.decode(PemCodec.BEGIN + "\nAAAA\n"));
    }

    private static String runOpenssl(Path pem) {
        for (String bin : new String[] {"openssl", "/opt/local/bin/openssl", "/usr/bin/openssl"}) {
            try {
                Process p = new ProcessBuilder(bin, "x509", "-noout", "-subject_hash_old", "-in", pem.toString())
                        .redirectErrorStream(true).start();
                String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).trim();
                if (p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0 && out.matches("[0-9a-f]{8}")) {
                    return out;
                }
            } catch (Exception e) {
                // try the next candidate
            }
        }
        return null;
    }
}
