package net.ple.format.pkg;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import net.ple.format.FormatException;
import net.ple.format.Issue;

/**
 * Opens a {@code .ple} file and performs format spec §5.1 steps 1, 2 and 4: ZIP safety rules (§1.1), path
 * rules (§1.2), canonical CHECKSUMS and file set (§3), SHA-256 of every file on the bytes actually read, and
 * the DEX header. Manifest validation (step 3) and signature verification (step 5) are separate.
 *
 * <p>Issue codes are listed in spec §5.3. All non-fatal problems of one stage are collected before stopping.
 */
public final class PackageReader {

    private PackageReader() {
    }

    /** Reads and verifies {@code file}; never throws for malformed content — see {@link PackageReadResult#issues()}. */
    public static PackageReadResult read(File file) throws IOException {
        List<Issue> issues = new ArrayList<Issue>();
        Map<String, ZipDirectory.Entry> files = scanDirectory(file, issues);
        if (files == null || hasErrors(issues)) {
            return new PackageReadResult(null, issues);
        }

        ZipFile zip;
        try {
            zip = new ZipFile(file);
        } catch (ZipException e) {
            issues.add(Issue.error("", "zip-malformed", "cannot open archive: " + e.getMessage()));
            return new PackageReadResult(null, issues);
        }
        boolean keepOpen = false;
        try {
            PackageContents contents = verifyContents(zip, files, issues);
            keepOpen = contents != null;
            return new PackageReadResult(contents, issues);
        } finally {
            if (!keepOpen) {
                zip.close();
            }
        }
    }

    /** Stage 1: central directory, duplicates, paths, encryption, methods, declared sizes. */
    private static Map<String, ZipDirectory.Entry> scanDirectory(File file, List<Issue> issues) throws IOException {
        List<ZipDirectory.Entry> entries;
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            entries = ZipDirectory.read(raf);
        } catch (FormatException e) {
            issues.add(e.issue());
            return null;
        } catch (java.io.EOFException e) {
            issues.add(Issue.error("", "zip-malformed", "truncated archive"));
            return null;
        } finally {
            raf.close();
        }

        Map<String, ZipDirectory.Entry> files = new LinkedHashMap<String, ZipDirectory.Entry>();
        Set<String> seen = new HashSet<String>();
        long declaredTotal = 0;
        for (ZipDirectory.Entry e : entries) {
            if (!seen.add(e.name)) {
                issues.add(Issue.error(e.name, "duplicate-entry", "the archive contains this name more than once"));
                continue;
            }
            if (!e.hasAsciiName()) {
                issues.add(Issue.error(e.name, "invalid-path", "non-ASCII or control byte in file name"));
                continue;
            }
            if (e.isEncrypted()) {
                issues.add(Issue.error(e.name, "encrypted-entry", "encrypted entries are not allowed"));
            }
            if (e.method != ZipDirectory.METHOD_STORED && e.method != ZipDirectory.METHOD_DEFLATED) {
                issues.add(Issue.error(e.name, "unsupported-compression",
                        "compression method " + e.method + " (only STORED and DEFLATED are allowed)"));
            }
            if (e.isDirectory()) {
                String dir = e.name.substring(0, e.name.length() - 1);
                String problem = PathRules.problem(dir);
                if (problem != null) {
                    issues.add(Issue.error(e.name, "invalid-path", problem));
                } else if (e.size != 0) {
                    issues.add(Issue.error(e.name, "zip-malformed", "directory entry with content"));
                }
                continue;
            }
            String problem = PathRules.problem(e.name);
            if (problem != null) {
                issues.add(Issue.error(e.name, "invalid-path", problem));
                continue;
            }
            if (e.size > PackageLayout.maxBytes(e.name)) {
                issues.add(Issue.error(e.name, "entry-too-large",
                        "declared size " + e.size + " exceeds " + PackageLayout.maxBytes(e.name) + " bytes"));
            }
            declaredTotal += e.size;
            files.put(e.name, e);
        }
        if (declaredTotal > PackageLayout.MAX_TOTAL_BYTES) {
            issues.add(Issue.error("", "package-too-large",
                    "declared total size " + declaredTotal + " exceeds " + PackageLayout.MAX_TOTAL_BYTES + " bytes"));
        }
        String[] collision = PathRules.caseCollision(files.keySet());
        if (collision != null) {
            issues.add(Issue.error(collision[1], "case-collision", "differs only in case from " + collision[0]));
        }
        return files;
    }

    /** Stages 2 and 4: CHECKSUMS, file set, hashes on actual bytes, DEX header. */
    private static PackageContents verifyContents(ZipFile zip, Map<String, ZipDirectory.Entry> files,
            List<Issue> issues) throws IOException {
        if (!files.containsKey(PackageLayout.CHECKSUMS)) {
            issues.add(Issue.error(PackageLayout.CHECKSUMS, "missing-checksums", "the package has no CHECKSUMS file"));
            return null;
        }
        byte[] checksumsBytes = readSmall(zip, files.get(PackageLayout.CHECKSUMS), issues);
        if (checksumsBytes == null) {
            return null;
        }
        Checksums checksums;
        try {
            checksums = Checksums.parse(checksumsBytes);
        } catch (FormatException e) {
            issues.add(e.issue());
            return null;
        }

        for (String name : files.keySet()) {
            if (!PackageLayout.isReserved(name) && !checksums.contains(name)) {
                issues.add(Issue.error(name, "unlisted-file", "file is not listed in CHECKSUMS"));
            }
        }
        for (String path : checksums.paths()) {
            if (!files.containsKey(path)) {
                issues.add(Issue.error(path, "missing-file", "listed in CHECKSUMS but absent from the archive"));
            }
        }
        if (!checksums.contains(PackageLayout.MANIFEST)) {
            issues.add(Issue.error(PackageLayout.MANIFEST, "missing-manifest", "the package has no manifest.json"));
        }
        if (!checksums.contains(PackageLayout.DEX)) {
            issues.add(Issue.error(PackageLayout.DEX, "missing-dex", "the package has no classes.dex"));
        }
        if (hasErrors(issues)) {
            return null;
        }

        Map<String, byte[]> kept = new HashMap<String, byte[]>();
        long total = 0;
        for (String path : checksums.paths()) {
            ZipDirectory.Entry entry = files.get(path);
            long limit = Math.min(PackageLayout.maxBytes(path), PackageLayout.MAX_TOTAL_BYTES - total);
            boolean keep = PackageLayout.MANIFEST.equals(path);
            ByteArrayOutputStream buffer = keep ? new ByteArrayOutputStream((int) Math.min(entry.size, limit)) : null;
            byte[] prefix = PackageLayout.DEX.equals(path) ? new byte[PackageLayout.dexMagicLength()] : null;
            HashingCopy copy;
            InputStream in = null;
            try {
                in = zip.getInputStream(zip.getEntry(path));
                copy = HashingCopy.copy(in, buffer, limit, prefix);
            } catch (ZipException e) {
                issues.add(Issue.error(path, "zip-malformed", "cannot decompress: " + e.getMessage()));
                return null;
            } finally {
                if (in != null) {
                    in.close();
                }
            }
            if (copy.exceeded) {
                boolean fileLimit = limit == PackageLayout.maxBytes(path);
                issues.add(fileLimit
                        ? Issue.error(path, "entry-too-large", "larger than " + limit + " bytes")
                        : Issue.error(path, "package-too-large",
                                "package content exceeds " + PackageLayout.MAX_TOTAL_BYTES + " bytes"));
                return null;
            }
            total += copy.bytes;
            if (copy.bytes != entry.size) {
                issues.add(Issue.error(path, "entry-size-mismatch",
                        "read " + copy.bytes + " bytes, central directory declares " + entry.size));
                continue;
            }
            if (!copy.sha256Hex.equals(checksums.sha256(path))) {
                issues.add(Issue.error(path, "checksum-mismatch", "SHA-256 differs from CHECKSUMS"));
                continue;
            }
            if (prefix != null && !PackageLayout.isDex035(prefix, (int) Math.min(copy.bytes, prefix.length))) {
                issues.add(Issue.error(path, "invalid-dex-header",
                        "classes.dex must start with \"dex\\n035\\0\" (Dalvik on API 9-13 loads no other version)"));
            }
            if (keep) {
                kept.put(path, buffer.toByteArray());
            }
        }

        byte[] signature = null;
        if (files.containsKey(PackageLayout.SIGNATURE)) {
            signature = readSmall(zip, files.get(PackageLayout.SIGNATURE), issues);
        }
        if (hasErrors(issues)) {
            return null;
        }
        return new PackageContents(zip, checksums, checksumsBytes, kept.get(PackageLayout.MANIFEST), signature);
    }

    /** Reads a small special file fully, enforcing its limit and declared size. */
    private static byte[] readSmall(ZipFile zip, ZipDirectory.Entry entry, List<Issue> issues) throws IOException {
        long limit = PackageLayout.maxBytes(entry.name);
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(entry.size, limit));
        InputStream in = null;
        HashingCopy copy;
        try {
            ZipEntry ze = zip.getEntry(entry.name);
            in = zip.getInputStream(ze);
            copy = HashingCopy.copy(in, out, limit, null);
        } catch (ZipException e) {
            issues.add(Issue.error(entry.name, "zip-malformed", "cannot decompress: " + e.getMessage()));
            return null;
        } finally {
            if (in != null) {
                in.close();
            }
        }
        if (copy.exceeded) {
            issues.add(Issue.error(entry.name, "entry-too-large", "larger than " + limit + " bytes"));
            return null;
        }
        if (copy.bytes != entry.size) {
            issues.add(Issue.error(entry.name, "entry-size-mismatch",
                    "read " + copy.bytes + " bytes, central directory declares " + entry.size));
            return null;
        }
        return out.toByteArray();
    }

    private static boolean hasErrors(List<Issue> issues) {
        for (Issue i : issues) {
            if (i.isError()) {
                return true;
            }
        }
        return false;
    }
}
