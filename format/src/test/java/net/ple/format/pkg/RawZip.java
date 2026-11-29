package net.ple.format.pkg;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Byte-level ZIP builder for tests: every header field can be forged (duplicate names, lying sizes, flags,
 * local/central disagreement, ZIP64 markers, trailing data) to exercise {@link PackageReader}'s defences.
 */
final class RawZip {

    static final class Entry {
        final String name;
        byte[] data;
        int method = 0;
        int flags = 0;
        String localName;
        Long declaredSize;
        Long declaredCompressedSize;
        Integer localMethod;
        Integer localFlags;

        Entry(String name, byte[] data) {
            this.name = name;
            this.data = data;
        }

        Entry deflated() {
            method = 8;
            return this;
        }

        Entry flags(int f) {
            flags = f;
            return this;
        }

        Entry method(int m) {
            method = m;
            return this;
        }

        Entry localName(String n) {
            localName = n;
            return this;
        }

        Entry declaredSize(long size) {
            declaredSize = size;
            return this;
        }

        Entry localFlags(int f) {
            localFlags = f;
            return this;
        }

        Entry localMethod(int m) {
            localMethod = m;
            return this;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private byte[] trailing = new byte[0];
    private boolean zip64Locator;
    private Integer totalEntriesOverride;

    Entry add(String name, byte[] data) {
        Entry e = new Entry(name, data);
        entries.add(e);
        return e;
    }

    Entry add(String name, String text) {
        return add(name, text.getBytes(StandardCharsets.UTF_8));
    }

    RawZip trailing(byte[] bytes) {
        trailing = bytes;
        return this;
    }

    RawZip zip64Locator() {
        zip64Locator = true;
        return this;
    }

    RawZip totalEntries(int n) {
        totalEntriesOverride = n;
        return this;
    }

    byte[] build() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Long> offsets = new ArrayList<>();
        List<byte[]> payloads = new ArrayList<>();
        for (Entry e : entries) {
            byte[] payload = e.method == 8 ? deflate(e.data) : e.data;
            payloads.add(payload);
            offsets.add((long) out.size());
            byte[] localName = (e.localName != null ? e.localName : e.name).getBytes(StandardCharsets.UTF_8);
            u32(out, 0x04034b50);
            u16(out, 20);
            u16(out, e.localFlags != null ? e.localFlags : e.flags);
            u16(out, e.localMethod != null ? e.localMethod : e.method);
            u16(out, 0);
            u16(out, 0x21);
            u32(out, crc(e.data));
            u32(out, e.declaredCompressedSize != null ? e.declaredCompressedSize : payload.length);
            u32(out, e.declaredSize != null ? e.declaredSize : e.data.length);
            u16(out, localName.length);
            u16(out, 0);
            out.writeBytes(localName);
            out.writeBytes(payload);
        }
        long cdOffset = out.size();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            byte[] name = e.name.getBytes(StandardCharsets.UTF_8);
            u32(out, 0x02014b50);
            u16(out, 20);
            u16(out, 20);
            u16(out, e.flags);
            u16(out, e.method);
            u16(out, 0);
            u16(out, 0x21);
            u32(out, crc(e.data));
            u32(out, e.declaredCompressedSize != null ? e.declaredCompressedSize : payloads.get(i).length);
            u32(out, e.declaredSize != null ? e.declaredSize : e.data.length);
            u16(out, name.length);
            u16(out, 0);
            u16(out, 0);
            u16(out, 0);
            u16(out, 0);
            u32(out, 0);
            u32(out, offsets.get(i));
            out.writeBytes(name);
        }
        long cdSize = out.size() - cdOffset;
        if (zip64Locator) {
            u32(out, 0x07064b50);
            u32(out, 0);
            u32(out, 0);
            u32(out, 0);
            u32(out, 1);
            // The locator sits between the central directory and the EOCD, so the CD no longer ends at the EOCD;
            // the reader must report ZIP64 (checked first), not a generic layout error.
        }
        int total = totalEntriesOverride != null ? totalEntriesOverride : entries.size();
        u32(out, 0x06054b50);
        u16(out, 0);
        u16(out, 0);
        u16(out, total);
        u16(out, total);
        u32(out, cdSize);
        u32(out, cdOffset);
        u16(out, 0);
        out.writeBytes(trailing);
        return out.toByteArray();
    }

    Path write(Path dir, String fileName) throws IOException {
        Path p = dir.resolve(fileName);
        Files.write(p, build());
        return p;
    }

    private static byte[] deflate(byte[] data) {
        Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        d.setInput(data);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        while (!d.finished()) {
            int n = d.deflate(buf);
            out.write(buf, 0, n);
        }
        d.end();
        return out.toByteArray();
    }

    private static long crc(byte[] data) {
        CRC32 c = new CRC32();
        c.update(data);
        return c.getValue();
    }

    private static void u16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
    }

    private static void u32(ByteArrayOutputStream out, long v) {
        u16(out, (int) (v & 0xffff));
        u16(out, (int) ((v >>> 16) & 0xffff));
    }
}
