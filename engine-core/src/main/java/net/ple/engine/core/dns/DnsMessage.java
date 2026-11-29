package net.ple.engine.core.dns;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Minimal DNS wire format (RFC 1035) for stub resolution: builds single-question queries and parses responses
 * with name compression. Every read is bounds-checked; compression loops and oversized names are rejected.
 */
public final class DnsMessage {

    public static final int TYPE_A = 1;
    public static final int TYPE_CNAME = 5;
    public static final int TYPE_AAAA = 28;
    public static final int CLASS_IN = 1;

    public static final int RCODE_NOERROR = 0;
    public static final int RCODE_NXDOMAIN = 3;

    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_POINTER_JUMPS = 32;

    /** One resource record from the answer section. */
    public static final class Record {
        private final String name;
        private final int type;
        private final long ttlSeconds;
        private final byte[] address;
        private final String target;

        Record(String name, int type, long ttlSeconds, byte[] address, String target) {
            this.name = name;
            this.type = type;
            this.ttlSeconds = ttlSeconds;
            this.address = address;
            this.target = target;
        }

        /** Owner name, lower case, without trailing dot. */
        public String name() {
            return name;
        }

        public int type() {
            return type;
        }

        public long ttlSeconds() {
            return ttlSeconds;
        }

        /** 4 or 16 address bytes for A/AAAA, otherwise {@code null}. */
        public byte[] address() {
            return address == null ? null : address.clone();
        }

        /** CNAME target, otherwise {@code null}. */
        public String target() {
            return target;
        }
    }

    private final int id;
    private final boolean response;
    private final boolean truncated;
    private final int rcode;
    private final String questionName;
    private final int questionType;
    private final List<Record> answers;

    private DnsMessage(int id, boolean response, boolean truncated, int rcode, String questionName, int questionType,
            List<Record> answers) {
        this.id = id;
        this.response = response;
        this.truncated = truncated;
        this.rcode = rcode;
        this.questionName = questionName;
        this.questionType = questionType;
        this.answers = answers;
    }

    public int id() {
        return id;
    }

    public boolean isResponse() {
        return response;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public int rcode() {
        return rcode;
    }

    /** Question name, lower case, without trailing dot; {@code null} if the message had no question. */
    public String questionName() {
        return questionName;
    }

    public int questionType() {
        return questionType;
    }

    public List<Record> answers() {
        return answers;
    }

    /**
     * Encodes a recursive query (RD=1) with one question of class IN.
     *
     * @throws IllegalArgumentException for names that are not valid DNS names
     */
    public static byte[] query(int id, String name, int type) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(32 + name.length());
        u16(out, id & 0xffff);
        u16(out, 0x0100); // RD
        u16(out, 1); // QDCOUNT
        u16(out, 0);
        u16(out, 0);
        u16(out, 0);
        writeName(out, name);
        u16(out, type);
        u16(out, CLASS_IN);
        return out.toByteArray();
    }

    private static void writeName(ByteArrayOutputStream out, String name) {
        String n = (name.endsWith(".") ? name.substring(0, name.length() - 1) : name).toLowerCase(Locale.US);
        if (n.length() == 0 || n.length() > 253) {
            throw new IllegalArgumentException("Invalid DNS name length: " + name);
        }
        int start = 0;
        while (start <= n.length()) {
            int dot = n.indexOf('.', start);
            int end = dot < 0 ? n.length() : dot;
            int len = end - start;
            if (len == 0 || len > 63) {
                throw new IllegalArgumentException("Invalid DNS label in: " + name);
            }
            out.write(len);
            for (int i = start; i < end; i++) {
                char c = n.charAt(i);
                if (c <= ' ' || c >= 127) {
                    throw new IllegalArgumentException("Non-ASCII DNS name (use punycode): " + name);
                }
                out.write(c);
            }
            if (dot < 0) {
                break;
            }
            start = dot + 1;
        }
        out.write(0);
    }

    /**
     * Parses a message.
     *
     * @throws DnsFormatException if the message is malformed or truncated mid-record
     */
    public static DnsMessage parse(byte[] buf, int length) throws DnsFormatException {
        if (length > buf.length) {
            throw new DnsFormatException("length exceeds buffer");
        }
        Reader r = new Reader(buf, length);
        int id = r.u16();
        int flags = r.u16();
        int qd = r.u16();
        int an = r.u16();
        r.u16(); // NSCOUNT (ignored)
        r.u16(); // ARCOUNT (ignored)
        boolean response = (flags & 0x8000) != 0;
        boolean truncated = (flags & 0x0200) != 0;
        int rcode = flags & 0x000f;
        if (qd > 1) {
            throw new DnsFormatException("more than one question");
        }
        String qname = null;
        int qtype = 0;
        if (qd == 1) {
            qname = r.name();
            qtype = r.u16();
            r.u16(); // QCLASS
        }
        List<Record> answers = new ArrayList<Record>(Math.min(an, 64));
        for (int i = 0; i < an; i++) {
            String name = r.name();
            int type = r.u16();
            int cls = r.u16();
            long ttl = r.u32();
            int rdlen = r.u16();
            int rdStart = r.pos;
            r.require(rdlen);
            if (ttl > 0x7fffffffL) {
                ttl = 0; // RFC 2181 §8: treat as zero
            }
            if (cls == CLASS_IN && type == TYPE_A) {
                if (rdlen != 4) {
                    throw new DnsFormatException("A record with rdlength " + rdlen);
                }
                answers.add(new Record(name, type, ttl, r.bytes(4), null));
            } else if (cls == CLASS_IN && type == TYPE_AAAA) {
                if (rdlen != 16) {
                    throw new DnsFormatException("AAAA record with rdlength " + rdlen);
                }
                answers.add(new Record(name, type, ttl, r.bytes(16), null));
            } else if (cls == CLASS_IN && type == TYPE_CNAME) {
                String target = r.name();
                if (r.pos != rdStart + rdlen) {
                    throw new DnsFormatException("CNAME rdata length mismatch");
                }
                answers.add(new Record(name, type, ttl, null, target));
            }
            r.pos = rdStart + rdlen;
        }
        return new DnsMessage(id, response, truncated, rcode, qname, qtype, Collections.unmodifiableList(answers));
    }

    private static void u16(ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xff);
        out.write(v & 0xff);
    }

    private static final class Reader {
        final byte[] b;
        final int limit;
        int pos;

        Reader(byte[] b, int limit) {
            this.b = b;
            this.limit = limit;
        }

        void require(int n) throws DnsFormatException {
            if (n < 0 || pos + n > limit) {
                throw new DnsFormatException("message truncated at offset " + pos);
            }
        }

        int u8At(int p) throws DnsFormatException {
            if (p >= limit) {
                throw new DnsFormatException("read past end at offset " + p);
            }
            return b[p] & 0xff;
        }

        int u16() throws DnsFormatException {
            require(2);
            int v = ((b[pos] & 0xff) << 8) | (b[pos + 1] & 0xff);
            pos += 2;
            return v;
        }

        long u32() throws DnsFormatException {
            require(4);
            long v = ((long) (b[pos] & 0xff) << 24) | ((b[pos + 1] & 0xff) << 16) | ((b[pos + 2] & 0xff) << 8)
                    | (b[pos + 3] & 0xff);
            pos += 4;
            return v;
        }

        byte[] bytes(int n) throws DnsFormatException {
            require(n);
            byte[] out = new byte[n];
            System.arraycopy(b, pos, out, 0, n);
            pos += n;
            return out;
        }

        /** Reads a possibly compressed name; advances {@code pos} past the in-place part only. */
        String name() throws DnsFormatException {
            StringBuilder sb = new StringBuilder();
            int p = pos;
            int jumps = 0;
            int afterFirstPointer = -1;
            while (true) {
                int len = u8At(p);
                if ((len & 0xc0) == 0xc0) {
                    int target = ((len & 0x3f) << 8) | u8At(p + 1);
                    if (afterFirstPointer < 0) {
                        afterFirstPointer = p + 2;
                    }
                    // Pointers must point strictly backwards (RFC 1035 §4.1.4: to a prior occurrence); this
                    // also makes loops impossible, the jump limit is a second guard.
                    if (++jumps > MAX_POINTER_JUMPS || target >= p) {
                        throw new DnsFormatException("bad compression pointer at offset " + p);
                    }
                    p = target;
                    continue;
                }
                if ((len & 0xc0) != 0) {
                    throw new DnsFormatException("unsupported label type at offset " + p);
                }
                if (len == 0) {
                    p++;
                    break;
                }
                if (p + 1 + len > limit) {
                    throw new DnsFormatException("label past end at offset " + p);
                }
                if (sb.length() > 0) {
                    sb.append('.');
                }
                for (int i = 0; i < len; i++) {
                    sb.append((char) (b[p + 1 + i] & 0xff));
                }
                if (sb.length() > MAX_NAME_LENGTH) {
                    throw new DnsFormatException("name too long");
                }
                p += 1 + len;
            }
            pos = afterFirstPointer >= 0 ? afterFirstPointer : p;
            return sb.toString().toLowerCase(Locale.US);
        }
    }
}
