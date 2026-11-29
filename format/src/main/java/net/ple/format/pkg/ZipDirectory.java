package net.ple.format.pkg;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.FormatException;

/**
 * Minimal, strict reader of a ZIP central directory (PKWARE APPNOTE 6.3), used to vet a package before
 * {@link java.util.zip.ZipFile} touches it.
 *
 * <p>Why not rely on {@code ZipFile} alone: implementations differ in how they treat duplicate names (Android's
 * Harmony-based {@code ZipFile} keeps one silently), trailing garbage and ZIP64 — the root of the
 * "Android master key" class of bugs where two parsers see different files. Here every record is checked:
 * single disk, no ZIP64, central directory immediately followed by the EOCD record, EOCD at the very end of
 * the file, each local header consistent with its central record.
 */
final class ZipDirectory {

    private static final int EOCD_SIG = 0x06054b50;
    private static final int ZIP64_LOCATOR_SIG = 0x07064b50;
    private static final int CEN_SIG = 0x02014b50;
    private static final int LOC_SIG = 0x04034b50;
    private static final int EOCD_LEN = 22;
    private static final int CEN_LEN = 46;
    private static final int LOC_LEN = 30;
    private static final int MAX_COMMENT = 0xffff;
    private static final int MAX_CENTRAL_DIRECTORY_BYTES = 8 * 1024 * 1024;

    private static final int FLAG_ENCRYPTED = 1;
    private static final int FLAG_STRONG_ENCRYPTION = 1 << 6;
    private static final int FLAG_DATA_DESCRIPTOR = 1 << 3;
    /**
     * General-purpose flag bits we accept: 1-2 (deflate level hints), 3 (data descriptor), 11 (UTF-8 names).
     * Anything else (encryption, patched data, reserved bits) is rejected so that no two ZIP parsers can disagree
     * about how to read an entry.
     */
    private static final int ALLOWED_FLAGS = (1 << 1) | (1 << 2) | FLAG_DATA_DESCRIPTOR | (1 << 11);
    static final int METHOD_STORED = 0;
    static final int METHOD_DEFLATED = 8;

    /** One central directory record. */
    static final class Entry {
        final byte[] rawName;
        final String name;
        final int flags;
        final int method;
        final long compressedSize;
        final long size;
        final long localHeaderOffset;

        Entry(byte[] rawName, String name, int flags, int method, long compressedSize, long size,
                long localHeaderOffset) {
            this.rawName = rawName;
            this.name = name;
            this.flags = flags;
            this.method = method;
            this.compressedSize = compressedSize;
            this.size = size;
            this.localHeaderOffset = localHeaderOffset;
        }

        /** True if every name byte is printable ASCII (spec §1.2 allows nothing else). */
        boolean hasAsciiName() {
            for (byte b : rawName) {
                if (b < 0x20 || b == 0x7f) { // negative bytes are >= 0x80
                    return false;
                }
            }
            return true;
        }

        boolean isDirectory() {
            return name.endsWith("/");
        }

        boolean isEncrypted() {
            return (flags & (FLAG_ENCRYPTED | FLAG_STRONG_ENCRYPTION)) != 0;
        }
    }

    private ZipDirectory() {
    }

    /**
     * Reads and checks the whole central directory and every local header.
     *
     * @throws FormatException codes {@code zip-malformed}, {@code zip64-unsupported}, {@code zip-multi-disk},
     *         {@code too-many-entries}
     */
    static List<Entry> read(RandomAccessFile file) throws IOException, FormatException {
        long length = file.length();
        if (length < EOCD_LEN) {
            throw malformed("file too short to be a ZIP archive");
        }
        long eocd = findEocd(file, length);
        byte[] e = readFully(file, eocd, EOCD_LEN);
        int diskNumber = u16(e, 4);
        int cdDisk = u16(e, 6);
        int entriesOnDisk = u16(e, 8);
        int totalEntries = u16(e, 10);
        long cdSize = u32(e, 12);
        long cdOffset = u32(e, 16);

        if (eocd >= 20 && u32(readFully(file, eocd - 20, 4), 0) == ZIP64_LOCATOR_SIG) {
            throw new FormatException("", "zip64-unsupported", "ZIP64 archives are not supported");
        }
        if (totalEntries == 0xffff || cdSize == 0xffffffffL || cdOffset == 0xffffffffL) {
            throw new FormatException("", "zip64-unsupported", "ZIP64 archives are not supported");
        }
        if (diskNumber != 0 || cdDisk != 0 || entriesOnDisk != totalEntries) {
            throw new FormatException("", "zip-multi-disk", "multi-disk (spanned) archives are not supported");
        }
        if (totalEntries > PackageLayout.MAX_ENTRIES) {
            throw new FormatException("", "too-many-entries",
                    totalEntries + " entries, limit is " + PackageLayout.MAX_ENTRIES);
        }
        if (cdOffset + cdSize != eocd) {
            throw malformed("central directory does not end where the end-of-central-directory record starts");
        }
        if (cdSize > MAX_CENTRAL_DIRECTORY_BYTES) {
            throw malformed("central directory larger than " + MAX_CENTRAL_DIRECTORY_BYTES + " bytes");
        }

        byte[] cd = readFully(file, cdOffset, (int) cdSize);
        List<Entry> entries = new ArrayList<Entry>(totalEntries);
        int p = 0;
        for (int i = 0; i < totalEntries; i++) {
            if (p + CEN_LEN > cd.length || u32(cd, p) != CEN_SIG) {
                throw malformed("bad central directory record #" + i);
            }
            int flags = u16(cd, p + 8);
            int method = u16(cd, p + 10);
            long crc = u32(cd, p + 16);
            long compressed = u32(cd, p + 20);
            long size = u32(cd, p + 24);
            int nameLen = u16(cd, p + 28);
            int extraLen = u16(cd, p + 30);
            int commentLen = u16(cd, p + 32);
            int disk = u16(cd, p + 34);
            long localOffset = u32(cd, p + 42);
            int recordLen = CEN_LEN + nameLen + extraLen + commentLen;
            if (p + recordLen > cd.length) {
                throw malformed("central directory record #" + i + " overruns the directory");
            }
            if (disk != 0) {
                throw new FormatException("", "zip-multi-disk", "entry #" + i + " is on another disk");
            }
            if (compressed == 0xffffffffL || size == 0xffffffffL || localOffset == 0xffffffffL) {
                throw new FormatException("", "zip64-unsupported", "entry #" + i + " uses ZIP64 sizes");
            }
            byte[] rawName = new byte[nameLen];
            System.arraycopy(cd, p + CEN_LEN, rawName, 0, nameLen);
            Entry entry = new Entry(rawName, asciiOrEscaped(rawName), flags, method, compressed, size, localOffset);
            if ((flags & ~ALLOWED_FLAGS) != 0 && !entry.isEncrypted()) {
                throw new FormatException(entry.name, "unsupported-zip-flags", "general purpose flags 0x"
                        + Integer.toHexString(flags) + " contain unsupported bits");
            }
            checkLocalHeader(file, entry, crc, cdOffset);
            entries.add(entry);
            p += recordLen;
        }
        if (p != cd.length) {
            throw malformed("central directory has " + (cd.length - p) + " unexpected trailing bytes");
        }
        return Collections.unmodifiableList(entries);
    }

    /**
     * Finds the EOCD record whose comment ends exactly at the end of the file. Any other layout (trailing data,
     * fake EOCD inside the comment) is rejected because different parsers pick different records.
     */
    private static long findEocd(RandomAccessFile file, long length) throws IOException, FormatException {
        int window = (int) Math.min(length, EOCD_LEN + MAX_COMMENT);
        long base = length - window;
        byte[] tail = readFully(file, base, window);
        for (int i = window - EOCD_LEN; i >= 0; i--) {
            if (u32(tail, i) == EOCD_SIG) {
                int commentLen = u16(tail, i + 20);
                if (i + EOCD_LEN + commentLen == window) {
                    return base + i;
                }
            }
        }
        throw malformed("end-of-central-directory record not found at the end of the file");
    }

    private static void checkLocalHeader(RandomAccessFile file, Entry entry, long cdCrc, long cdOffset)
            throws IOException, FormatException {
        if (entry.localHeaderOffset + LOC_LEN > cdOffset) {
            throw malformed("local header of '" + entry.name + "' points past the file data");
        }
        byte[] h = readFully(file, entry.localHeaderOffset, LOC_LEN);
        if (u32(h, 0) != LOC_SIG) {
            throw malformed("missing local header for '" + entry.name + "'");
        }
        int flags = u16(h, 6);
        int method = u16(h, 8);
        long crc = u32(h, 14);
        long compressed = u32(h, 18);
        long size = u32(h, 22);
        int nameLen = u16(h, 26);
        int extraLen = u16(h, 28);
        if (method != entry.method || (flags & (FLAG_ENCRYPTED | FLAG_STRONG_ENCRYPTION))
                != (entry.flags & (FLAG_ENCRYPTED | FLAG_STRONG_ENCRYPTION))) {
            throw new FormatException(entry.name, "local-header-mismatch",
                    "local header disagrees with central directory (method/encryption)");
        }
        if (flags != entry.flags) {
            throw new FormatException(entry.name, "local-header-mismatch",
                    "general purpose flags in local header differ from central directory");
        }
        if ((flags & FLAG_DATA_DESCRIPTOR) == 0
                && (crc != cdCrc || compressed != entry.compressedSize || size != entry.size)) {
            throw new FormatException(entry.name, "local-header-mismatch",
                    "CRC or sizes in local header differ from central directory");
        }
        long dataEnd = entry.localHeaderOffset + LOC_LEN + nameLen + extraLen + entry.compressedSize;
        if (dataEnd > cdOffset) {
            throw malformed("data of '" + entry.name + "' overlaps the central directory");
        }
        byte[] localName = readFully(file, entry.localHeaderOffset + LOC_LEN, nameLen);
        if (!java.util.Arrays.equals(localName, entry.rawName)) {
            throw new FormatException(entry.name, "local-header-mismatch",
                    "file name in local header differs from central directory");
        }
    }

    /** Names are ASCII by spec §1.2; anything else is escaped so the path check reports it readably. */
    private static String asciiOrEscaped(byte[] raw) {
        StringBuilder sb = new StringBuilder(raw.length);
        for (byte b : raw) {
            int c = b & 0xff;
            if (c >= 0x20 && c < 0x7f) {
                sb.append((char) c);
            } else {
                sb.append("\\x").append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 15, 16));
            }
        }
        return sb.toString();
    }

    private static byte[] readFully(RandomAccessFile file, long offset, int length) throws IOException {
        byte[] buf = new byte[length];
        file.seek(offset);
        file.readFully(buf);
        return buf;
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int off) {
        return ((long) u16(b, off)) | ((long) u16(b, off + 2) << 16);
    }

    private static FormatException malformed(String message) {
        return new FormatException("", "zip-malformed", message);
    }
}
