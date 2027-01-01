package net.ple.tweaks.zygote;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Makes app_process load libP.so, in front of libandroid_runtime.so. The program names libm.so without using anything
 * of it that another library does not have as well, so that name becomes ours. Nothing moves and the size stays.
 */
final class ElfPatch {
    private static final String OURS = "libP.so";
    private static final String SPARE = "libm.so"; // As long as ours.
    private static final String RUNTIME = "libandroid_runtime.so";

    private final byte[] b;
    private final List<int[]> segments = new ArrayList<int[]>();

    private ElfPatch(byte[] b) {
        this.b = b;
    }

    static byte[] patch(byte[] program) throws IOException {
        try {
            return new ElfPatch(program.clone()).run();
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new IOException("app_process is not a program this tweak understands");
        }
    }

    static boolean isPatched(byte[] program) throws IOException {
        try {
            return new ElfPatch(program).needed().names.contains(OURS);
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new IOException("app_process is not a program this tweak understands");
        }
    }

    private static final class Needed {
        final List<String> names = new ArrayList<String>();
        final List<Integer> entries = new ArrayList<Integer>();
        int strings;
    }

    private Needed needed() throws IOException {
        if (b.length < 52 || b[0] != 0x7f || b[1] != 'E' || b[2] != 'L' || b[3] != 'F' || b[4] != 1) {
            throw new IOException("app_process is not a 32-bit program");
        }
        int at = int32(28);
        int size = int16(42);
        int count = int16(44);
        int dynamic = -1;
        int dynamicSize = 0;
        segments.clear();
        for (int i = 0; i < count; i++) {
            int p = at + i * size;
            if (int32(p) == 1) {
                segments.add(new int[] {int32(p + 8), int32(p + 4), int32(p + 16)});
            } else if (int32(p) == 2) {
                dynamic = int32(p + 4);
                dynamicSize = int32(p + 16);
            }
        }
        Needed n = new Needed();
        n.strings = -1;
        for (int p = dynamic; dynamic >= 0 && p + 8 <= dynamic + dynamicSize; p += 8) {
            if (int32(p) == 5) {
                n.strings = offset(int32(p + 4));
            }
        }
        if (n.strings < 0) {
            throw new IOException("app_process names no libraries");
        }
        for (int p = dynamic; p + 8 <= dynamic + dynamicSize && int32(p) != 0; p += 8) {
            if (int32(p) == 1) {
                n.entries.add(p);
                n.names.add(text(n.strings + int32(p + 4)));
            }
        }
        return n;
    }

    private byte[] run() throws IOException {
        Needed n = needed();
        if (n.names.contains(OURS)) {
            return b;
        }
        int spare = n.names.indexOf(SPARE);
        int runtime = n.names.indexOf(RUNTIME);
        if (spare < 0 || runtime < 0) {
            throw new IOException("app_process of this phone does not name " + (spare < 0 ? SPARE : RUNTIME));
        }
        int spareEntry = n.entries.get(spare);
        int runtimeEntry = n.entries.get(runtime);
        int spareName = int32(spareEntry + 4);
        System.arraycopy(OURS.getBytes("US-ASCII"), 0, b, n.strings + spareName, OURS.length());
        if (spareEntry > runtimeEntry) {
            put(spareEntry + 4, int32(runtimeEntry + 4));
            put(runtimeEntry + 4, spareName);
        }
        List<String> wanted = new ArrayList<String>(n.names);
        wanted.set(Math.min(spare, runtime), OURS);
        wanted.set(Math.max(spare, runtime), RUNTIME);
        if (!needed().names.equals(wanted)) {
            throw new IOException("app_process could not be changed");
        }
        return b;
    }

    private int offset(int address) throws IOException {
        for (int[] s : segments) {
            if (address >= s[0] && address - s[0] < s[2]) {
                return address - s[0] + s[1];
            }
        }
        throw new IOException("app_process is damaged");
    }

    private String text(int at) {
        int end = at;
        while (b[end] != 0) {
            end++;
        }
        return new String(Arrays.copyOfRange(b, at, end));
    }

    private int int16(int at) {
        return b[at] & 255 | (b[at + 1] & 255) << 8;
    }

    private int int32(int at) {
        return int16(at) | int16(at + 2) << 16;
    }

    private void put(int at, int v) {
        for (int i = 0; i < 4; i++) {
            b[at + i] = (byte) (v >>> 8 * i);
        }
    }
}
