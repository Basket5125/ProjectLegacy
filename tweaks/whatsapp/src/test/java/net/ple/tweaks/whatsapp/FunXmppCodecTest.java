package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.ple.tweaks.whatsapp.funxmpp.FunXmppException;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppReader;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter;
import net.ple.tweaks.whatsapp.funxmpp.Node;

class FunXmppCodecTest {

    private static Node roundTrip(Node node) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        new FunXmppWriter(bos).writeNode(node);
        FunXmppReader r = new FunXmppReader(new ByteArrayInputStream(bos.toByteArray()));
        return r.readNode();
    }

    private static void assertSame(Node a, Node b) {
        assertEquals(a.tag(), b.tag());
        assertEquals(a.attributes(), b.attributes());
        assertEquals(a.children().size(), b.children().size());
        for (int i = 0; i < a.children().size(); i++) {
            assertSame(a.children().get(i), b.children().get(i));
        }
        if (a.data() == null || a.data().length == 0) {
            if (b.data() != null) {
                assertEquals(0, b.data().length);
            }
        } else {
            assertArrayEquals(a.data(), b.data());
        }
    }

    @Test
    void emptyNodeRoundTrips() throws Exception {
        assertSame(Node.of("ping"), roundTrip(Node.of("ping")));
    }

    @Test
    void dictionaryTokensRoundTrip() throws Exception {
        // tag + attrs all come from the primary dictionary (single-byte tokens).
        Node n = new Node("message", null, null, null)
                .setAttr("from", "s.whatsapp.net")
                .setAttr("type", "chat");
        assertSame(n, roundTrip(n));
    }

    @Test
    void idIsNeverATokenEvenWhenTheDictionaryHasIt() throws Exception {
        // "5" and "6" are dictionary words; 2.11 drops a result whose id comes as a token.
        for (String id : new String[] {"5", "6"}) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            new FunXmppWriter(bos).writeNode(Node.of("iq").setAttr("id", id));
            byte[] b = bos.toByteArray();
            // header (3) + list start (2) + "iq" token (1) + "id" token (1), then the value.
            assertEquals(0xFC, b[7] & 0xFF);
            assertEquals(1, b[8]);
            assertEquals(id.charAt(0), b[9]);
            assertEquals(id, roundTrip(Node.of("iq").setAttr("id", id)).attr("id"));
        }
    }

    @Test
    void jidAttributeRoundTrips() throws Exception {
        Node n = Node.of("presence").setAttr("from", "4915112345678@s.whatsapp.net");
        Node back = roundTrip(n);
        assertEquals("4915112345678@s.whatsapp.net", back.attr("from"));
    }

    @Test
    void secondaryDictionaryWordRoundTrips() throws Exception {
        // "Bell.caf" is the first secondary-dictionary entry (two-byte token 0xEC 0x00).
        Node n = Node.of("notification").setAttr("sound", "Bell.caf");
        assertEquals("Bell.caf", roundTrip(n).attr("sound"));
    }

    @Test
    void nestedChildrenAndByteDataRoundTrip() throws Exception {
        byte[] body = "Dzień dobry ❤".getBytes("UTF-8");
        Node message = new Node("message", null, null, null)
                .setAttr("to", "123@s.whatsapp.net")
                .setAttr("id", "msg-1")
                .addChild(new Node("body", null, null, body))
                .addChild(Node.of("request").setAttr("xmlns", "urn:xmpp:receipts"));
        assertSame(message, roundTrip(message));
    }

    @Test
    void longDataUsesThreeByteLength() throws Exception {
        byte[] big = new byte[5000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 7);
        }
        Node n = new Node("media", null, null, big);
        assertArrayEquals(big, roundTrip(n).data());
    }

    @Test
    void streamStartRoundTrips() throws Exception {
        Map<String, String> attrs = new LinkedHashMap<String, String>();
        attrs.put("to", "s.whatsapp.net");
        attrs.put("resource", "Android-2.11.234");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        new FunXmppWriter(bos).writeStreamStart(attrs);
        Map<String, String> back = new FunXmppReader(new ByteArrayInputStream(bos.toByteArray())).readStreamStart();
        assertEquals(attrs, back);
    }

    @Test
    void readerReturnsNullAtEndOfStream() throws Exception {
        assertNull(new FunXmppReader(new ByteArrayInputStream(new byte[0])).readNode());
    }

    @Test
    void unknownTokenIsRejected() {
        // 0xF8 list of size 1, tag byte 0xFE is not a valid token.
        byte[] frame = {0x00, 0x00, 0x03, (byte) 0xF8, 0x01, (byte) 0xFE};
        FunXmppReader r = new FunXmppReader(new ByteArrayInputStream(frame));
        assertThrows(FunXmppException.class, r::readNode);
    }

    @Test
    void theClientsMagicChoosesTheDictionary() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(new byte[] {0x57, 0x41, 1, 5});
        FunXmppWriter w = new FunXmppWriter(bos);
        w.useDictionary(5);
        w.writeStreamStart(new java.util.LinkedHashMap<String, String>(), false);
        w.writeNode(Node.of("call").setAttr("call-id", "1").setAttr("type", "relayelection"));
        FunXmppReader r = new FunXmppReader(new ByteArrayInputStream(bos.toByteArray()));
        r.readStreamStart();
        assertEquals(5, r.dictionary());
        Node n = r.readNode();
        assertEquals("call", n.tag());
        assertEquals("1", n.attr("call-id"));
        assertEquals("relayelection", n.attr("type"));
    }

    @Test
    void readsPackedNumbers() throws Exception {
        // <iq id="123-4"/>: list of 3, "iq" and "id" as plain words, then five characters in three bytes.
        byte[] body = {(byte) 0xF8, 3, (byte) 0xFC, 2, 'i', 'q', (byte) 0xFC, 2, 'i', 'd', (byte) 0xFF, (byte) 0x83, 0x12,
            0x3A, 0x4F};
        byte[] frame = new byte[body.length + 3];
        frame[2] = (byte) body.length;
        System.arraycopy(body, 0, frame, 3, body.length);
        assertEquals("123-4", new FunXmppReader(new ByteArrayInputStream(frame)).readNode().attr("id"));
    }

    private static void frame(ByteArrayOutputStream out, int flags, byte[] body) {
        out.write(flags << 4);
        out.write(body.length >> 8);
        out.write(body.length);
        out.write(body, 0, body.length);
    }

    private static byte[] deflate(byte[] b, int from, int to) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.zip.DeflaterOutputStream d = new java.util.zip.DeflaterOutputStream(out);
        d.write(b, from, to - from);
        d.close();
        return out.toByteArray();
    }

    @Test
    void readsCompressedAndSplitFrames() throws Exception {
        byte[] body = {(byte) 0xF8, 3, (byte) 0xFC, 2, 'i', 'q', (byte) 0xFC, 2, 'i', 'd', (byte) 0xFC, 2, 'a', 'b'};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        frame(out, 4, deflate(body, 0, body.length));
        // Two parts, each compressed on its own, and the empty one that ends them (it says "encrypted" as well).
        frame(out, 5, deflate(body, 0, 6));
        frame(out, 5, deflate(body, 6, body.length));
        frame(out, 9, new byte[0]);
        frame(out, 4, new byte[] {'x', 1, 2, 3});
        FunXmppReader r = new FunXmppReader(new ByteArrayInputStream(out.toByteArray()));
        assertEquals("ab", r.readNode().attr("id"));
        assertEquals("ab", r.readNode().attr("id"));
        assertThrows(FunXmppException.class, r::readNode);
    }
}
