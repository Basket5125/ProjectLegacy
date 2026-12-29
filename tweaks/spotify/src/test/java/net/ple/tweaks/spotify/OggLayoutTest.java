package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

public class OggLayoutTest {
    private static final int PACKET = 1024;

    /** What the converter gives: a page per packet, two pages of headers first; packet sizes vary. */
    private static byte[] encoder(int packets, int salt) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 0; i < packets + 2; i++) {
            int n = i < 2 ? 30 + i * 3000 : 60 + (i * 37 + salt) % 300;
            byte[] h = new byte[27 + n / 255 + 1];
            h[0] = 'O';
            h[1] = h[2] = 'g';
            h[3] = 'S';
            OggHeader.le(h, 6, Math.max(0, i - 2) * PACKET);
            OggHeader.le(h, 18, i);
            h[26] = (byte) (n / 255 + 1);
            Arrays.fill(h, 27, h.length - 1, (byte) 255);
            h[h.length - 1] = (byte) (n % 255);
            o.write(h, 0, h.length);
            byte[] body = new byte[n];
            Arrays.fill(body, (byte) (i + 1 | 1));
            o.write(body, 0, n);
        }
        return o.toByteArray();
    }

    private static final class Out implements OggLayout.Sink {
        final byte[] file;
        final boolean[] done;

        Out(OggLayout l) {
            file = new byte[l.size];
            done = new boolean[l.slots + 1];
        }

        public boolean page(int at, byte[] page) {
            System.arraycopy(page, 0, file, at, page.length);
            return true;
        }

        public boolean slotDone(int slot, int end) {
            done[slot] = true;
            return !done[slot + 1];
        }

        public void ended() {
        }
    }

    @Test
    public void partsMadeInAnyOrderFormOneStream() throws Exception {
        long samples = 44100 * 30;
        OggLayout l = new OggLayout(samples, 96);
        Out out = new Out(l);
        byte[] first = l.firstPage(0);
        System.arraycopy(first, 0, out.file, 0, first.length);
        int slot = 4;
        l.write(new ByteArrayInputStream(encoder((int) ((samples - slot * 4 * 44100) / PACKET) + 2, 5)), slot, out);
        assertTrue(out.done[slot] && out.done[l.slots - 1] && !out.done[slot - 1]);
        l.write(new ByteArrayInputStream(encoder((int) (samples / PACKET) + 2, 0)), 0, out);
        for (int i = 0; i < l.slots; i++) {
            assertTrue(out.done[i]);
        }
        // every page is whole, numbered without gaps and goes on in time; junk between pages is a byte at most
        int at = first.length;
        int number = 0;
        long granule = 0;
        while (at < l.size && number < l.windows + 2) {
            if (out.file[at] == 0) {
                at++;
                assertEquals('O', out.file[at]);
            }
            OggLayout.Unit u = OggLayout.read(new DataInputStream(new ByteArrayInputStream(out.file, at, l.size - at)));
            int length = 27 + u.lacing.length + u.body.length;
            byte[] page = Arrays.copyOfRange(out.file, at, at + length);
            byte[] crc = Arrays.copyOfRange(page, 22, 26);
            Arrays.fill(page, 22, 26, (byte) 0);
            byte[] right = new byte[4];
            OggHeader.le(right, 0, OggHeader.crc(page));
            assertArrayEquals(right, crc);
            assertEquals(number++, u.number);
            assertTrue(u.granule >= granule);
            granule = u.granule;
            if (u.number > 2) {
                assertTrue(Math.abs(granule - (u.number - 1L) * OggLayout.WINDOW) <= PACKET, "page " + u.number);
            }
            at += length;
        }
        assertEquals(l.windows + 2, number);
    }

    @Test
    public void slotsCoverTheFile() {
        OggLayout l = new OggLayout(44100 * 61 + 5, 160);
        assertEquals(0, l.size % 4);
        assertEquals(0, l.slotStart(0));
        assertEquals(l.size, l.slotEnd(l.slots - 1));
        for (int s = 1; s < l.slots; s++) {
            assertEquals(l.slotEnd(s - 1), l.slotStart(s));
            assertEquals(s, l.slotOf(l.slotStart(s)));
            assertEquals(s - 1, l.slotOf(l.slotStart(s) - 1));
        }
    }

    @Test
    public void fragmentOfAMoment() {
        // sidx: timescale 1000, three fragments of 10 s, 100/200/300 bytes; 40 bytes in front, no extra offset
        byte[] b = Bytes.concat(new byte[40], Bytes.be32(68), Bytes.utf8("sidx"), new byte[8], Bytes.be32(1000),
                new byte[8], Bytes.be32(3), Bytes.be32(100), Bytes.be32(10000), new byte[4], Bytes.be32(200),
                Bytes.be32(10000), new byte[4], Bytes.be32(300), Bytes.be32(10000), new byte[4]);
        Fragments.Start s = new Fragments.Start();
        s.skip = 24;
        Fragments.find(b, 40, 40, b.length, s);
        assertEquals(b.length + 300, s.at);
        assertEquals(4, s.skip, 1e-9);
        assertEquals(40, s.head.length);
    }
}
