package net.ple.tweaks.spotify;

import java.io.IOException;

/** Finds the piece of YouTube's fragmented MP4 that holds a moment of the song, so that the rest need not be loaded. */
final class Fragments {
    /** The converter gets {@code head}, then the file from {@code at}, and leaves out {@code skip} seconds of that. */
    static final class Start {
        byte[] head = new byte[0];
        long at;
        double skip;
    }

    private Fragments() {
    }

    static Start find(Web web, Streams.Stream s, long sample) throws IOException {
        Start r = new Start();
        r.skip = sample / (double) OggLayout.RATE;
        if (sample == 0 || s.head == 0) {
            return r; // from the beginning, or a file without fragments
        }
        byte[] begin;
        synchronized (s) {
            if (s.begin == null) {
                s.begin = web.get(s.url, s.userAgent, "bytes=0-" + (s.indexEnd - 1));
            }
            begin = s.begin;
        }
        if (begin.length < s.indexEnd) {
            throw new IOException("short answer for the list of fragments");
        }
        return find(begin, s.head, s.indexAt, s.indexEnd, r);
    }

    /** Reads the "sidx" box: {size, "sidx", version, flags, id, timescale, first time, first offset, count, list}. */
    static Start find(byte[] b, int head, int indexAt, int indexEnd, Start r) {
        int p = indexAt + 8;
        boolean wide = b[p] != 0;
        long scale = Bytes.i32(b, p + 8) & 0xffffffffL;
        p += 12 + (wide ? 8 : 4);
        long at = indexEnd + (wide ? Bytes.i32(b, p + 4) : Bytes.i32(b, p));
        p += wide ? 8 : 4;
        int count = Bytes.u16(b, p + 2);
        p += 4;
        double wanted = r.skip;
        double time = 0;
        for (int i = 0; i < count; i++, p += 12) {
            double length = (Bytes.i32(b, p + 4) & 0xffffffffL) / (double) scale;
            if (i == count - 1 || time + length > wanted) {
                break;
            }
            time += length;
            at += Bytes.i32(b, p) & 0x7fffffff;
        }
        r.head = Bytes.slice(b, 0, head);
        r.at = at;
        r.skip = wanted - time;
        return r;
    }
}
