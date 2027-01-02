package net.ple.ytfix;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * An MP4 stream of H.264 in which the pictures no other picture needs (about every second one of YouTube's 60 fps
 * streams) are turned into filler the decoder skips. Every byte stays at its place, so ranges and indexes still fit.
 */
final class HalfRate extends FilterInputStream {
    private static final int SLICE_NOBODY_NEEDS = 0x01;
    private static final int FILLER = 0x0c;
    private static final int MDAT = 0x6d646174;

    private final byte[] head = new byte[8];
    private int have;
    /** Bytes to hand on as they are before the next box or NAL head. */
    private long skip;
    /** Bytes left in the mdat being read, 0 outside of one. */
    private long media;
    private boolean nal;
    /** Set when the stream is not what it should be, as one that starts in the middle of a box. */
    private boolean lost;

    HalfRate(InputStream in) {
        super(in);
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int n = in.read(b, off, len);
        for (int i = off; i < off + n && !lost; i++) {
            if (skip > 0) {
                int step = (int) Math.min(skip, off + n - i);
                skip -= step;
                i += step - 1;
            } else if (nal) {
                if ((b[i] & 0x7f) == SLICE_NOBODY_NEEDS) {
                    b[i] = FILLER;
                }
                nal = false;
                skip = number(0) - 1;
            } else {
                head[have++] = b[i];
                if (media > 0 && have == 4) {
                    have = 0;
                    long size = number(0);
                    media -= 4 + size;
                    nal = true;
                    lost = size < 1 || media < 0;
                } else if (have == 8) {
                    have = 0;
                    skip = number(0) - 8;
                    lost = skip < 0 || !name();
                    if (number(4) == MDAT) {
                        media = skip;
                        skip = 0;
                    }
                }
            }
        }
        return n;
    }

    private long number(int at) {
        return (head[at] & 255L) << 24 | (head[at + 1] & 255) << 16 | (head[at + 2] & 255) << 8 | head[at + 3] & 255;
    }

    private boolean name() {
        for (int i = 4; i < 8; i++) {
            if (head[i] < 'a' || head[i] > 'z') {
                return false;
            }
        }
        return true;
    }

    @Override
    public long skip(long n) throws IOException {
        byte[] b = new byte[(int) Math.min(n, 8192)];
        return Math.max(0, read(b, 0, b.length));
    }

    @Override
    public boolean markSupported() {
        return false;
    }
}
