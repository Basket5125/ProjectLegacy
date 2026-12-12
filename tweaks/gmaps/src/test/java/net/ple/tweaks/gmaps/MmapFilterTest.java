package net.ple.tweaks.gmaps;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class MmapFilterTest {

    /** Field 2, fixed64 version 7. */
    private static final byte[] VERSION = {0x11, 7, 0, 0, 0, 0, 0, 0, 0};

    private static byte[] field(int number, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MmapFilter.writeVarint(out, ((long) number << 3) | 2);
        MmapFilter.writeVarint(out, value.length);
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static byte[] varintField(int number, long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MmapFilter.writeVarint(out, (long) number << 3);
        MmapFilter.writeVarint(out, value);
        return out.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    private static byte[] utf8(String s) throws Exception {
        return s.getBytes("UTF-8");
    }

    private static byte[] block(int type, byte[] payload, boolean gzip) throws Exception {
        byte[] data = payload;
        if (gzip) {
            ByteArrayOutputStream z = new ByteArrayOutputStream();
            GZIPOutputStream g = new GZIPOutputStream(z);
            g.write(payload);
            g.close();
            data = z.toByteArray();
        }
        int len = gzip ? -data.length : data.length;
        return cat(new byte[] {(byte) type, (byte) (len >>> 24), (byte) (len >>> 16), (byte) (len >>> 8), (byte) len},
                data);
    }

    private static byte[] params(boolean withPage) throws Exception {
        byte[] other = cat(varintField(1, 2), field(4, utf8("tiles")));
        byte[] kill = withPage ? cat(field(1, utf8("https://srv.example/glm/mmap")),
                field(2, utf8("https://www.google.com/maps/killswitch")))
                : field(1, utf8("https://srv.example/glm/mmap"));
        byte[] killEntry = cat(varintField(1, 3), VERSION, field(5, kill));
        return cat(field(1, other), field(1, killEntry));
    }

    @Test
    void removesTheKillSwitchPageAndKeepsEverythingElse() throws Exception {
        byte[] tiles = block(10, cat(new byte[] {1, 2, 3}), false);
        byte[] answer = cat(new byte[] {0, 23}, tiles, block(75, params(true), true));

        MmapFilter.Result r = MmapFilter.filter(answer);

        assertNotNull(r.body);
        assertEquals(1, r.killSwitches);
        assertEquals(2, r.blocks);
        byte[] expected = cat(new byte[] {0, 23}, tiles, block(75, params(false), false));
        assertArrayEquals(expected, r.body);
    }

    @Test
    void answersWithoutAKillSwitchPassThrough() throws Exception {
        byte[] answer = cat(new byte[] {0, 23}, block(75, params(false), false));
        MmapFilter.Result r = MmapFilter.filter(answer);
        assertNull(r.body);
        assertEquals("", r.note);
    }

    @Test
    void anUnchangedKillSwitchIsReplacedByAnEmptyOne() throws Exception {
        byte[] unchanged = cat(field(1, varintField(1, 2)), field(1, varintField(1, 3)));
        byte[] answer = cat(new byte[] {0, 23}, block(75, unchanged, true), block(145, new byte[0], false));

        MmapFilter.Result r = MmapFilter.filter(answer);

        byte[] expected = cat(new byte[] {0, 23},
                block(75, cat(field(1, varintField(1, 2)), field(1, MmapFilter.EMPTY_KILL_SWITCH)), false),
                block(145, new byte[0], false));
        assertArrayEquals(expected, r.body);
        assertEquals(1, r.killSwitches);
    }

    @Test
    void unknownLayoutsPassThrough() {
        assertNull(MmapFilter.filter(new byte[] {0, 22, 1}).body);
        assertNull(MmapFilter.filter(new byte[] {0, 23, 75, 0, 0, 0, 9, 1}).body);
        assertNull(MmapFilter.filter(new byte[] {0, 23, 75, 0, 0, 0, 2, (byte) 0x0a, 7}).body);
    }
}
