package net.ple.engine.core.vpn;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * IPv4 / UDP / TCP packet codec for the userspace stack: field access, header construction and Internet checksums
 * (RFC 791, 768, 793, 1071). Only what the VPN mode needs: no IP options are generated, fragments are not
 * reassembled (the parser rejects them).
 */
final class Packets {

    static final int PROTO_TCP = 6;
    static final int PROTO_UDP = 17;

    static final int FIN = 0x01;
    static final int SYN = 0x02;
    static final int RST = 0x04;
    static final int PSH = 0x08;
    static final int ACK = 0x10;

    static final int IP_HEADER = 20;
    static final int UDP_HEADER = 8;
    static final int TCP_HEADER = 20;

    private static final AtomicInteger IP_ID = new AtomicInteger(1);

    private Packets() {
    }

    static int u8(byte[] b, int o) {
        return b[o] & 0xff;
    }

    static int u16(byte[] b, int o) {
        return ((b[o] & 0xff) << 8) | (b[o + 1] & 0xff);
    }

    static long u32(byte[] b, int o) {
        return ((long) u16(b, o) << 16) | u16(b, o + 2);
    }

    static void put16(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 8);
        b[o + 1] = (byte) v;
    }

    static void put32(byte[] b, int o, long v) {
        put16(b, o, (int) (v >>> 16));
        put16(b, o + 2, (int) v);
    }

    /** Adds the 16-bit big-endian words of {@code b[off, off+len)} to {@code acc} (odd trailing byte padded). */
    static long sum(byte[] b, int off, int len, long acc) {
        int i = off;
        int end = off + len;
        while (i + 1 < end) {
            acc += u16(b, i);
            i += 2;
        }
        if (i < end) {
            acc += (b[i] & 0xff) << 8;
        }
        return acc;
    }

    /** One's-complement fold of a sum into a 16-bit checksum. */
    static int fold(long s) {
        while ((s >>> 16) != 0) {
            s = (s & 0xffff) + (s >>> 16);
        }
        return (int) (~s) & 0xffff;
    }

    /** Parsed view of an IPv4 packet. */
    static final class Ip {
        byte[] buf;
        int protocol;
        final byte[] src = new byte[4];
        final byte[] dst = new byte[4];
        int payloadOff;
        int payloadLen;

        /**
         * @return the view, or {@code null} for anything that is not a complete, unfragmented IPv4 packet with a
         *         correct header checksum
         */
        static Ip parse(byte[] b, int n) {
            if (n < IP_HEADER || ((b[0] >>> 4) & 0x0f) != 4) {
                return null;
            }
            int ihl = (b[0] & 0x0f) * 4;
            int total = u16(b, 2);
            if (ihl < IP_HEADER || total < ihl || total > n) {
                return null;
            }
            int fragment = u16(b, 6);
            if ((fragment & 0x2000) != 0 || (fragment & 0x1fff) != 0) {
                return null; // more-fragments flag or a non-zero offset: not supported
            }
            if (fold(sum(b, 0, ihl, 0)) != 0) {
                return null;
            }
            Ip ip = new Ip();
            ip.buf = b;
            ip.protocol = u8(b, 9);
            System.arraycopy(b, 12, ip.src, 0, 4);
            System.arraycopy(b, 16, ip.dst, 0, 4);
            ip.payloadOff = ihl;
            ip.payloadLen = total - ihl;
            return ip;
        }
    }

    /** Fills an IPv4 header (no options, DF set, TTL 64) in front of {@code payloadLen} bytes already in place. */
    private static void ipHeader(byte[] p, byte[] src, byte[] dst, int protocol, int payloadLen) {
        p[0] = 0x45;
        p[1] = 0;
        put16(p, 2, IP_HEADER + payloadLen);
        put16(p, 4, IP_ID.incrementAndGet() & 0xffff);
        put16(p, 6, 0x4000);
        p[8] = 64;
        p[9] = (byte) protocol;
        p[10] = 0;
        p[11] = 0;
        System.arraycopy(src, 0, p, 12, 4);
        System.arraycopy(dst, 0, p, 16, 4);
        put16(p, 10, fold(sum(p, 0, IP_HEADER, 0)));
    }

    /** Pseudo-header sum for TCP/UDP checksums. */
    private static long pseudo(byte[] src, byte[] dst, int protocol, int length) {
        long s = sum(src, 0, 4, 0);
        s = sum(dst, 0, 4, s);
        return s + protocol + length;
    }

    /** Complete IPv4/UDP packet. */
    static byte[] udp(byte[] src, byte[] dst, int srcPort, int dstPort, byte[] data, int off, int len) {
        int seg = UDP_HEADER + len;
        byte[] p = new byte[IP_HEADER + seg];
        int u = IP_HEADER;
        put16(p, u, srcPort);
        put16(p, u + 2, dstPort);
        put16(p, u + 4, seg);
        System.arraycopy(data, off, p, u + UDP_HEADER, len);
        int c = fold(sum(p, u, seg, pseudo(src, dst, PROTO_UDP, seg)));
        put16(p, u + 6, c == 0 ? 0xffff : c);
        ipHeader(p, src, dst, PROTO_UDP, seg);
        return p;
    }

    /**
     * Complete IPv4/TCP packet.
     *
     * @param mss MSS option value to include (SYN segments), or 0 for none
     */
    static byte[] tcp(byte[] src, byte[] dst, int srcPort, int dstPort, long seq, long ack, int flags, int window,
            int mss, byte[] data, int off, int len) {
        int opt = mss > 0 ? 4 : 0;
        int hdr = TCP_HEADER + opt;
        int seg = hdr + len;
        byte[] p = new byte[IP_HEADER + seg];
        int t = IP_HEADER;
        put16(p, t, srcPort);
        put16(p, t + 2, dstPort);
        put32(p, t + 4, seq & 0xffffffffL);
        put32(p, t + 8, ack & 0xffffffffL);
        p[t + 12] = (byte) ((hdr / 4) << 4);
        p[t + 13] = (byte) flags;
        put16(p, t + 14, window);
        if (mss > 0) {
            p[t + 20] = 2;
            p[t + 21] = 4;
            put16(p, t + 22, mss);
        }
        if (len > 0) {
            System.arraycopy(data, off, p, t + hdr, len);
        }
        put16(p, t + 16, fold(sum(p, t, seg, pseudo(src, dst, PROTO_TCP, seg))));
        ipHeader(p, src, dst, PROTO_TCP, seg);
        return p;
    }

    /** True if the TCP or UDP checksum of a parsed packet is correct (a UDP checksum of 0 means "none"). */
    static boolean transportChecksumOk(Ip ip) {
        if (ip.protocol == PROTO_UDP && ip.payloadLen >= UDP_HEADER && u16(ip.buf, ip.payloadOff + 6) == 0) {
            return true;
        }
        return fold(sum(ip.buf, ip.payloadOff, ip.payloadLen, pseudo(ip.src, ip.dst, ip.protocol, ip.payloadLen)))
                == 0;
    }

    /** MSS option value of a TCP header, or 0. */
    static int mssOption(byte[] b, int tcpOff, int headerLen) {
        int i = tcpOff + TCP_HEADER;
        int end = tcpOff + headerLen;
        while (i < end) {
            int kind = u8(b, i);
            if (kind == 0) {
                break;
            }
            if (kind == 1) {
                i++;
                continue;
            }
            if (i + 1 >= end) {
                break;
            }
            int l = u8(b, i + 1);
            if (l < 2 || i + l > end) {
                break;
            }
            if (kind == 2 && l == 4) {
                return u16(b, i + 2);
            }
            i += l;
        }
        return 0;
    }

    /** {@code a < b} in 32-bit sequence space. */
    static boolean seqLt(long a, long b) {
        return (int) (a - b) < 0;
    }

    static boolean seqLe(long a, long b) {
        return (int) (a - b) <= 0;
    }

    static long seqAdd(long a, long n) {
        return (a + n) & 0xffffffffL;
    }

    static String ip(byte[] a) {
        return (a[0] & 0xff) + "." + (a[1] & 0xff) + "." + (a[2] & 0xff) + "." + (a[3] & 0xff);
    }
}
