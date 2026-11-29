package net.ple.format.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Base64;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Base64StrictTest {

    @Test
    void matchesJdkForRandomInputs() {
        Random r = new Random(42);
        for (int len = 0; len < 200; len++) {
            byte[] data = new byte[len];
            r.nextBytes(data);
            String expected = Base64.getEncoder().encodeToString(data);
            assertEquals(expected, Base64Strict.encode(data));
            assertArrayEquals(data, Base64Strict.decode(expected));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "AA", "AAA", "AA=", "A===", "====", "AB=C", "Zm9v YmFy", "Zm9v\nYmFy", "Zm9-",
        "Zm9_", "Zh==", "Zm9=", "Zm9vYg"})
    void rejectsNonCanonical(String s) {
        assertThrows(IllegalArgumentException.class, () -> Base64Strict.decode(s));
    }

    @Test
    void hexRoundTrip() {
        byte[] b = {0, 1, (byte) 0xab, (byte) 0xff};
        assertEquals("0001abff", Hex.encode(b));
        assertArrayEquals(b, Hex.decodeLower("0001abff"));
        assertThrows(IllegalArgumentException.class, () -> Hex.decodeLower("0001ABFF"));
        assertThrows(IllegalArgumentException.class, () -> Hex.decodeLower("abc"));
    }
}
