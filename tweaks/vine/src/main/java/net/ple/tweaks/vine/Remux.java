package net.ple.tweaks.vine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/**
 * YouTube gives a Short as two files in pieces (fragmented MP4), one with the picture and one with the sound. Old
 * Android plays neither well, so this puts both into one plain MP4. Nothing is encoded again.
 */
final class Remux {
    private static final int VIDEO = 0;
    private static final int AUDIO = 1;

    private static final class Ints {
        int[] v = new int[1024];
        int n;

        void add(int x) {
            if (n == v.length) {
                v = java.util.Arrays.copyOf(v, 2 * n);
            }
            v[n++] = x;
        }
    }

    /** Samples of one fragment that lie next to each other. */
    private static final class Chunk {
        Track track;
        long from;
        long bytes;
        int samples;
        double at;
        long to;
    }

    private static final class Track {
        RandomAccessFile f;
        byte[] moov;
        long scale;
        long length;
        final Ints sizes = new Ints();
        final Ints times = new Ints();
        final Ints shifts = new Ints();
        final Ints keys = new Ints();
        final List<Chunk> chunks = new ArrayList<Chunk>();
    }

    private Remux() {
    }

    static void join(File video, File audio, File out) throws IOException {
        RandomAccessFile v = new RandomAccessFile(video, "r");
        try {
            RandomAccessFile a = new RandomAccessFile(audio, "r");
            try {
                OutputStream o = new java.io.BufferedOutputStream(new FileOutputStream(out), 65536);
                try {
                    write(new Track[] {read(v), read(a)}, o);
                } finally {
                    o.close();
                }
            } finally {
                a.close();
            }
        } finally {
            v.close();
        }
    }

    private static Track read(RandomAccessFile f) throws IOException {
        Track t = new Track();
        t.f = f;
        byte[] head = new byte[16];
        int[] usual = new int[3];
        for (long at = 0; at + 8 <= f.length();) {
            f.seek(at);
            f.readFully(head, 0, 8);
            long size = u32(head, 0);
            String type = type(head, 0);
            if (size == 1) {
                f.readFully(head, 8, 8);
                size = u32(head, 8) << 32 | u32(head, 12);
            }
            if (size < 8 || at + size > f.length()) {
                throw new IOException("a broken video file");
            }
            if (("moov".equals(type) || "moof".equals(type)) && size < 4000000) {
                byte[] b = new byte[(int) size];
                f.seek(at);
                f.readFully(b);
                if ("moov".equals(type)) {
                    t.moov = b;
                    int mdhd = need(b, "trak", "mdia", "mdhd");
                    t.scale = u32(b, mdhd + (b[mdhd + 8] == 1 ? 28 : 20));
                    int trex = find(b, "mvex", "trex");
                    for (int i = 0; trex >= 0 && i < 3; i++) {
                        usual[i] = (int) u32(b, trex + 20 + 4 * i);
                    }
                } else {
                    fragment(t, b, at, usual);
                }
            }
            at += size;
        }
        if (t.moov == null || t.scale == 0 || t.sizes.n == 0) {
            throw new IOException("a video file without a video");
        }
        return t;
    }

    private static void fragment(Track t, byte[] b, long moof, int[] usual) throws IOException {
        int traf = need(b, "traf");
        int tfhd = need(b, "traf", "tfhd");
        int flags = (int) u32(b, tfhd + 8) & 0xffffff;
        int p = tfhd + 16;
        long base = moof;
        if ((flags & 1) != 0) {
            base = u32(b, p) << 32 | u32(b, p + 4);
            p += 8;
        }
        p += (flags & 2) != 0 ? 4 : 0;
        int[] now = usual.clone();
        for (int i = 0; i < 3; i++) {
            if ((flags & 8 << i) != 0) {
                now[i] = (int) u32(b, p);
                p += 4;
            }
        }
        long next = -1;
        int end = traf + (int) u32(b, traf);
        for (int at = traf + 8; at + 8 <= end; at += (int) Math.max(8, u32(b, at))) {
            if (!"trun".equals(type(b, at))) {
                continue;
            }
            int f = (int) u32(b, at + 8) & 0xffffff;
            int count = (int) u32(b, at + 12);
            int q = at + 16;
            Chunk c = new Chunk();
            c.track = t;
            c.samples = count;
            c.from = next;
            c.at = (double) t.length / t.scale;
            if ((f & 1) != 0) {
                c.from = base + (int) u32(b, q);
                q += 4;
            }
            int first = now[2];
            if ((f & 4) != 0) {
                first = (int) u32(b, q);
                q += 4;
            }
            if (c.from < 0) {
                throw new IOException("a fragment without a place");
            }
            for (int i = 0; i < count; i++) {
                int time = now[0];
                int size = now[1];
                int flag = i == 0 ? first : now[2];
                int shift = 0;
                if ((f & 0x100) != 0) {
                    time = (int) u32(b, q);
                    q += 4;
                }
                if ((f & 0x200) != 0) {
                    size = (int) u32(b, q);
                    q += 4;
                }
                if ((f & 0x400) != 0) {
                    flag = (int) u32(b, q);
                    q += 4;
                }
                if ((f & 0x800) != 0) {
                    shift = (int) u32(b, q);
                    q += 4;
                }
                t.times.add(time);
                t.sizes.add(size);
                t.shifts.add(shift);
                if ((flag & 0x10000) == 0) {
                    t.keys.add(t.sizes.n);
                }
                t.length += time;
                c.bytes += size;
            }
            next = c.from + c.bytes;
            t.chunks.add(c);
        }
    }

    private static void write(Track[] tracks, OutputStream out) throws IOException {
        List<Chunk> all = new ArrayList<Chunk>();
        int a = 0;
        for (Chunk v : tracks[VIDEO].chunks) {
            List<Chunk> sound = tracks[AUDIO].chunks;
            while (a < sound.size() && sound.get(a).at < v.at) {
                all.add(sound.get(a++));
            }
            all.add(v);
        }
        all.addAll(tracks[AUDIO].chunks.subList(a, tracks[AUDIO].chunks.size()));
        byte[] ftyp = box("ftyp", ascii("mp42"), int32(0), ascii("mp42isomavc1"));
        // The places of the samples depend on the length of the list that names them, which does not depend on them.
        int head = ftyp.length + moov(tracks).length + 8;
        long at = head;
        for (Chunk c : all) {
            c.to = at;
            at += c.bytes;
        }
        out.write(ftyp);
        out.write(moov(tracks));
        out.write(int32((int) (at - head + 8)));
        out.write(ascii("mdat"));
        byte[] b = new byte[65536];
        for (Chunk c : all) {
            c.track.f.seek(c.from);
            for (long left = c.bytes; left > 0;) {
                int n = (int) Math.min(left, b.length);
                c.track.f.readFully(b, 0, n);
                out.write(b, 0, n);
                left -= n;
            }
        }
    }

    private static byte[] moov(Track[] tracks) throws IOException {
        byte[] mvhd = part(tracks[VIDEO].moov, need(tracks[VIDEO].moov, "mvhd"));
        int wide = mvhd[8] == 1 ? 1 : 0;
        long scale = u32(mvhd, wide == 1 ? 28 : 20);
        long longest = 0;
        byte[][] traks = new byte[2][];
        for (int i = 0; i < 2; i++) {
            Track t = tracks[i];
            long length = t.length * scale / t.scale;
            longest = Math.max(longest, length);
            byte[] tkhd = part(t.moov, need(t.moov, "trak", "tkhd"));
            boolean w = tkhd[8] == 1;
            put(tkhd, w ? 28 : 20, i + 1);
            duration(tkhd, w ? 36 : 28, w, length);
            byte[] mdhd = part(t.moov, need(t.moov, "trak", "mdia", "mdhd"));
            w = mdhd[8] == 1;
            duration(mdhd, w ? 32 : 24, w, t.length);
            byte[] stsd = part(t.moov, need(t.moov, "trak", "mdia", "minf", "stbl", "stsd"));
            String kind = i == VIDEO ? "vmhd" : "smhd";
            traks[i] = box("trak", tkhd, box("mdia", mdhd, part(t.moov, need(t.moov, "trak", "mdia", "hdlr")),
                    box("minf", part(t.moov, need(t.moov, "trak", "mdia", "minf", kind)),
                            part(t.moov, need(t.moov, "trak", "mdia", "minf", "dinf")), stbl(t, stsd, i == VIDEO))));
        }
        duration(mvhd, wide == 1 ? 32 : 24, wide == 1, longest);
        put(mvhd, mvhd.length - 4, 3);
        return box("moov", mvhd, traks[VIDEO], traks[AUDIO]);
    }

    private static byte[] stbl(Track t, byte[] stsd, boolean video) throws IOException {
        Ints size = new Ints();
        size.add(0);
        size.add(t.sizes.n);
        for (int i = 0; i < t.sizes.n; i++) {
            size.add(t.sizes.v[i]);
        }
        Ints stsc = new Ints();
        Ints stco = new Ints();
        for (int i = 0; i < t.chunks.size(); i++) {
            if (i == 0 || t.chunks.get(i).samples != t.chunks.get(i - 1).samples) {
                stsc.add(i + 1);
                stsc.add(t.chunks.get(i).samples);
                stsc.add(1);
            }
            stco.add((int) t.chunks.get(i).to);
        }
        boolean shifted = false;
        for (int i = 0; i < t.shifts.n; i++) {
            shifted |= t.shifts.v[i] != 0;
        }
        byte[] none = new byte[0];
        return box("stbl", stsd, list("stts", runs(t.times), 2), shifted ? list("ctts", runs(t.shifts), 2) : none,
                video && t.keys.n > 0 ? list("stss", t.keys, 1) : none, list("stsc", stsc, 3), list("stsz", size, 0),
                list("stco", stco, 1));
    }

    private static Ints runs(Ints all) {
        Ints r = new Ints();
        for (int i = 0; i < all.n;) {
            int from = i;
            while (i < all.n && all.v[i] == all.v[from]) {
                i++;
            }
            r.add(i - from);
            r.add(all.v[from]);
        }
        return r;
    }

    /** A table whose entries have {@code width} numbers; 0 when it starts with something else than their count. */
    private static byte[] list(String type, Ints v, int width) throws IOException {
        byte[] b = new byte[4 * v.n + (width == 0 ? 4 : 8)];
        int p = 4;
        if (width > 0) {
            put(b, p, v.n / width);
            p += 4;
        }
        for (int i = 0; i < v.n; i++) {
            put(b, p + 4 * i, v.v[i]);
        }
        return box(type, b);
    }

    // ------------------------------------------------------------------ boxes

    /** Where the box at the end of a path of names starts, or -1. */
    private static int find(byte[] b, String... path) {
        int at = 0;
        int end = b.length;
        int from = 8;
        for (String name : path) {
            at = -1;
            for (int p = from; p + 8 <= end; p += (int) u32(b, p)) {
                if (u32(b, p) < 8 || p + u32(b, p) > end) {
                    return -1;
                }
                if (name.equals(type(b, p))) {
                    at = p;
                    break;
                }
            }
            if (at < 0) {
                return -1;
            }
            end = at + (int) u32(b, at);
            from = at + 8;
        }
        return at;
    }

    private static int need(byte[] b, String... path) throws IOException {
        int at = find(b, path);
        if (at < 0) {
            throw new IOException("a video file without " + path[path.length - 1]);
        }
        return at;
    }

    private static byte[] part(byte[] b, int at) {
        byte[] r = new byte[(int) u32(b, at)];
        System.arraycopy(b, at, r, 0, r.length);
        return r;
    }

    private static byte[] box(String type, byte[]... inside) throws IOException {
        int size = 8;
        for (byte[] b : inside) {
            size += b.length;
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream(size);
        o.write(int32(size));
        o.write(ascii(type));
        for (byte[] b : inside) {
            o.write(b);
        }
        return o.toByteArray();
    }

    private static void duration(byte[] b, int at, boolean wide, long v) {
        if (wide) {
            put(b, at, (int) (v >>> 32));
            at += 4;
        }
        put(b, at, (int) v);
    }

    private static byte[] int32(int v) {
        byte[] b = new byte[4];
        put(b, 0, v);
        return b;
    }

    private static void put(byte[] b, int at, int v) {
        for (int i = 0; i < 4; i++) {
            b[at + i] = (byte) (v >>> 24 - 8 * i);
        }
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 255) << 8 | b[at + 1] & 255;
    }

    private static long u32(byte[] b, int at) {
        return (long) u16(b, at) << 16 | u16(b, at + 2);
    }

    private static String type(byte[] b, int at) {
        StringBuilder s = new StringBuilder(4);
        for (int i = 4; i < 8; i++) {
            s.append((char) (b[at + i] & 255));
        }
        return s.toString();
    }

    private static byte[] ascii(String s) throws IOException {
        return s.getBytes("US-ASCII");
    }
}
