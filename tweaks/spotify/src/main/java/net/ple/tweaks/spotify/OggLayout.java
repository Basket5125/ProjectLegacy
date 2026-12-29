package net.ple.tweaks.spotify;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Where each moment of a song lies in its file, known before the file is made. Every tenth of a second gets one Ogg
 * page and a fixed number of bytes; what the encoder leaves over is appended to the last packet of the page as zeros,
 * which Vorbis decoders skip. So a song can be made from any slot on, and the parts fit together.
 */
final class OggLayout {
    static final int RATE = OggHeader.SAMPLE_RATE;
    /** Samples per page. */
    static final int WINDOW = RATE / 10;
    /** Pages per slot; making starts at the beginning of a slot. */
    static final int SLOT = 40;
    /** Room for the Vorbis headers before the first audio page. */
    private static final int BASE = 8192;
    /** Room at the end for pages that needed more than their share. */
    private static final int SPARE = 20;

    final long samples;
    final int windows;
    final int slots;
    final int size;
    private final int perWindow;

    OggLayout(long samples, int kbps) {
        this.samples = samples;
        windows = (int) ((samples + WINDOW - 1) / WINDOW);
        slots = (windows + SLOT - 1) / SLOT;
        perWindow = kbps * 125 / 10 * 3 / 2 & ~3;
        size = at(windows + SPARE);
    }

    private int at(int window) {
        return BASE + window * perWindow;
    }

    int slotStart(int slot) {
        return slot == 0 ? 0 : at(slot * SLOT);
    }

    int slotEnd(int slot) {
        return slot == slots - 1 ? size : at((slot + 1) * SLOT);
    }

    int slotOf(int at) {
        return Math.max(0, Math.min(slots - 1, (at - BASE) / (SLOT * perWindow)));
    }

    byte[] firstPage(float gain) {
        int data = size - OggHeader.SIZE;
        int[] table = new int[101];
        for (int i = 1; i <= 100; i++) {
            table[i] = (int) ((BASE - OggHeader.SIZE + (long) windows * perWindow * i / 100) * 65536 / data);
        }
        return OggHeader.page((int) samples, data, table, gain);
    }

    /** Where finished pages go; {@code done} slots are complete. */
    interface Sink {
        /** False when making should stop here. */
        boolean page(int at, byte[] page) throws IOException;

        /** False when making should stop here. */
        boolean slotDone(int slot, int end) throws IOException;

        /** The encoder's output is over; throws if that is because it failed. */
        void ended() throws IOException;
    }

    /** One page of the encoder: whole packets that end at {@code granule}. */
    static final class Unit {
        long granule;
        int number;
        byte[] lacing;
        byte[] body;
    }

    static Unit read(DataInputStream in) throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        byte[] h = new byte[27];
        h[0] = (byte) first;
        in.readFully(h, 1, 26);
        if (h[0] != 'O' || h[1] != 'g' || h[2] != 'g' || h[3] != 'S' || (h[5] & 1) != 0) {
            throw new IOException("unexpected output of the converter");
        }
        Unit u = new Unit();
        for (int i = 7; i >= 0; i--) {
            u.granule = u.granule << 8 | h[6 + i] & 0xff;
        }
        u.number = h[18] & 0xff | (h[19] & 0xff) << 8 | (h[20] & 0xff) << 16 | h[21] << 24;
        u.lacing = new byte[h[26] & 0xff];
        in.readFully(u.lacing);
        int n = 0;
        for (byte b : u.lacing) {
            n += b & 0xff;
        }
        u.body = new byte[n];
        in.readFully(u.body);
        return u;
    }

    /** Reads the encoder's stream, which starts at the beginning of {@code slot}, and lays its packets out. */
    void write(InputStream stream, int slot, Sink sink) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(stream, 16384));
        long start = (long) slot * SLOT * WINDOW;
        int pos = slotStart(slot);
        if (slot == 0) {
            pos += OggHeader.SIZE;
        }
        int window = slot * SLOT;
        boolean any = false;
        List<Unit> units = new ArrayList<Unit>();
        for (Unit u = read(in); ; u = read(in)) {
            if (u != null && u.number < 2) {
                // the identification page, and the page with the comment and the tables
                if (slot == 0) {
                    byte[] p = page(u.number == 0 ? 2 : 0, 0, u.number, u.lacing, u.body);
                    if (!sink.page(pos, p)) {
                        return;
                    }
                    pos += p.length;
                }
                continue;
            }
            if (u == null) {
                sink.ended();
            }
            any |= u != null;
            int to = u == null ? windows : (int) Math.max(window, (u.granule + start - 1) / WINDOW);
            if (to > window && !units.isEmpty()) {
                byte[] p = join(units, start, window, at(window + 1) - pos, to >= windows);
                units.clear();
                if (!sink.page(pos, p)) {
                    return;
                }
                pos += p.length;
                window++;
                if (window % SLOT == 0 && window < windows && !sink.slotDone(window / SLOT - 1, pos)) {
                    return;
                }
            }
            if (to < windows) {
                window = to;
            }
            if (u == null || to >= windows) {
                break;
            }
            units.add(u);
        }
        if (!any && slot == 0) {
            throw new EOFException("the converter gave nothing");
        }
        // The song may be a little shorter than promised; the rest stays zero.
        for (int s = Math.min(window, windows - 1) / SLOT; s < slots; s++) {
            if (!sink.slotDone(s, size)) {
                return;
            }
        }
    }

    /** One page out of {@code units}, filled up to {@code room} bytes if they need less. */
    private byte[] join(List<Unit> units, long start, int window, int room, boolean last) {
        ByteArrayOutputStream lacing = new ByteArrayOutputStream();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (i < units.size() - 1) {
                lacing.write(u.lacing, 0, u.lacing.length);
                body.write(u.body, 0, u.body.length);
                continue;
            }
            // the last packet of the page starts behind the last lacing value below 255 before its own end
            int from = u.lacing.length - 1;
            while (from > 0 && (u.lacing[from - 1] & 0xff) == 255) {
                from--;
            }
            lacing.write(u.lacing, 0, from);
            int packet = 0;
            for (int k = from; k < u.lacing.length; k++) {
                packet += u.lacing[k] & 0xff;
            }
            body.write(u.body, 0, u.body.length);
            int free = Math.min(room - 27 - lacing.size() - (body.size() - packet), 255 - lacing.size() << 8);
            int full = packet;
            while (full + 1 + (full + 1) / 255 + 1 <= free && (full + 1) / 255 + 1 + lacing.size() <= 255) {
                full++;
            }
            body.write(new byte[full - packet], 0, full - packet);
            for (int k = 0; k < full / 255; k++) {
                lacing.write(255);
            }
            lacing.write(full % 255);
        }
        long granule = Math.min(samples, units.get(units.size() - 1).granule + start);
        return page(last ? 4 : 0, granule, 2 + window, lacing.toByteArray(), body.toByteArray());
    }

    private static byte[] page(int flags, long granule, int number, byte[] lacing, byte[] body) {
        byte[] p = new byte[27 + lacing.length + body.length];
        p[0] = 'O';
        p[1] = 'g';
        p[2] = 'g';
        p[3] = 'S';
        p[5] = (byte) flags;
        for (int i = 0; i < 8; i++) {
            p[6 + i] = (byte) (granule >>> 8 * i);
        }
        OggHeader.le(p, 14, OggHeader.SERIAL);
        OggHeader.le(p, 18, number);
        p[26] = (byte) lacing.length;
        System.arraycopy(lacing, 0, p, 27, lacing.length);
        System.arraycopy(body, 0, p, 27 + lacing.length, body.length);
        OggHeader.le(p, 22, OggHeader.crc(p));
        return p;
    }
}
