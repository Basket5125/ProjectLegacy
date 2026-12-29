package net.ple.tweaks.spotify;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Minimal protobuf wire format: a builder, and a reader that keeps the fields in order. */
final class Proto {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    Proto num(int field, long value) {
        varint(out, (long) field << 3);
        varint(out, value);
        return this;
    }

    /** A zigzag-coded signed number (sint32/sint64). */
    Proto snum(int field, long value) {
        return num(field, value << 1 ^ value >> 63);
    }

    Proto bytes(int field, byte[] value) {
        varint(out, (long) field << 3 | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
        return this;
    }

    Proto str(int field, String value) {
        return bytes(field, Bytes.utf8(value));
    }

    Proto msg(int field, Proto value) {
        return bytes(field, value.build());
    }

    byte[] build() {
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream o, long v) {
        while ((v & ~0x7fL) != 0) {
            o.write((int) (v & 0x7f | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    /** A parsed message. Fields of an unknown number are kept; lookups return the first match or a default. */
    static final class Msg {
        final List<Field> fields = new ArrayList<Field>();

        Msg msg(int no) {
            byte[] b = bytes(no);
            return b == null ? new Msg() : parse(b);
        }

        byte[] bytes(int no) {
            for (Field f : fields) {
                if (f.no == no && f.data != null) {
                    return f.data;
                }
            }
            return null;
        }

        String str(int no) {
            byte[] b = bytes(no);
            return b == null ? "" : Bytes.utf8(b);
        }

        long num(int no, long def) {
            for (Field f : fields) {
                if (f.no == no && f.data == null) {
                    return f.value;
                }
            }
            return def;
        }

        List<byte[]> all(int no) {
            List<byte[]> r = new ArrayList<byte[]>();
            for (Field f : fields) {
                if (f.no == no && f.data != null) {
                    r.add(f.data);
                }
            }
            return r;
        }
    }

    static final class Field {
        int no;
        long value;
        byte[] data;
    }

    static Msg parse(byte[] b) {
        Msg m = new Msg();
        int[] p = {0};
        while (p[0] < b.length) {
            long tag = varint(b, p);
            Field f = new Field();
            f.no = (int) (tag >>> 3);
            int len;
            switch ((int) tag & 7) {
                case 0:
                    f.value = varint(b, p);
                    break;
                case 1:
                case 5:
                    len = (tag & 7) == 1 ? 8 : 4;
                    need(b, p, len);
                    for (int i = 0; i < len; i++) {
                        f.value |= (b[p[0]++] & 0xffL) << 8 * i;
                    }
                    break;
                case 2:
                    long n = varint(b, p);
                    if (n < 0 || n > b.length) {
                        throw new IllegalArgumentException("bad length");
                    }
                    len = (int) n;
                    need(b, p, len);
                    f.data = Bytes.slice(b, p[0], len);
                    p[0] += len;
                    break;
                default:
                    throw new IllegalArgumentException("bad wire type");
            }
            m.fields.add(f);
        }
        return m;
    }

    private static void need(byte[] b, int[] p, int len) {
        if (b.length - p[0] < len) {
            throw new IllegalArgumentException("truncated");
        }
    }

    private static long varint(byte[] b, int[] p) {
        long v = 0;
        for (int s = 0; s < 64; s += 7) {
            need(b, p, 1);
            byte x = b[p[0]++];
            v |= (x & 0x7fL) << s;
            if (x >= 0) {
                return v;
            }
        }
        throw new IllegalArgumentException("bad varint");
    }
}
