package net.ple.tweaks.zygote;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

public class ElfPatchTest {
    private static final String NAMES = "\0libc.so\0libandroid_runtime.so\0libm.so\0";

    /** The smallest program with a list of libraries: header, two segments, the list, the names. */
    private static byte[] program(String... libraries) {
        ByteBuffer b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] {0x7f, 'E', 'L', 'F', 1});
        b.putInt(28, 52).putShort(42, (short) 32).putShort(44, (short) 2);
        int load = 52;
        b.putInt(load, 1).putInt(load + 4, 0).putInt(load + 8, 0x8000).putInt(load + 16, 512);
        int dynamic = 84;
        b.putInt(dynamic, 2).putInt(dynamic + 4, 200).putInt(dynamic + 8, 0x8000 + 200)
                .putInt(dynamic + 16, 8 * (libraries.length + 2));
        int at = 200;
        for (String l : libraries) {
            b.putInt(at, 1).putInt(at + 4, NAMES.indexOf("\0" + l + "\0") + 1);
            at += 8;
        }
        b.putInt(at, 5).putInt(at + 4, 0x8000 + 300);
        b.position(300);
        b.put(NAMES.getBytes());
        return b.array();
    }

    private static String order(byte[] p) {
        ByteBuffer b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN);
        StringBuilder s = new StringBuilder();
        for (int at = 200; b.getInt(at) == 1; at += 8) {
            int n = 300 + b.getInt(at + 4);
            while (p[n] != 0) {
                s.append((char) p[n++]);
            }
            s.append(' ');
        }
        return s.toString();
    }

    @Test
    public void oursComesBeforeTheRuntime() throws Exception {
        byte[] p = program("libandroid_runtime.so", "libc.so", "libm.so");
        byte[] patched = ElfPatch.patch(p);
        assertEquals("libP.so libc.so libandroid_runtime.so ", order(patched));
        assertEquals(p.length, patched.length);
        assertFalse(ElfPatch.isPatched(p));
        assertTrue(ElfPatch.isPatched(patched));
        assertArrayEquals(patched, ElfPatch.patch(patched));
    }

    @Test
    public void orderStaysWhenItIsRight() throws Exception {
        assertEquals("libP.so libandroid_runtime.so libc.so ",
                order(ElfPatch.patch(program("libm.so", "libandroid_runtime.so", "libc.so"))));
    }

    @Test
    public void refusesWhatItDoesNotKnow() {
        byte[][] bad = {program("libandroid_runtime.so", "libc.so"), new byte[0], new byte[200], "#!/bin/sh".getBytes()};
        for (byte[] p : bad) {
            try {
                ElfPatch.patch(p);
                fail();
            } catch (IOException expected) {
                // Right.
            }
        }
    }
}
