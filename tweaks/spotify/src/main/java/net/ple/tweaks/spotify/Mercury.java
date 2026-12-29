package net.ple.tweaks.spotify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** One "Mercury" (hermes) message: a small header with a uri and status, and any number of payload parts. */
final class Mercury {
    static final int REQUEST = 0xb2;
    static final int SUBSCRIBE = 0xb3;
    static final int UNSUBSCRIBE = 0xb4;
    static final int EVENT = 0xb5;
    /** Payload per packet; the protocol ends at 65535 bytes with everything around it. */
    private static final int PACKET = 60000;

    byte[] seq;
    int flags;
    String uri = "";
    String method = "";
    String contentType = "";
    final List<byte[]> parts = new ArrayList<byte[]>();

    static Mercury parse(byte[] b) throws IOException {
        Mercury m = new Mercury();
        try {
            int seqLen = Bytes.u16(b, 0);
            m.seq = Bytes.slice(b, 2, seqLen);
            int p = 2 + seqLen;
            m.flags = b[p++] & 0xff;
            int count = Bytes.u16(b, p);
            p += 2;
            for (int i = 0; i < count; i++) {
                int len = Bytes.u16(b, p);
                m.parts.add(Bytes.slice(b, p + 2, len));
                p += 2 + len;
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("bad mercury packet");
        }
        if (!m.parts.isEmpty()) {
            Proto.Msg h = Proto.parse(m.parts.remove(0));
            m.uri = h.str(1);
            m.contentType = h.str(2);
            m.method = h.str(3);
        }
        return m;
    }

    static List<byte[]> reply(byte[] seq, Reply r, String uri) {
        Proto header = new Proto().str(1, uri);
        if (r.contentType != null) {
            header.str(2, r.contentType);
        }
        header.snum(4, r.status);
        for (String[] f : r.fields) {
            header.msg(6, new Proto().str(1, f[0]).bytes(2, Bytes.utf8(f[1])));
        }
        return frames(seq, header.build(), r.parts);
    }

    /** Several packets when the answer does not fit in one: a part may go on in the next packet (flag 2). */
    private static List<byte[]> frames(byte[] seq, byte[] header, List<byte[]> parts) {
        List<byte[]> packets = new ArrayList<byte[]>();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        put(o, header);
        int count = 1;
        for (byte[] p : parts) {
            int at = 0;
            do {
                if (o.size() > PACKET - 1024) {
                    packets.add(frame(seq, at > 0 ? 2 : 0, count, o));
                    count = 0;
                }
                int n = Math.min(p.length - at, PACKET - o.size());
                put(o, Bytes.slice(p, at, n));
                count++;
                at += n;
                if (at < p.length) {
                    packets.add(frame(seq, 2, count, o));
                    count = 0;
                }
            } while (at < p.length);
        }
        packets.add(frame(seq, 1, count, o));
        return packets;
    }

    private static byte[] frame(byte[] seq, int flags, int count, ByteArrayOutputStream parts) {
        byte[] p = Bytes.concat(Bytes.be16(seq.length), seq, new byte[] {(byte) flags}, Bytes.be16(count),
                parts.toByteArray());
        parts.reset();
        return p;
    }

    private static void put(ByteArrayOutputStream o, byte[] b) {
        o.write(b.length >> 8);
        o.write(b.length);
        o.write(b, 0, b.length);
    }

    /** What a handler answers. */
    static final class Reply {
        final int status;
        final String contentType;
        final List<byte[]> parts = new ArrayList<byte[]>();
        final List<String[]> fields = new ArrayList<String[]>();

        Reply(int status, String contentType) {
            this.status = status;
            this.contentType = contentType;
        }

        static Reply ok(String contentType, byte[] body) {
            Reply r = new Reply(200, contentType);
            r.parts.add(body);
            return r;
        }

        static Reply notFound() {
            return new Reply(404, null);
        }

        Reply field(String key, String value) {
            fields.add(new String[] {key, value});
            return this;
        }
    }
}
