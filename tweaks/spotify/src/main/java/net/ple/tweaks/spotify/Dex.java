package net.ple.tweaks.spotify;

import java.io.EOFException;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Finds the code of a method in a dex or odex file. */
final class Dex {
    private final RandomAccessFile f;
    private final long base;

    Dex(RandomAccessFile f) throws IOException {
        this.f = f;
        byte[] magic = new byte[4];
        f.seek(0);
        f.readFully(magic);
        // An optimised file is the dex with a header in front.
        base = magic[0] == 'd' && magic[2] == 'y' ? u32At(8) : 0;
        if (str4(base).startsWith("dex") == false) {
            throw new IOException("not a dex file");
        }
    }

    private String str4(long at) throws IOException {
        byte[] b = new byte[4];
        f.seek(at);
        f.readFully(b);
        return new String(b, "ISO-8859-1");
    }

    private long u32At(long at) throws IOException {
        f.seek(at);
        return Integer.reverseBytes(f.readInt()) & 0xffffffffL;
    }

    private int u16At(long at) throws IOException {
        f.seek(at);
        return Short.reverseBytes(f.readShort()) & 0xffff;
    }

    private int uleb() throws IOException {
        int n = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = f.read();
            if (b < 0) {
                throw new EOFException();
            }
            n |= (b & 127) << shift;
            if (b < 128) {
                break;
            }
        }
        return n;
    }

    private String string(long index) throws IOException {
        f.seek(base + u32At(base + u32At(base + 60) + 4 * index));
        uleb();
        StringBuilder s = new StringBuilder();
        for (int c = f.read(); c > 0 && s.length() < 200; c = f.read()) {
            s.append((char) c);
        }
        return s.toString();
    }

    /** Strings are sorted, so a name is found without reading them all. */
    private long find(String name) throws IOException {
        long low = 0;
        long high = u32At(base + 56) - 1;
        while (low <= high) {
            long middle = (low + high) / 2;
            int c = string(middle).compareTo(name);
            if (c == 0) {
                return middle;
            }
            if (c < 0) {
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return -1;
    }

    /** Where the instructions of a method start in the file, or -1. {@code units} is how long its code is, which tells methods of one name apart. */
    long code(String type, String method, int units) throws IOException {
        long name = find(type);
        long methodName = find(method);
        if (name < 0 || methodName < 0) {
            return -1;
        }
        long types = u32At(base + 64);
        long typeIds = base + u32At(base + 68);
        long classes = u32At(base + 96);
        long classDefs = base + u32At(base + 100);
        long methodIds = base + u32At(base + 92);
        for (long c = 0; c < classes; c++) {
            long t = u32At(classDefs + 32 * c);
            if (t >= types || u32At(typeIds + 4 * t) != name) {
                continue;
            }
            f.seek(base + u32At(classDefs + 32 * c + 24));
            int fields = uleb();
            fields += uleb();
            int direct = uleb();
            int virtual = uleb();
            for (int i = 0; i < 2 * fields; i++) {
                uleb();
            }
            int index = 0;
            for (int i = 0; i < direct + virtual; i++) {
                index = i == direct ? uleb() : index + uleb();
                uleb();
                long code = uleb() & 0xffffffffL;
                long here = f.getFilePointer();
                if (code != 0 && u32At(methodIds + 8L * index + 4) == methodName && u32At(base + code + 12) == units) {
                    return base + code + 16;
                }
                f.seek(here);
            }
        }
        return -1;
    }

    byte[] bytes(long at, int count) throws IOException {
        byte[] b = new byte[count];
        f.seek(at);
        f.readFully(b);
        return b;
    }
}
