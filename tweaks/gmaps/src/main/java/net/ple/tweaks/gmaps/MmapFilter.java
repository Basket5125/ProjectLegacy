package net.ple.tweaks.gmaps;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/**
 * The kill switch in Google Maps 7.x's GMM protocol answer ({@code POST clients4.google.com/glm/mmap}).
 *
 * <p>Answer: an unsigned short protocol version (23), then one block per request in the batch: an unsigned byte
 * request type and a signed int length (negative: the payload is gzip, of the absolute length) followed by a protobuf.
 * The client-parameters request is type 75; its answer has repeated field 1 = {1: parameter type, ...}, and parameter
 * type 3 (the kill switch) is in field 5 = {1: server URL, 2: kill-switch page URL}. Entries carry a version
 * (field 2, fixed64); the app applies only versioned entries, and the server answers an unchanged parameter with
 * its type alone. The app shows KillSwitchFragment while a page URL is stored, and clears the stored one when an
 * applied kill switch has none.
 *
 * <p>A full kill switch loses only its page URL; an "unchanged" one is replaced by an empty kill switch so the
 * page the app cached earlier is dropped. Every other entry and block is copied byte for byte. An answer that does not
 * parse exactly as above is passed through unchanged.
 */
final class MmapFilter {

    static final int VERSION = 23;
    static final int CLIENT_PARAMETERS = 75;
    static final int KILL_SWITCH_TYPE = 3;
    static final int KILL_SWITCH_FIELD = 5;
    static final int PAGE_URL_FIELD = 2;
    /** An entry's version (fixed64); the app applies only entries that carry one. */
    static final int VERSION_FIELD = 2;
    /** {1: 3, 2: fixed64 1, 5: {}}: a kill switch without server or page URL. */
    static final byte[] EMPTY_KILL_SWITCH = {0x08, 0x03, 0x11, 1, 0, 0, 0, 0, 0, 0, 0, 0x2a, 0x00};
    private static final int MAX_PROTO = 8 * 1024 * 1024;

    private MmapFilter() {
    }

    /** Result of {@link #filter}: the new answer, or null to pass the original through, and what was seen. */
    static final class Result {
        byte[] body;
        int blocks;
        int killSwitches;
        String note = "";
        /** Layout only, for the log: block types and lengths, client-parameter entries' types and field numbers. */
        StringBuilder shape = new StringBuilder();
    }

    static Result filter(byte[] in) {
        Result r = new Result();
        try {
            if (in.length < 2 || (((in[0] & 0xff) << 8) | (in[1] & 0xff)) != VERSION) {
                r.note = "not a version-" + VERSION + " answer";
                return r;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
            out.write(in, 0, 2);
            int pos = 2;
            while (pos < in.length) {
                if (pos + 5 > in.length) {
                    r.note = "truncated block header";
                    return r;
                }
                int type = in[pos] & 0xff;
                int raw = ((in[pos + 1] & 0xff) << 24) | ((in[pos + 2] & 0xff) << 16) | ((in[pos + 3] & 0xff) << 8)
                        | (in[pos + 4] & 0xff);
                int len = Math.abs(raw);
                int start = pos + 5;
                if (len < 0 || len > in.length - start) {
                    r.note = "block type " + type + " overruns the answer";
                    return r;
                }
                r.blocks++;
                r.shape.append(type).append(raw < 0 ? "z" : "").append(':').append(len).append(' ');
                byte[] patched = null;
                if (type == CLIENT_PARAMETERS) {
                    byte[] proto = slice(in, start, start + len);
                    if (raw < 0) {
                        proto = gunzip(proto);
                    }
                    int[] count = new int[1];
                    r.shape.append(describe(proto, 0)).append(' ');
                    patched = clientParameters(proto, count);
                    r.killSwitches += count[0];
                }
                if (patched != null) {
                    out.write(type);
                    writeInt(out, patched.length);
                    out.write(patched, 0, patched.length);
                } else {
                    out.write(in, pos, 5 + len);
                }
                pos = start + len;
            }
            if (r.killSwitches > 0) {
                r.body = out.toByteArray();
            }
            return r;
        } catch (IOException e) {
            r.note = "unreadable client parameters";
            return r;
        } catch (RuntimeException e) {
            r.note = "unexpected answer layout";
            return r;
        }
    }

    /** Field numbers and wire types, nested two levels deep; varint values only for field 1 (the entry type). */
    static String describe(byte[] in, int depth) {
        StringBuilder sb = new StringBuilder("{");
        try {
            int[] pos = {0};
            while (pos[0] < in.length && sb.length() < 600) {
                long key = varint(in, pos);
                int field = (int) (key >>> 3);
                int wire = (int) (key & 7);
                sb.append(field).append('/').append(wire);
                if (wire == 0) {
                    long v = varint(in, pos);
                    if (field == 1) {
                        sb.append('=').append(v);
                    }
                } else if (wire == 2 && depth < 2) {
                    int len = length(in, pos);
                    byte[] sub = slice(in, pos[0], pos[0] + len);
                    pos[0] += len;
                    sb.append('[').append(len).append(']');
                    if (looksLikeMessage(sub)) {
                        sb.append(describe(sub, depth + 1));
                    }
                } else {
                    skip(in, pos, wire, field);
                }
                sb.append(' ');
            }
        } catch (RuntimeException e) {
            sb.append("!");
        }
        return sb.append('}').toString();
    }

    private static boolean looksLikeMessage(byte[] b) {
        try {
            int[] pos = {0};
            while (pos[0] < b.length) {
                long key = varint(b, pos);
                if ((key >>> 3) == 0) {
                    return false;
                }
                skip(b, pos, (int) (key & 7), (int) (key >>> 3));
            }
            return b.length > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The client parameters with each kill switch's page URL removed; null when there is none. */
    static byte[] clientParameters(byte[] in, int[] count) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        int[] pos = {0};
        while (pos[0] < in.length) {
            int start = pos[0];
            long key = varint(in, pos);
            if ((key >>> 3) == 1 && (key & 7) == 2) {
                int len = length(in, pos);
                int end = pos[0] + len;
                byte[] entry = slice(in, pos[0], end);
                pos[0] = end;
                byte[] replaced = entry(entry);
                if (replaced != null) {
                    count[0]++;
                    writeVarint(out, key);
                    writeVarint(out, replaced.length);
                    out.write(replaced, 0, replaced.length);
                    continue;
                }
                out.write(in, start, end - start);
                continue;
            }
            skip(in, pos, (int) (key & 7), (int) (key >>> 3));
            out.write(in, start, pos[0] - start);
        }
        return count[0] == 0 ? null : out.toByteArray();
    }

    /** One parameter entry; for a kill switch carrying a page URL, the entry without it, else null. */
    private static byte[] entry(byte[] in) {
        long type = -1;
        boolean versioned = false;
        int[] pos = {0};
        while (pos[0] < in.length) {
            long key = varint(in, pos);
            if ((key >>> 3) == 1 && (key & 7) == 0) {
                type = varint(in, pos);
            } else {
                versioned |= (key >>> 3) == VERSION_FIELD;
                skip(in, pos, (int) (key & 7), (int) (key >>> 3));
            }
        }
        if (type != KILL_SWITCH_TYPE) {
            return null;
        }
        if (!versioned) {
            // "Unchanged since your version": the app keeps the kill switch it cached earlier. Answer with an empty
            // one instead, which the app stores and which clears its saved page.
            return EMPTY_KILL_SWITCH.clone();
        }
        boolean removed = false;
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        pos[0] = 0;
        while (pos[0] < in.length) {
            int start = pos[0];
            long key = varint(in, pos);
            if ((key >>> 3) == KILL_SWITCH_FIELD && (key & 7) == 2) {
                int len = length(in, pos);
                int end = pos[0] + len;
                byte[] kill = slice(in, pos[0], end);
                pos[0] = end;
                byte[] without = without(kill, PAGE_URL_FIELD);
                if (without != null) {
                    removed = true;
                    writeVarint(out, key);
                    writeVarint(out, without.length);
                    out.write(without, 0, without.length);
                    continue;
                }
                out.write(in, start, end - start);
                continue;
            }
            skip(in, pos, (int) (key & 7), (int) (key >>> 3));
            out.write(in, start, pos[0] - start);
        }
        return removed ? out.toByteArray() : null;
    }

    /** The message without every occurrence of {@code field}; null when it has none. */
    static byte[] without(byte[] in, int field) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        boolean found = false;
        int[] pos = {0};
        while (pos[0] < in.length) {
            int start = pos[0];
            long key = varint(in, pos);
            skip(in, pos, (int) (key & 7), (int) (key >>> 3));
            if ((key >>> 3) == field) {
                found = true;
            } else {
                out.write(in, start, pos[0] - start);
            }
        }
        return found ? out.toByteArray() : null;
    }

    /** Reads a string field of a message (for tests and logging the kill switch's host only). */
    static String string(byte[] in, int field) {
        int[] pos = {0};
        while (pos[0] < in.length) {
            long key = varint(in, pos);
            if ((key >>> 3) == field && (key & 7) == 2) {
                int len = length(in, pos);
                try {
                    return new String(in, pos[0], len, "UTF-8");
                } catch (java.io.UnsupportedEncodingException e) {
                    throw new IllegalStateException(e);
                }
            }
            skip(in, pos, (int) (key & 7), (int) (key >>> 3));
        }
        return null;
    }

    static long varint(byte[] in, int[] pos) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= in.length) {
                throw new IllegalArgumentException("truncated varint");
            }
            int b = in[pos[0]++] & 0xff;
            v |= (long) (b & 0x7f) << shift;
            if (b < 0x80) {
                return v;
            }
        }
        throw new IllegalArgumentException("varint too long");
    }

    private static int length(byte[] in, int[] pos) {
        long len = varint(in, pos);
        if (len < 0 || len > in.length - pos[0]) {
            throw new IllegalArgumentException("length overruns the message");
        }
        return (int) len;
    }

    /** Skips one field's value; groups (wire types 3/4, used by the googlenav ProtoBuf) are skipped whole. */
    static void skip(byte[] in, int[] pos, int wire, int field) {
        switch (wire) {
            case 0:
                varint(in, pos);
                return;
            case 1:
                advance(in, pos, 8);
                return;
            case 2:
                advance(in, pos, length(in, pos));
                return;
            case 3:
                while (true) {
                    long key = varint(in, pos);
                    if ((key & 7) == 4) {
                        if ((key >>> 3) != field) {
                            throw new IllegalArgumentException("mismatched group end");
                        }
                        return;
                    }
                    skip(in, pos, (int) (key & 7), (int) (key >>> 3));
                }
            case 5:
                advance(in, pos, 4);
                return;
            default:
                throw new IllegalArgumentException("wire type " + wire);
        }
    }

    private static void advance(byte[] in, int[] pos, int n) {
        if (n < 0 || n > in.length - pos[0]) {
            throw new IllegalArgumentException("field overruns the message");
        }
        pos[0] += n;
    }

    static void writeVarint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7fL) != 0) {
            out.write((int) ((v & 0x7f) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }

    private static void writeInt(ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }

    private static byte[] slice(byte[] in, int from, int to) {
        byte[] b = new byte[to - from];
        System.arraycopy(in, from, b, 0, b.length);
        return b;
    }

    private static byte[] gunzip(byte[] in) throws IOException {
        InputStream z = new GZIPInputStream(new ByteArrayInputStream(in));
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(in.length * 4);
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_PROTO) {
                    throw new IOException("client parameters too large");
                }
            }
            return out.toByteArray();
        } finally {
            z.close();
        }
    }
}
