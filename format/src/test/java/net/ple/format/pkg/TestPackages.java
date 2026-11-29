package net.ple.format.pkg;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Fixtures shared by package tests; CHECKSUMS is computed independently of {@link Checksums}. */
final class TestPackages {

    static final byte[] DEX = "dex\n035\0rest-of-a-fake-dex".getBytes(StandardCharsets.ISO_8859_1);
    static final byte[] MANIFEST = "{\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8);

    private TestPackages() {
    }

    /** manifest.json, classes.dex and one asset. */
    static Map<String, byte[]> minimalFiles() {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("manifest.json", MANIFEST);
        files.put("classes.dex", DEX);
        files.put("assets/readme.txt", "hello".getBytes(StandardCharsets.UTF_8));
        return files;
    }

    static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    static String checksums(Map<String, byte[]> files) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, byte[]> e : new TreeMap<>(files).entrySet()) {
            sb.append(sha256(e.getValue())).append("  ").append(e.getKey()).append('\n');
        }
        return sb.toString();
    }

    /** A RawZip with the given files plus a correct CHECKSUMS. */
    static RawZip rawPackage(Map<String, byte[]> files) throws Exception {
        RawZip zip = new RawZip();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            zip.add(e.getKey(), e.getValue());
        }
        zip.add("CHECKSUMS", checksums(files));
        return zip;
    }
}
