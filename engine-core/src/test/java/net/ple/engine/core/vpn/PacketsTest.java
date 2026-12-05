package net.ple.engine.core.vpn;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PacketsTest {

    private static final byte[] A = {10, 111, 0, 1};
    private static final byte[] B = {10, 112, 0, 1};

    @Test
    void ipv4HeaderChecksumMatchesKnownVector() {
        // Classic example (RFC 1071 style): checksum of this header is 0xB861.
        byte[] h = hex("450000730000400040110000c0a80001c0a800c7");
        assertEquals(0xB861, Packets.fold(Packets.sum(h, 0, 20, 0)));
    }

    @Test
    void udpRoundTrip() {
        byte[] data = "hello".getBytes(StandardCharsets.US_ASCII);
        byte[] p = Packets.udp(A, B, 5353, 53, data, 0, data.length);
        Packets.Ip ip = Packets.Ip.parse(p, p.length);
        assertNotNull(ip);
        assertEquals(Packets.PROTO_UDP, ip.protocol);
        assertTrue(Packets.transportChecksumOk(ip));
        assertArrayEquals(A, ip.src);
        assertArrayEquals(B, ip.dst);
        assertEquals(53, Packets.u16(p, ip.payloadOff + 2));
        p[p.length - 1] ^= 1;
        assertFalse(Packets.transportChecksumOk(Packets.Ip.parse(p, p.length)));
    }

    @Test
    void tcpRoundTripWithMss() {
        byte[] data = new byte[333];
        byte[] p = Packets.tcp(A, B, 40000, 443, 0xfffffff0L, 7, Packets.SYN, 65535, 1360, data, 0, 0);
        Packets.Ip ip = Packets.Ip.parse(p, p.length);
        assertNotNull(ip);
        assertTrue(Packets.transportChecksumOk(ip));
        assertEquals(0xfffffff0L, Packets.u32(p, ip.payloadOff + 4));
        assertEquals(1360, Packets.mssOption(p, ip.payloadOff, 24));
        byte[] d = Packets.tcp(A, B, 40000, 443, 1, 2, Packets.ACK, 100, 0, data, 0, data.length);
        Packets.Ip dip = Packets.Ip.parse(d, d.length);
        assertTrue(Packets.transportChecksumOk(dip));
        assertEquals(20 + data.length, dip.payloadLen);
    }

    @Test
    void rejectsFragmentsBadChecksumAndIpv6() {
        byte[] p = Packets.udp(A, B, 1, 2, new byte[4], 0, 4);
        byte[] frag = p.clone();
        frag[6] = 0x20; // more fragments
        assertNull(Packets.Ip.parse(frag, frag.length));
        byte[] bad = p.clone();
        bad[8] = 1; // TTL changed, header checksum now wrong
        assertNull(Packets.Ip.parse(bad, bad.length));
        byte[] v6 = p.clone();
        v6[0] = 0x60;
        assertNull(Packets.Ip.parse(v6, v6.length));
        assertNull(Packets.Ip.parse(p, 10));
    }

    @Test
    void sequenceArithmeticWraps() {
        assertTrue(Packets.seqLt(0xfffffff0L, 5));
        assertFalse(Packets.seqLt(5, 0xfffffff0L));
        assertEquals(4, Packets.seqAdd(0xfffffffeL, 6));
        assertEquals(0xffffffffL, Packets.seqAdd(0, -1));
    }

    @Test
    void dnsQueryParseAndAnswer() {
        byte[] q = net.ple.engine.core.dns.DnsMessage.query(0x1234, "Api.Example.com", DnsResponder.TYPE_A);
        DnsResponder.Query parsed = DnsResponder.parse(q, 0, q.length);
        assertNotNull(parsed);
        assertEquals("api.example.com", parsed.name);
        assertEquals(0x1234, parsed.id);
        byte[] r = DnsResponder.answer(q, 0, parsed, B, DnsResponder.RCODE_OK);
        assertEquals(0x1234, Packets.u16(r, 0));
        assertEquals(1, Packets.u16(r, 6));
        assertArrayEquals(B, java.util.Arrays.copyOfRange(r, r.length - 4, r.length));
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
