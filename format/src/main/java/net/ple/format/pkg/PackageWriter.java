package net.ple.format.pkg;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a deterministic {@code .ple} archive: the same files always produce byte-identical output.
 *
 * <ul>
 *   <li>files in canonical (sorted) order, then {@code CHECKSUMS}, then {@code SIGNATURE} if given;</li>
 *   <li>no directory entries, no extra fields, no comments;</li>
 *   <li>every entry dated 2010-01-01 00:00:00 DOS local time (DOS timestamps carry no time zone);</li>
 *   <li>DEFLATED at maximum level, except already-compressed media ({@code .png .jpg .jpeg .ogg .mp3 .mp4 .webp}),
 *       which are STORED.</li>
 * </ul>
 */
public final class PackageWriter {

    private static final String[] STORED_SUFFIXES = {".png", ".jpg", ".jpeg", ".ogg", ".mp3", ".mp4", ".webp"};

    private final TreeMap<String, byte[]> files = new TreeMap<String, byte[]>();
    private byte[] signature;

    /** Adds a file. {@code CHECKSUMS} is generated; add {@code SIGNATURE} through {@link #signature}. */
    public PackageWriter add(String path, byte[] content) {
        String problem = PathRules.problem(path);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid path '" + path + "': " + problem);
        }
        if (PackageLayout.isReserved(path)) {
            throw new IllegalArgumentException(path + " is generated, not added");
        }
        if (content.length > PackageLayout.maxBytes(path)) {
            throw new IllegalArgumentException(path + " exceeds " + PackageLayout.maxBytes(path) + " bytes");
        }
        if (files.containsKey(path)) {
            throw new IllegalArgumentException("Duplicate path: " + path);
        }
        files.put(path, content.clone());
        return this;
    }

    /** Sets the {@code SIGNATURE} file content (render it with {@code SignatureFile}). */
    public PackageWriter signature(byte[] signatureFile) {
        if (signatureFile.length > PackageLayout.MAX_SIGNATURE_BYTES) {
            throw new IllegalArgumentException("SIGNATURE exceeds " + PackageLayout.MAX_SIGNATURE_BYTES + " bytes");
        }
        this.signature = signatureFile.clone();
        return this;
    }

    /** CHECKSUMS for the files added so far. */
    public Checksums checksums() {
        Map<String, String> sums = new LinkedHashMap<String, String>();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            sums.put(e.getKey(), HashingCopy.sha256Hex(e.getValue()));
        }
        return Checksums.of(sums);
    }

    /**
     * Writes the archive.
     *
     * @throws IllegalStateException if {@code manifest.json} or {@code classes.dex} is missing, paths collide
     *         by case, or the total exceeds the package limit
     */
    public void writeTo(OutputStream out) throws IOException {
        if (!files.containsKey(PackageLayout.MANIFEST) || !files.containsKey(PackageLayout.DEX)) {
            throw new IllegalStateException("A package needs manifest.json and classes.dex");
        }
        long total = 0;
        for (byte[] content : files.values()) {
            total += content.length;
        }
        if (total > PackageLayout.MAX_TOTAL_BYTES) {
            throw new IllegalStateException("Package content exceeds " + PackageLayout.MAX_TOTAL_BYTES + " bytes");
        }
        Checksums checksums;
        try {
            checksums = checksums();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage());
        }

        ZipOutputStream zip = new ZipOutputStream(out);
        zip.setLevel(Deflater.BEST_COMPRESSION);
        long time = fixedDosTime();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            put(zip, e.getKey(), e.getValue(), time);
        }
        put(zip, PackageLayout.CHECKSUMS, checksums.render(), time);
        if (signature != null) {
            put(zip, PackageLayout.SIGNATURE, signature, time);
        }
        zip.finish();
        zip.flush();
    }

    private static void put(ZipOutputStream zip, String path, byte[] content, long time) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        entry.setTime(time);
        if (isStored(path)) {
            CRC32 crc = new CRC32();
            crc.update(content);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(content.length);
            entry.setCompressedSize(content.length);
            entry.setCrc(crc.getValue());
        } else {
            entry.setMethod(ZipEntry.DEFLATED);
        }
        zip.putNextEntry(entry);
        zip.write(content);
        zip.closeEntry();
    }

    private static boolean isStored(String path) {
        String lower = path.toLowerCase(Locale.US);
        for (String suffix : STORED_SUFFIXES) {
            if (lower.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    /** Millis that ZipOutputStream converts to DOS time 2010-01-01 00:00:00 in the current default zone. */
    private static long fixedDosTime() {
        Calendar c = new GregorianCalendar(2010, Calendar.JANUARY, 1, 0, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
}
