package net.ple.engine.core.vpn;

import java.util.Locale;

/**
 * Minimal DNS wire handling for the VPN's fake DNS server: parses the single question of a query and builds answers
 * (RFC 1035 §4.1). Queries it cannot parse are forwarded unchanged by the caller.
 */
final class DnsResponder {

    static final int TYPE_A = 1;
    static final int TYPE_AAAA = 28;
    static final int CLASS_IN = 1;
    static final int TTL_SECONDS = 60;
    static final int RCODE_OK = 0;
    static final int RCODE_SERVFAIL = 2;

    /** Parsed question of a query. */
    static final class Query {
        int id;
        int flags;
        String name;
        int type;
        int qclass;
        /** End offset (exclusive) of the question section, relative to the message start. */
        int questionEnd;
    }

    private DnsResponder() {
    }

    /** @return the query, or {@code null} if this is not a plain single-question query */
    static Query parse(byte[] b, int off, int len) {
        if (len < 12) {
            return null;
        }
        int flags = Packets.u16(b, off + 2);
        if ((flags & 0x8000) != 0 || Packets.u16(b, off + 4) != 1) {
            return null; // a response, or not exactly one question
        }
        StringBuilder name = new StringBuilder();
        int i = off + 12;
        int end = off + len;
        while (true) {
            if (i >= end) {
                return null;
            }
            int l = b[i] & 0xff;
            if (l == 0) {
                i++;
                break;
            }
            if ((l & 0xc0) != 0 || i + 1 + l > end || name.length() + l + 1 > 254) {
                return null; // compression pointers never appear in a query's question
            }
            if (name.length() > 0) {
                name.append('.');
            }
            for (int k = 0; k < l; k++) {
                name.append((char) (b[i + 1 + k] & 0xff));
            }
            i += 1 + l;
        }
        if (i + 4 > end) {
            return null;
        }
        Query q = new Query();
        q.id = Packets.u16(b, off);
        q.flags = flags;
        q.name = name.toString().toLowerCase(Locale.US);
        q.type = Packets.u16(b, i);
        q.qclass = Packets.u16(b, i + 2);
        q.questionEnd = i + 4 - off;
        return q;
    }

    /**
     * Response to {@code q}: echoes the question, adds one A record if {@code address} is given.
     *
     * @param address IPv4 address for an A answer, or {@code null} for an empty answer section
     */
    static byte[] answer(byte[] query, int off, Query q, byte[] address, int rcode) {
        int answerLen = address != null ? 16 : 0;
        byte[] r = new byte[q.questionEnd + answerLen];
        System.arraycopy(query, off, r, 0, q.questionEnd);
        // QR=1; keep opcode and RD; AA=1 for our own answers; RA=1; rcode.
        int aa = rcode == RCODE_OK ? 0x0400 : 0;
        Packets.put16(r, 2, 0x8000 | (q.flags & 0x7800) | aa | (q.flags & 0x0100) | 0x0080 | (rcode & 0x0f));
        Packets.put16(r, 4, 1);
        Packets.put16(r, 6, address != null ? 1 : 0);
        Packets.put16(r, 8, 0);
        Packets.put16(r, 10, 0);
        if (address != null) {
            int a = q.questionEnd;
            Packets.put16(r, a, 0xc00c);
            Packets.put16(r, a + 2, TYPE_A);
            Packets.put16(r, a + 4, CLASS_IN);
            Packets.put32(r, a + 6, TTL_SECONDS);
            Packets.put16(r, a + 10, 4);
            System.arraycopy(address, 0, r, a + 12, 4);
        }
        return r;
    }
}
