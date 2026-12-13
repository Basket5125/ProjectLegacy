package net.ple.tweaks.gnow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/**
 * A minimal protobuf builder and reader for the Sidekick (Google Now) messages. Field numbers come from the app's
 * protobuf-micro classes ({@code com.google.geo.sidekick.Sidekick$*}), see the README.
 */
final class Pb {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    Pb varint(int field, long value) {
        tag(field, 0);
        raw(value);
        return this;
    }

    Pb bool(int field, boolean value) {
        return varint(field, value ? 1 : 0);
    }

    Pb fixed32(int field, float value) {
        tag(field, 5);
        int bits = Float.floatToIntBits(value);
        for (int i = 0; i < 4; i++) out.write((bits >>> (8 * i)) & 0xff);
        return this;
    }

    Pb fixed64(int field, double value) {
        tag(field, 1);
        long bits = Double.doubleToLongBits(value);
        for (int i = 0; i < 8; i++) out.write((int) ((bits >>> (8 * i)) & 0xff));
        return this;
    }

    Pb string(int field, String value) {
        if (value == null) return this;
        try {
            return bytes(field, value.getBytes("UTF-8"));
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    Pb bytes(int field, byte[] value) {
        tag(field, 2);
        raw(value.length);
        out.write(value, 0, value.length);
        return this;
    }

    Pb msg(int field, Pb message) {
        if (message == null) return this;
        return bytes(field, message.toByteArray());
    }

    /** Appends already-encoded fields. */
    Pb bytesRaw(byte[] encoded) {
        out.write(encoded, 0, encoded.length);
        return this;
    }

    /** Writes a decoded field back unchanged. */
    Pb raw(Field f) {
        tag(f.number, f.wireType);
        switch (f.wireType) {
            case 0:
                raw(f.value);
                break;
            case 1:
                for (int i = 0; i < 8; i++) out.write((int) ((f.value >>> (8 * i)) & 0xff));
                break;
            case 5:
                for (int i = 0; i < 4; i++) out.write((int) ((f.value >>> (8 * i)) & 0xff));
                break;
            default:
                raw(f.data.length);
                out.write(f.data, 0, f.data.length);
        }
        return this;
    }

    byte[] toByteArray() {
        return out.toByteArray();
    }

    private void tag(int field, int wireType) {
        raw(((long) field << 3) | wireType);
    }

    private void raw(long value) {
        while ((value & ~0x7FL) != 0) {
            out.write((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }

    /** One decoded field: number, wire type, and the varint value or the length-delimited bytes. */
    static final class Field {
        final int number;
        final int wireType;
        final long value;
        final byte[] data;

        Field(int number, int wireType, long value, byte[] data) {
            this.number = number;
            this.wireType = wireType;
            this.value = value;
            this.data = data;
        }

        String string() {
            try {
                return new String(data, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                throw new IllegalStateException(e);
            }
        }

        double fixed64() {
            return Double.longBitsToDouble(value);
        }

        float fixed32() {
            return Float.intBitsToFloat((int) value);
        }
    }

    /** Decodes one message level; nested messages stay as bytes in {@link Field#data}. */
    static List<Field> parse(byte[] b) throws IOException {
        List<Field> fields = new ArrayList<Field>();
        int[] pos = {0};
        while (pos[0] < b.length) {
            long tag = readVarint(b, pos);
            int number = (int) (tag >>> 3);
            int wireType = (int) (tag & 7);
            switch (wireType) {
                case 0:
                    fields.add(new Field(number, 0, readVarint(b, pos), null));
                    break;
                case 1:
                    fields.add(new Field(number, 1, readFixed(b, pos, 8), null));
                    break;
                case 5:
                    fields.add(new Field(number, 5, readFixed(b, pos, 4), null));
                    break;
                case 2: {
                    int len = (int) readVarint(b, pos);
                    if (len < 0 || pos[0] + len > b.length) throw new IOException("truncated");
                    byte[] data = new byte[len];
                    System.arraycopy(b, pos[0], data, 0, len);
                    pos[0] += len;
                    fields.add(new Field(number, 2, 0, data));
                    break;
                }
                default:
                    throw new IOException("wire type " + wireType);
            }
        }
        return fields;
    }

    static Field first(List<Field> fields, int number) {
        for (Field f : fields) if (f.number == number) return f;
        return null;
    }

    private static long readVarint(byte[] b, int[] pos) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= b.length) throw new IOException("truncated");
            int x = b[pos[0]++] & 0xff;
            result |= (long) (x & 0x7f) << shift;
            if ((x & 0x80) == 0) return result;
        }
        throw new IOException("varint");
    }

    private static long readFixed(byte[] b, int[] pos, int n) throws IOException {
        if (pos[0] + n > b.length) throw new IOException("truncated");
        long v = 0;
        for (int i = 0; i < n; i++) v |= (long) (b[pos[0]++] & 0xff) << (8 * i);
        return v;
    }
}
