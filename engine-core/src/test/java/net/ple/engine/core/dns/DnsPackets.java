package net.ple.engine.core.dns;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Hand-made DNS responses for tests. Records may use a compression pointer to the question name (offset 12). */
final class DnsPackets {

    static final int QNAME_OFFSET = 12;

    private final ByteArrayOutputStream answers = new ByteArrayOutputStream();
    private int count;
    private final int id;
    private final String qname;
    private final int qtype;
    private int rcode;
    private boolean truncated;
    private boolean response = true;

    DnsPackets(int id, String qname, int qtype) {
        this.id = id;
        this.qname = qname;
        this.qtype = qtype;
    }

    /** Response matching an encoded query (same id and question). */
    static DnsPackets answering(byte[] query) throws Exception {
        DnsMessage q = DnsMessage.parse(query, query.length);
        return new DnsPackets(q.id(), q.questionName(), q.questionType());
    }

    DnsPackets rcode(int r) {
        rcode = r;
        return this;
    }

    DnsPackets truncated() {
        truncated = true;
        return this;
    }

    DnsPackets notResponse() {
        response = false;
        return this;
    }

    /** A record owned by the question name (via compression pointer). */
    DnsPackets a(String ip, long ttl) {
        return record(null, DnsMessage.TYPE_A, ttl, ipBytes(ip));
    }

    DnsPackets aFor(String owner, String ip, long ttl) {
        return record(owner, DnsMessage.TYPE_A, ttl, ipBytes(ip));
    }

    DnsPackets aaaa(String owner, byte[] addr16, long ttl) {
        return record(owner, DnsMessage.TYPE_AAAA, ttl, addr16);
    }

    DnsPackets cname(String owner, String target, long ttl) {
        ByteArrayOutputStream rd = new ByteArrayOutputStream();
        name(rd, target);
        return record(owner, DnsMessage.TYPE_CNAME, ttl, rd.toByteArray());
    }

    /** Raw record; owner {@code null} = pointer to the question name. */
    DnsPackets record(String owner, int type, long ttl, byte[] rdata) {
        if (owner == null) {
            answers.write(0xc0);
            answers.write(QNAME_OFFSET);
        } else {
            name(answers, owner);
        }
        u16(answers, type);
        u16(answers, DnsMessage.CLASS_IN);
        u32(answers, ttl);
        u16(answers, rdata.length);
        answers.write(rdata, 0, rdata.length);
        count++;
        return this;
    }

    byte[] build() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        u16(out, id);
        int flags = (response ? 0x8000 : 0) | 0x0100 | 0x0080 | (truncated ? 0x0200 : 0) | (rcode & 0xf);
        u16(out, flags);
        u16(out, 1);
        u16(out, count);
        u16(out, 0);
        u16(out, 0);
        name(out, qname);
        u16(out, qtype);
        u16(out, DnsMessage.CLASS_IN);
        byte[] a = answers.toByteArray();
        out.write(a, 0, a.length);
        return out.toByteArray();
    }

    static void name(ByteArrayOutputStream out, String name) {
        for (String label : name.split("\\.")) {
            byte[] b = label.getBytes(StandardCharsets.US_ASCII);
            out.write(b.length);
            out.write(b, 0, b.length);
        }
        out.write(0);
    }

    static byte[] ipBytes(String ip) {
        String[] p = ip.split("\\.");
        return new byte[] {(byte) Integer.parseInt(p[0]), (byte) Integer.parseInt(p[1]),
            (byte) Integer.parseInt(p[2]), (byte) Integer.parseInt(p[3])};
    }

    static void u16(ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xff);
        out.write(v & 0xff);
    }

    static void u32(ByteArrayOutputStream out, long v) {
        u16(out, (int) (v >>> 16));
        u16(out, (int) v);
    }
}
