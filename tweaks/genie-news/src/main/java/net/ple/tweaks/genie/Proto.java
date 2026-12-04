package net.ple.tweaks.genie;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal protobuf wire-format codec — enough for the Genie messages (the app's J2ME {@code ProtoBuf} class uses
 * the standard wire format: varint, 64-bit, length-delimited, 32-bit). No generated code, no dependencies.
 */
final class Proto {

    private Proto() {
    }

    /** Builds one message. */
    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Writer varint(int tag, long value) {
            key(tag, 0);
            writeVarint(value);
            return this;
        }

        Writer bool(int tag, boolean value) {
            return varint(tag, value ? 1 : 0);
        }

        Writer string(int tag, String value) {
            if (value != null) {
                bytes(tag, utf8(value));
            }
            return this;
        }

        Writer bytes(int tag, byte[] value) {
            key(tag, 2);
            writeVarint(value.length);
            out.write(value, 0, value.length);
            return this;
        }

        Writer message(int tag, Writer message) {
            return bytes(tag, message.toByteArray());
        }

        Writer double64(int tag, double value) {
            key(tag, 1);
            long bits = Double.doubleToLongBits(value);
            for (int i = 0; i < 8; i++) {
                out.write((int) (bits >>> (8 * i)) & 0xff);
            }
            return this;
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }

        private void key(int tag, int wireType) {
            writeVarint(((long) tag << 3) | wireType);
        }

        private void writeVarint(long v) {
            while ((v & ~0x7fL) != 0) {
                out.write((int) ((v & 0x7f) | 0x80));
                v >>>= 7;
            }
            out.write((int) v);
        }
    }

    /** A parsed message: tag to the list of raw values (Long for varint/fixed, byte[] for length-delimited). */
    static final class Message {
        private final Map<Integer, List<Object>> fields = new HashMap<Integer, List<Object>>();

        static Message parse(byte[] data) throws IOException {
            Message m = new Message();
            int pos = 0;
            while (pos < data.length) {
                long[] r = readVarint(data, pos);
                pos = (int) r[1];
                int tag = (int) (r[0] >>> 3);
                int wire = (int) (r[0] & 7);
                Object value;
                switch (wire) {
                    case 0:
                        r = readVarint(data, pos);
                        value = Long.valueOf(r[0]);
                        pos = (int) r[1];
                        break;
                    case 1:
                        value = Long.valueOf(readFixed(data, pos, 8));
                        pos += 8;
                        break;
                    case 2:
                        r = readVarint(data, pos);
                        int len = (int) r[0];
                        pos = (int) r[1];
                        if (len < 0 || pos + len > data.length) {
                            throw new IOException("truncated field " + tag);
                        }
                        byte[] b = new byte[len];
                        System.arraycopy(data, pos, b, 0, len);
                        value = b;
                        pos += len;
                        break;
                    case 5:
                        value = Long.valueOf(readFixed(data, pos, 4));
                        pos += 4;
                        break;
                    default:
                        throw new IOException("unsupported wire type " + wire + " for field " + tag);
                }
                List<Object> list = m.fields.get(tag);
                if (list == null) {
                    list = new ArrayList<Object>();
                    m.fields.put(tag, list);
                }
                list.add(value);
            }
            return m;
        }

        boolean has(int tag) {
            return fields.containsKey(tag);
        }

        List<Object> all(int tag) {
            List<Object> l = fields.get(tag);
            return l == null ? Collections.emptyList() : l;
        }

        long getLong(int tag, long dflt) {
            List<Object> l = fields.get(tag);
            return l == null || !(l.get(0) instanceof Long) ? dflt : ((Long) l.get(0)).longValue();
        }

        boolean getBool(int tag) {
            return getLong(tag, 0) != 0;
        }

        Double getDouble(int tag) {
            List<Object> l = fields.get(tag);
            return l == null || !(l.get(0) instanceof Long) ? null
                    : Double.valueOf(Double.longBitsToDouble(((Long) l.get(0)).longValue()));
        }

        String getString(int tag) {
            List<Object> l = fields.get(tag);
            return l == null || !(l.get(0) instanceof byte[]) ? null : string((byte[]) l.get(0));
        }

        List<String> getStrings(int tag) {
            List<String> out = new ArrayList<String>();
            for (Object o : all(tag)) {
                if (o instanceof byte[]) {
                    out.add(string((byte[]) o));
                }
            }
            return out;
        }

        Message getMessage(int tag) throws IOException {
            List<Object> l = fields.get(tag);
            return l == null || !(l.get(0) instanceof byte[]) ? null : parse((byte[]) l.get(0));
        }
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 missing: " + e);
        }
    }

    static String string(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 missing: " + e);
        }
    }

    private static long[] readVarint(byte[] data, int pos) throws IOException {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos >= data.length) {
                throw new IOException("truncated varint");
            }
            int b = data[pos++] & 0xff;
            result |= (long) (b & 0x7f) << shift;
            if ((b & 0x80) == 0) {
                return new long[] {result, pos};
            }
        }
        throw new IOException("varint too long");
    }

    private static long readFixed(byte[] data, int pos, int n) throws IOException {
        if (pos + n > data.length) {
            throw new IOException("truncated fixed" + (n * 8));
        }
        long v = 0;
        for (int i = 0; i < n; i++) {
            v |= (long) (data[pos + i] & 0xff) << (8 * i);
        }
        return v;
    }
}
