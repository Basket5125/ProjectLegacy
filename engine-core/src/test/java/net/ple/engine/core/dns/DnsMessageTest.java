package net.ple.engine.core.dns;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DnsMessageTest {

    @Test
    void encodesQueryLikeDig() {
        // Header id=0x1234, RD, 1 question; "example.com" A IN.
        byte[] q = DnsMessage.query(0x1234, "Example.com.", DnsMessage.TYPE_A);
        assertEquals("123401000001000000000000076578616d706c6503636f6d0000010001", HexFormat.of().formatHex(q));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", "a..b", "ąę.pl", "x y.com"})
    void rejectsInvalidQueryNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> DnsMessage.query(1, name, DnsMessage.TYPE_A));
    }

    @Test
    void rejectsLongLabel() {
        assertThrows(IllegalArgumentException.class,
                () -> DnsMessage.query(1, "a".repeat(64) + ".com", DnsMessage.TYPE_A));
    }

    @Test
    void parsesCompressedAnswersAndCnameChain() throws Exception {
        byte[] r = new DnsPackets(7, "www.example.com", DnsMessage.TYPE_A)
                .record(null, DnsMessage.TYPE_CNAME, 300, cnameRdata("edge.cdn.net"))
                .aFor("edge.cdn.net", "93.184.216.34", 60)
                .build();
        DnsMessage m = DnsMessage.parse(r, r.length);
        assertEquals(7, m.id());
        assertTrue(m.isResponse());
        assertEquals("www.example.com", m.questionName());
        assertEquals(2, m.answers().size());
        assertEquals("www.example.com", m.answers().get(0).name());
        assertEquals("edge.cdn.net", m.answers().get(0).target());
        assertArrayEquals(new byte[] {93, (byte) 184, (byte) 216, 34}, m.answers().get(1).address());
        assertEquals(60, m.answers().get(1).ttlSeconds());
    }

    @Test
    void flagsAndRcode() throws Exception {
        byte[] r = new DnsPackets(1, "x.com", 1).truncated().rcode(DnsMessage.RCODE_NXDOMAIN).build();
        DnsMessage m = DnsMessage.parse(r, r.length);
        assertTrue(m.isTruncated());
        assertEquals(DnsMessage.RCODE_NXDOMAIN, m.rcode());
    }

    @Test
    void ignoresUnknownRecordTypes() throws Exception {
        byte[] r = new DnsPackets(1, "x.com", 1).record(null, 16, 60, new byte[] {3, 'a', 'b', 'c'})
                .a("1.2.3.4", 60).build();
        assertEquals(1, DnsMessage.parse(r, r.length).answers().size());
    }

    @Test
    void hugeTtlTreatedAsZero() throws Exception {
        byte[] r = new DnsPackets(1, "x.com", 1).a("1.2.3.4", 0x80000000L).build();
        assertEquals(0, DnsMessage.parse(r, r.length).answers().get(0).ttlSeconds());
    }

    @Test
    void rejectsCompressionLoopAndForwardPointer() {
        byte[] r = new DnsPackets(1, "x.com", 1).a("1.2.3.4", 60).build();
        // Answer owner pointer (at offset 12 + 7 + 4 = 23) → make it point at itself.
        int ptrAt = 12 + 7 + 4;
        byte[] loop = r.clone();
        loop[ptrAt + 1] = (byte) ptrAt;
        assertThrows(DnsFormatException.class, () -> DnsMessage.parse(loop, loop.length));
        byte[] forward = r.clone();
        forward[ptrAt + 1] = (byte) (ptrAt + 5);
        assertThrows(DnsFormatException.class, () -> DnsMessage.parse(forward, forward.length));
    }

    @Test
    void rejectsBadRdataLength() {
        byte[] r = new DnsPackets(1, "x.com", 1).record(null, DnsMessage.TYPE_A, 60, new byte[] {1, 2, 3}).build();
        assertThrows(DnsFormatException.class, () -> DnsMessage.parse(r, r.length));
    }

    @Test
    void rejectsEveryTruncation() {
        byte[] r = new DnsPackets(1, "www.example.com", 1).cname("www.example.com", "a.b.c", 1)
                .aFor("a.b.c", "1.2.3.4", 1).build();
        for (int len = 0; len < r.length; len++) {
            byte[] cut = Arrays.copyOf(r, len);
            final int l = len;
            assertThrows(DnsFormatException.class, () -> DnsMessage.parse(cut, l), "length " + len);
        }
    }

    @Test
    void randomGarbageNeverEscapesAsRuntimeException() {
        Random rnd = new Random(42);
        for (int i = 0; i < 20000; i++) {
            byte[] b = new byte[rnd.nextInt(80)];
            rnd.nextBytes(b);
            try {
                DnsMessage.parse(b, b.length);
            } catch (DnsFormatException expected) {
                // fine
            }
        }
    }

    private static byte[] cnameRdata(String target) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        DnsPackets.name(out, target);
        return out.toByteArray();
    }
}
