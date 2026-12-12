package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;

class CheckinFilterTest {

    private static void field(ByteArrayOutputStream out, int number, byte[] value) {
        out.write((number << 3) | 2);
        out.write(value.length);
        out.write(value, 0, value.length);
    }

    private static byte[] setting(String name, String value) {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        field(s, 1, name.getBytes());
        field(s, 2, value.getBytes());
        return s.toByteArray();
    }

    private static byte[] answer(String gateValue) {
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        a.write(1 << 3);          // statsOk = true (varint)
        a.write(1);
        field(a, 5, setting("gmail:foo", "7"));
        field(a, 5, setting("youtube:min_app_version", gateValue));
        field(a, 4, "digest".getBytes());
        return a.toByteArray();
    }

    @Test
    void onlyYouTubeVersionGatesAreReset() {
        int[] changed = new int[1];
        byte[] out = CheckinFilter.filter(answer("1219000000"), changed);
        assertEquals(1, changed[0]);
        assertArrayEquals(answer("0"), out);
    }

    @Test
    void answerWithoutGatesIsPassedThrough() {
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        field(a, 5, setting("youtube:other", "5"));
        assertNull(CheckinFilter.filter(a.toByteArray(), new int[1]));
        assertNull(CheckinFilter.filter(new byte[] {(byte) 0xff}, new int[1]));
    }
}
