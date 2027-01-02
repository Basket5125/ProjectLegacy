package net.ple.ytfix;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class HalfRateTest {
    private static final int[] STREAM = {
        0, 0, 0, 12, 'm', 'o', 'o', 'f', 0, 0, 0, 1,
        0, 0, 0, 28, 'm', 'd', 'a', 't', 0, 0, 0, 3, 0x41, 1, 1, 0, 0, 0, 2, 0x01, 1, 0, 0, 0, 3, 0x65, 1, 1,
        0, 0, 0, 14, 'm', 'd', 'a', 't', 0, 0, 0, 2, 0x01, 9};

    private static byte[] through(byte[] in, int piece) throws Exception {
        InputStream s = new HalfRate(new ByteArrayInputStream(in));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[piece];
        for (int n = s.read(b, 0, piece); n >= 0; n = s.read(b, 0, piece)) {
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    private static byte[] bytes(int from) {
        byte[] b = new byte[STREAM.length - from];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) STREAM[from + i];
        }
        return b;
    }

    @Test
    void onlyPicturesNobodyNeedsBecomeFiller() throws Exception {
        byte[] expected = bytes(0);
        expected[31] = 0x0c;
        expected[52] = 0x0c;
        for (int piece = 1; piece <= STREAM.length; piece++) {
            assertArrayEquals(expected, through(bytes(0), piece));
        }
    }

    @Test
    void streamFromTheMiddleOfABoxStaysAsItIs() throws Exception {
        assertArrayEquals(bytes(5), through(bytes(5), 7));
    }
}
