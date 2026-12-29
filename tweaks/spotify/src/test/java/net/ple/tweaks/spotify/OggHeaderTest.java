package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class OggHeaderTest {
    @Test
    public void crcIsTheOneOfOgg() {
        byte[] page = new OggLayout(44100 * 200, 96).firstPage(-3f);
        assertEquals(167, page.length);
        int stored = page[22] & 0xff | (page[23] & 0xff) << 8 | (page[24] & 0xff) << 16 | page[25] << 24;
        page[22] = page[23] = page[24] = page[25] = 0;
        assertEquals(stored, OggHeader.crc(page));
        assertEquals(0x89a1897f, OggHeader.crc("123456789".getBytes()));
        assertEquals(44100 * 200, page[32] & 0xff | (page[33] & 0xff) << 8 | (page[34] & 0xff) << 16);
    }
}
