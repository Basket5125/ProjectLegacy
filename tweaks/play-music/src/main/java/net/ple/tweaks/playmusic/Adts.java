package net.ple.tweaks.playmusic;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * A song as the app's player can play it while it loads. YouTube's file is a fragmented MP4, which Android 4 cannot
 * play; here every AAC frame gets an ADTS header instead, the moment it comes in. The list of fragments at the start of
 * the file tells the exact size of the result, so the app learns the length before the sound is there.
 */
final class Adts extends InputStream {
    private static final int FIRST = 64 * 1024;
    private static final int PART = 512 * 1024;
    private static final int HEADER = 7;
    private static final int TRIES = 4;

    private final Web web;
    private final Streams streams;
    private final String videoId;
    private final boolean small;
    private Streams.Stream from;

    /** Of each fragment: where it starts, its bytes and its frames; from the "sidx" box. */
    private long[] at;
    private int[] bytes;
    private int[] frames;
    /** What a fragment has besides the sound: this much, and this much for each frame. */
    private int fixed;
    private int perFrame;
    private int firstFragment;
    private long length;

    private byte[] begin;
    private InputStream in;
    private long position;
    /** Where the open answer is, and where it ends. */
    private long inAt;
    private long partEnd;

    private int fragment;
    private int[] sizes = new int[0];
    private int frame;
    private byte[] out = new byte[1024];
    private final byte[] adts = new byte[HEADER];
    private int outAt;
    private int outEnd;
    private long given;

    /** @param startMs leaves out this much of the song */
    Adts(Web web, Streams streams, String videoId, boolean small, long startMs) throws IOException {
        this.web = web;
        this.streams = streams;
        this.videoId = videoId;
        this.small = small;
        resolve();
        try {
            start(startMs);
        } catch (Web.Refused e) {
            streams.forget(videoId); // an address that has run out
            resolve();
            start(startMs);
        } catch (RuntimeException e) {
            throw new IOException("unexpected audio file: " + e);
        }
    }

    /** True when the file has no fragments and is given as it is (a small MP4 with picture and sound). */
    boolean plain() {
        return from.indexAt == 0;
    }

    long length() {
        return length;
    }

    private void resolve() throws IOException {
        Streams.Stream s = streams.resolve(videoId);
        from = small && s.small != null ? s.small : s;
    }

    /** Loads the start of a song that will probably be played next. */
    static void ahead(Web web, Streams.Stream s) throws IOException {
        synchronized (s) { // the app repeats a search at once
            if (s.begin == null && s.indexAt > 0) {
                s.begin = web.get(s.url, s.userAgent, "bytes=0-" + (firstPart(s) - 1));
            }
        }
    }

    private static long firstPart(Streams.Stream s) {
        return Math.min(s.length, Math.max(FIRST, s.indexEnd + 8192));
    }

    private void start(long startMs) throws IOException {
        if (plain()) {
            // shortcut: the spare file of 360p starts at its beginning when the user seeks; cut it if that is ever common.
            length = from.length;
            if (length == 0) {
                throw new IOException("audio file of unknown size");
            }
            return;
        }
        begin = from.begin;
        from.begin = null;
        position = 0;
        firstFragment = 0;
        int known = from.indexEnd + 8192;
        byte[] b = new byte[(int) Math.min(known, from.length)];
        fill(b, 0, b.length);
        int esds = find(b, "esds", from.indexAt);
        if (esds < 0) {
            throw new IOException("unexpected audio file");
        }
        header(b, esds + 8);
        long scale = index(b);
        // The first fragment tells how the others are laid out.
        int moof = (int) at[0];
        int run = find(b, "trun", b.length);
        if (run < moof) {
            throw new IOException("unexpected audio file");
        }
        int count = i32(b, run + 8);
        perFrame = perFrame(i32(b, run + 4) & 0xffffff);
        fixed = i32(b, moof) - perFrame * count + 8;
        int perAac = Math.round(frames[0] / (float) count);
        length = 0;
        for (int i = 0; i < frames.length; i++) {
            frames[i] = (frames[i] + perAac - 1) / perAac;
            length += size(i);
        }
        long wanted = startMs * scale / 1000 / perAac;
        while (firstFragment < frames.length - 1 && wanted >= frames[firstFragment]) {
            wanted -= frames[firstFragment];
            length -= size(firstFragment++);
        }
        fragment = firstFragment;
        begin = begin == null ? b : begin;
        position = at[fragment];
        sizes = new int[0];
        frame = 0;
        if (wanted > 0) {
            nextFragment();
            int dropped = (int) Math.min(wanted, sizes.length);
            long skipped = 0;
            for (; frame < dropped; frame++) {
                skipped += sizes[frame];
                length -= sizes[frame] + HEADER;
            }
            skipRaw(skipped);
        }
    }

    /** Bytes of a fragment after the change. */
    private long size(int i) {
        return bytes[i] - fixed - (long) perFrame * frames[i] + (long) HEADER * frames[i];
    }

    private static int perFrame(int flags) {
        return 4 * Integer.bitCount(flags & 0xf00);
    }

    /** The ADTS header from the "esds" box: object type (5 bits), sample rate (4), channels (4). */
    private void header(byte[] b, int p) {
        while (b[p] != 5) { // the descriptors around the one with the decoder's settings
            int tag = b[p++];
            while ((b[p++] & 0x80) != 0) {
                // length of the descriptor
            }
            p += tag == 3 ? 3 : tag == 4 ? 13 : 0;
        }
        p++;
        while ((b[p++] & 0x80) != 0) {
            // length of the settings
        }
        int bits = (b[p] & 0xff) << 8 | b[p + 1] & 0xff;
        int rate = bits >> 7 & 15;
        int channels = bits >> 3 & 15;
        adts[0] = (byte) 0xff;
        adts[1] = (byte) 0xf1;
        // AAC-LC always: a decoder finds the added high notes of HE-AAC by itself.
        adts[2] = (byte) (1 << 6 | rate << 2 | channels >> 2);
        adts[3] = (byte) (channels << 6);
        adts[6] = (byte) 0xfc;
    }

    /** Reads the "sidx" box: {size, "sidx", version, flags, id, timescale, first time, first offset, 0, count, list}. */
    private long index(byte[] b) throws IOException {
        int p = from.indexAt + 8;
        boolean wide = b[p] != 0;
        long scale = i32(b, p + 8) & 0xffffffffL;
        p += 12 + (wide ? 8 : 4);
        long next = from.indexEnd + (i32(b, wide ? p + 4 : p) & 0xffffffffL);
        p += wide ? 8 : 4;
        int count = (b[p + 2] & 0xff) << 8 | b[p + 3] & 0xff;
        p += 4;
        if (count == 0 || scale == 0) {
            throw new IOException("audio file without fragments");
        }
        at = new long[count];
        bytes = new int[count];
        frames = new int[count];
        for (int i = 0; i < count; i++, p += 12) {
            at[i] = next;
            bytes[i] = i32(b, p) & 0x7fffffff;
            frames[i] = i32(b, p + 4);
            next += bytes[i];
        }
        return scale;
    }

    /** Reads the next fragment's box of sizes and stops at its sound. */
    private void nextFragment() throws IOException {
        byte[] h = new byte[8];
        fill(h, 0, 8);
        int size = i32(h, 0);
        if (!"moof".equals(new String(h, 4, 4, "ISO-8859-1")) || size < 16 || size > 1 << 20) {
            throw new IOException("unexpected fragment");
        }
        byte[] moof = new byte[size];
        fill(moof, 8, size - 8);
        int run = find(moof, "trun", size);
        int flags = i32(moof, run + 4) & 0xffffff;
        int count = i32(moof, run + 8);
        int p = run + 12 + ((flags & 1) != 0 ? 4 : 0) + ((flags & 4) != 0 ? 4 : 0);
        int step = perFrame(flags);
        if (run < 0 || (flags & 0x200) == 0 || count < 0 || p + (long) step * count > size) {
            throw new IOException("unexpected fragment");
        }
        p += (flags & 0x100) != 0 ? 4 : 0;
        sizes = new int[count];
        for (int i = 0; i < count; i++, p += step) {
            sizes[i] = i32(moof, p);
            if (sizes[i] < 0 || sizes[i] > 8191 - HEADER) {
                throw new IOException("unexpected frame");
            }
        }
        frame = 0;
        fill(h, 0, 8); // head of "mdat"
        fragment++;
    }

    /** Puts the next frame into {@link #out}; false at the end of the song. */
    private boolean nextFrame() throws IOException {
        while (frame == sizes.length) {
            if (fragment == frames.length) {
                return false;
            }
            position = at[fragment];
            nextFragment();
        }
        int size = sizes[frame++];
        int total = size + HEADER;
        if (out.length < total) {
            out = new byte[total];
        }
        System.arraycopy(adts, 0, out, 0, HEADER);
        out[3] |= total >> 11;
        out[4] = (byte) (total >> 3);
        out[5] = (byte) (total << 5 | 0x1f);
        fill(out, HEADER, size);
        outAt = 0;
        outEnd = total;
        return true;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) {
            return 0;
        }
        if (given >= length) {
            return -1;
        }
        int want = (int) Math.min(len, length - given);
        int n = 0;
        if (plain()) {
            n = Math.min(want, PART);
            fill(b, off, n);
        }
        while (n < want && !plain()) {
            if (outAt == outEnd && !nextFrame()) {
                // Never seen: fewer bytes than the list of fragments said. Zeros keep the promised length.
                java.util.Arrays.fill(b, off + n, off + want, (byte) 0);
                n = want;
                break;
            }
            int part = Math.min(want - n, outEnd - outAt);
            System.arraycopy(out, outAt, b, off + n, part);
            outAt += part;
            n += part;
        }
        given += n;
        return n;
    }

    @Override
    public int read() throws IOException {
        byte[] b = new byte[1];
        return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff;
    }

    /** Whole fragments are not loaded: the app goes on with a broken download this way. */
    @Override
    public long skip(long n) throws IOException {
        n = Math.min(n, length - given);
        long left = n;
        if (plain()) {
            position += n;
            left = 0;
        }
        while (left > 0) {
            if (outAt == outEnd && frame == sizes.length && fragment < frames.length && left >= size(fragment)) {
                left -= size(fragment++);
            } else if (outAt < outEnd || nextFrame()) {
                int part = (int) Math.min(left, outEnd - outAt);
                outAt += part;
                left -= part;
            } else {
                break;
            }
        }
        given += n - left;
        return n - left;
    }

    private void skipRaw(long n) throws IOException {
        byte[] b = new byte[4096];
        while (n > 0) {
            int part = (int) Math.min(n, b.length);
            fill(b, 0, part);
            n -= part;
        }
    }

    /** Reads from YouTube in parts; a broken connection goes on where it stopped. */
    private void fill(byte[] b, int off, int len) throws IOException {
        int failed = 0;
        while (len > 0) {
            if (begin != null && position < begin.length) {
                int n = (int) Math.min(len, begin.length - position);
                System.arraycopy(begin, (int) position, b, off, n);
                position += n;
                off += n;
                len -= n;
                continue;
            }
            try {
                if (in != null && inAt != position) {
                    closePart();
                }
                if (in == null) {
                    inAt = position;
                    long end = position == 0 && !plain() ? firstPart(from) : position + PART;
                    partEnd = Math.min(from.length, end);
                    if (position >= partEnd) {
                        throw new EOFException("audio file ended early");
                    }
                    in = web.open(from.url, from.userAgent, position, partEnd - 1);
                }
                int n = in.read(b, off, (int) Math.min(len, partEnd - position));
                if (n <= 0) {
                    throw new IOException("connection closed");
                }
                failed = 0;
                position += n;
                inAt = position;
                off += n;
                len -= n;
                if (position == partEnd) {
                    closePart();
                }
            } catch (EOFException e) {
                throw e;
            } catch (IOException e) {
                closePart();
                if (++failed == TRIES || length == 0 && e instanceof Web.Refused) {
                    throw e;
                }
                if (e instanceof Web.Refused) {
                    again();
                }
            }
        }
    }

    /** A new address for the same file; another file would not fit what was already given. */
    private void again() throws IOException {
        long size = from.length;
        streams.forget(videoId);
        resolve();
        if (from.length != size) {
            throw new IOException("YouTube has another file now");
        }
    }

    private void closePart() {
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // it is not needed any more
            }
            in = null;
        }
    }

    @Override
    public void close() {
        closePart();
        begin = null;
    }

    /** Where a box with this name starts, looked for before {@code end}; its name, not its size. */
    private static int find(byte[] b, String name, int end) {
        for (int i = 0; i + 4 <= end; i++) {
            if (b[i] == name.charAt(0) && b[i + 1] == name.charAt(1) && b[i + 2] == name.charAt(2)
                    && b[i + 3] == name.charAt(3)) {
                return i;
            }
        }
        return -1;
    }

    private static int i32(byte[] b, int p) {
        return (b[p] & 0xff) << 24 | (b[p + 1] & 0xff) << 16 | (b[p + 2] & 0xff) << 8 | b[p + 3] & 0xff;
    }
}
