package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppException;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppReader;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter;
import net.ple.tweaks.whatsapp.funxmpp.MessageCipher;
import net.ple.tweaks.whatsapp.funxmpp.Node;
import net.ple.tweaks.whatsapp.wauth.Pbkdf2;
import net.ple.tweaks.whatsapp.wauth.Rc4;
import org.junit.jupiter.api.Test;

class FunXmppServerTest {

    private static final byte[] PW = "01234567890123456789".getBytes();
    private static final long OFFSET = 7 * 86400L * 650;

    /** Client side of WAUTH-2, as the old app does it: out = RC4(k1) + mac(k2) in front; in = RC4(k3), mac(k4). */
    static final class ClientCipher implements MessageCipher {
        private final Rc4 out;
        private final Rc4 in;
        private final byte[] outMac;
        private final byte[] inMac;
        private int outCounter;
        private int inCounter;

        ClientCipher(byte[] pw, byte[] nonce) {
            out = new Rc4(key(pw, nonce, 1), Rc4.DROP);
            outMac = key(pw, nonce, 2);
            in = new Rc4(key(pw, nonce, 3), Rc4.DROP);
            inMac = key(pw, nonce, 4);
        }

        /** The login response: MAC first. */
        byte[] encodeAuth(byte[] plain) {
            byte[] c = plain.clone();
            out.process(c, 0, c.length);
            byte[] wire = new byte[c.length + 4];
            System.arraycopy(mac(outMac, outCounter++, c), 0, wire, 0, 4);
            System.arraycopy(c, 0, wire, 4, c.length);
            return wire;
        }

        /** Stream frames: MAC after the ciphertext. */
        @Override
        public byte[] encode(byte[] plain) {
            byte[] c = plain.clone();
            out.process(c, 0, c.length);
            byte[] wire = new byte[c.length + 4];
            System.arraycopy(c, 0, wire, 0, c.length);
            System.arraycopy(mac(outMac, outCounter++, c), 0, wire, c.length, 4);
            return wire;
        }

        /** Server frames: MAC last, as WhatsApp 2.11 reads them. */
        @Override
        public byte[] decode(byte[] wire) throws FunXmppException {
            byte[] c = Arrays.copyOf(wire, wire.length - 4);
            byte[] m = mac(inMac, inCounter++, c);
            for (int i = 0; i < 4; i++) {
                if (m[i] != wire[c.length + i]) {
                    throw new FunXmppException("bad server mac");
                }
            }
            in.process(c, 0, c.length);
            return c;
        }

        private static byte[] key(byte[] pw, byte[] nonce, int i) {
            byte[] salt = Arrays.copyOf(nonce, nonce.length + 1);
            salt[nonce.length] = (byte) i;
            return Pbkdf2.derive(pw, salt, 2, 20);
        }

        private static byte[] mac(byte[] key, int counter, byte[] data) {
            try {
                Mac m = Mac.getInstance("HmacSHA1");
                m.init(new SecretKeySpec(key, "HmacSHA1"));
                m.update(data);
                m.update(new byte[] {(byte) (counter >>> 24), (byte) (counter >>> 16), (byte) (counter >>> 8),
                    (byte) counter});
                return Arrays.copyOf(m.doFinal(), 4);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    static final class FakeBackend implements FunXmppServer.Backend {
        @Override
        public byte[] avatar(String jid, boolean preview) {
            return null;
        }

        @Override
        public java.util.List<String[]> groups() {
            return new java.util.ArrayList<String[]>();
        }

        @Override
        public java.util.List<String> participants(String groupJid) {
            return Arrays.asList("48500100200@s.whatsapp.net", "48600700800@s.whatsapp.net", "48600700801@s.whatsapp.net");
        }

        @Override
        public void presence(boolean available) {
        }

        @Override
        public void watch(String jid) {
            sent.add("watch " + jid);
        }

        @Override
        public void typing(String jid, boolean active, boolean audio) {
            sent.add("typing " + jid + " " + active + " " + audio);
        }

        @Override
        public void read(String jid, List<String> ids, boolean played) {
            sent.add((played ? "played " : "read ") + jid + " " + ids);
        }

        @Override
        public String uploadUrl(String hash, String type, long size) {
            return "https://e1.whatsapp.net/ple/up/x";
        }

        @Override
        public void sendMedia(String id, String jid, String type, String url, String caption) {
            sent.add("media " + type + " " + caption);
        }

        final BlockingQueue<FunXmppServer.Session> sessions = new ArrayBlockingQueue<FunXmppServer.Session>(2);
        final List<String> sent = new ArrayList<String>();
        byte[] nonce;

        @Override
        public byte[] password(String user) {
            return user.equals("48500100200") ? PW : null;
        }

        @Override
        public long clockOffset() {
            return OFFSET;
        }

        @Override
        public byte[] resumeNonce() {
            return nonce;
        }

        @Override
        public String sentIds() {
            return null;
        }

        @Override
        public void storeSentIds(String ids) {
        }

        @Override
        public boolean wasSent(String id, String jid) {
            return false;
        }

        @Override
        public void storeResumeNonce(byte[] n) {
            nonce = n;
        }

        @Override
        public void sessionStarted(FunXmppServer.Session s) {
            sessions.add(s);
        }

        @Override
        public void sessionEnded(FunXmppServer.Session s) {
        }

        @Override
        public synchronized void sendText(String id, String jid, String text) {
            sent.add(jid + ":" + text);
        }

        @Override
        public List<String> registered(List<String> numbers) {
            return numbers.contains("48600700800") ? Arrays.asList("48600700800") : new ArrayList<String>();
        }

        @Override
        public String countryCode() {
            return "48";
        }

        @Override
        public void log(String message) {
        }
    }

    @Test
    void loginSendReceiveAndSync() throws Exception {
        session(4);
    }

    @Test
    void sameWithDictionary5AndItsReceipts() throws Exception {
        session(5);
    }

    private void session(final int dictionary) throws Exception {
        final FakeBackend backend = new FakeBackend();
        final FunXmppServer server = new FunXmppServer(backend);
        final PipedOutputStream toServer = new PipedOutputStream();
        final PipedInputStream serverIn = new PipedInputStream(toServer, 65536);
        PipedOutputStream serverOut = new PipedOutputStream();
        PipedInputStream fromServer = new PipedInputStream(serverOut, 65536);
        final PipedOutputStream serverOutFinal = serverOut;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    server.serve("e1.whatsapp.net", serverIn, serverOutFinal);
                } catch (IOException ignored) {
                    // Pipe closed at the end of the test.
                }
            }
        });
        t.setDaemon(true);
        t.start();

        final int[] at = {0};
        FunXmppWriter w = new FunXmppWriter(new java.io.FilterOutputStream(toServer) {
            @Override
            public void write(int b) throws IOException {
                out.write(at[0]++ == 3 ? dictionary : b); // The version is the last byte of the magic.
            }
        });
        FunXmppReader r = new FunXmppReader(fromServer);
        w.useDictionary(dictionary);
        r.useDictionary(dictionary);
        Map<String, String> start = new LinkedHashMap<String, String>();
        start.put("to", "s.whatsapp.net");
        start.put("resource", "Android-2.11.234-443");
        w.writeStreamStart(start);
        w.writeNode(Node.of("stream:features"));
        w.writeNode(Node.of("auth").setAttr("mechanism", "WAUTH-2").setAttr("user", "48500100200"));

        assertEquals("s.whatsapp.net", r.readStreamStart(false).get("from"));
        assertEquals("stream:features", r.readNode().tag());
        Node challenge = r.readNode();
        assertEquals("challenge", challenge.tag());
        ClientCipher c = new ClientCipher(PW, challenge.data());
        byte[] blob = c.encodeAuth(FunXmppWriter.utf8("48500100200" + "nonce" + "1400000000"));
        w.writeNode(new Node("response", null, null, blob));
        r.enableEncryption(c);
        w.enableEncryption(c);
        Node success = r.readNode();
        assertEquals("success", success.tag());
        long appNow = System.currentTimeMillis() / 1000 - OFFSET;
        long t0 = Long.parseLong(success.attr("t"));
        assertEquals(appNow, t0, 5);
        assertArrayEquals(backend.nonce, success.data());

        FunXmppServer.Session session = backend.sessions.poll(5, TimeUnit.SECONDS);
        assertNotNull(session);

        Node msg = Node.of("message").setAttr("to", "48600700800@s.whatsapp.net").setAttr("id", "m1")
                .setAttr("type", "text");
        msg.addChild(new Node("body", null, null, FunXmppWriter.utf8("zażółć")));
        w.writeNode(msg);
        Node ack = r.readNode();
        assertEquals("ack", ack.tag());
        assertEquals("m1", ack.attr("id"));
        assertEquals("message", ack.attr("class"));
        synchronized (backend) {
            assertEquals(Arrays.asList("48600700800@s.whatsapp.net:zażółć"), backend.sent);
        }

        Node photo = Node.of("message").setAttr("to", "48600700800@s.whatsapp.net").setAttr("id", "m2")
                .setAttr("type", "media");
        photo.addChild(Node.of("media").setAttr("type", "image").setAttr("url", "http://x/1.jpg")
                .setAttr("caption", "żółty kot"));
        w.writeNode(photo);
        assertEquals("m2", r.readNode().attr("id"));
        synchronized (backend) {
            assertEquals("media image żółty kot", backend.sent.get(1));
        }

        session.deliverText("x1", "48600700800@s.whatsapp.net", "Ala", "hej", 1796947200L);
        Node in = r.readNode();
        assertEquals("message", in.tag());
        assertEquals(Long.toString(1796947200L - OFFSET), in.attr("t"));
        assertEquals("hej", new String(in.child("body").data(), "UTF-8"));

        Node iq = Node.of("iq").setAttr("id", "s1").setAttr("type", "get").setAttr("xmlns", "urn:xmpp:whatsapp:sync");
        Node sync = Node.of("sync").setAttr("sid", "abc").setAttr("index", "0");
        sync.addChild(new Node("user", null, null, FunXmppWriter.utf8("600 700 800")));
        sync.addChild(new Node("user", null, null, FunXmppWriter.utf8("+48 111 222 333")));
        iq.addChild(sync);
        w.writeNode(iq);
        Node result = r.readNode();
        assertEquals("result", result.attr("type"));
        assertEquals("s1", result.attr("id"));
        Node res = result.child("sync");
        assertEquals("48600700800@s.whatsapp.net", res.child("in").children().get(0).attr("jid"));
        assertEquals(1, res.child("out").children().size());

        // 2.12 drops the connection over a key answer without a list.
        w.writeNode(Node.of("iq").setAttr("id", "k1").setAttr("type", "get").setAttr("xmlns", "encrypt")
                .addChild(Node.of("key")));
        Node keys = r.readNode();
        assertEquals("k1", keys.attr("id"));
        assertEquals(0, keys.child("list").children().size());

        w.writeNode(Node.of("presence").setAttr("type", "subscribe").setAttr("to", "48600700800@s.whatsapp.net"));
        Node read = Node.of("receipt").setAttr("to", "1-2@g.us").setAttr("id", "r1").setAttr("type", "read")
                .setAttr("participant", "48600700800@s.whatsapp.net");
        read.addChild(Node.of("list").addChild(Node.of("item").setAttr("id", "r1-c"))
                .addChild(Node.of("item").setAttr("id", "r2")));
        w.writeNode(read);
        w.writeNode(Node.of("receipt").setAttr("to", "48600700800@s.whatsapp.net").setAttr("id", "d1"));
        if (dictionary == 5) {
            Node done = r.readNode();
            assertEquals("ack", done.tag());
            assertEquals("r1", done.attr("id"));
            assertEquals("read", done.attr("type"));
            assertEquals("d1", r.readNode().attr("id"));
        }
        session.deliverPresence("48600700800@s.whatsapp.net", true, 0);
        Node online = r.readNode();
        assertEquals("presence", online.tag());
        assertNull(online.attr("type"));
        session.deliverPresence("48600700800@s.whatsapp.net", false, 1796947200L);
        assertEquals(Long.toString(1796947200L - OFFSET), r.readNode().attr("last"));
        session.deliverPresence("48600700800@s.whatsapp.net", false, 0);
        assertEquals("deny", r.readNode().attr("last"));

        session.deliverReceipt("m1", "1-2@g.us", "48600700800@s.whatsapp.net", "read", 1796947200L); // Not in 2.11.
        session.deliverReceipt("m1", "48600700800@s.whatsapp.net", null, "read", 1796947200L);
        Node tick = r.readNode();
        if (dictionary == 5) {
            assertEquals("48600700800@s.whatsapp.net", tick.attr("participant"));
            assertEquals("read", tick.attr("type"));
            tick = r.readNode();
        }
        assertEquals("48600700800@s.whatsapp.net", tick.attr("from"));
        assertEquals(dictionary == 5 ? "read" : null, tick.attr("type"));
        assertEquals(Long.toString(1796947200L - OFFSET), tick.attr("t"));

        w.writeNode(Node.of("iq").setAttr("id", "p1").setAttr("type", "get").setAttr("xmlns", "w:p"));
        assertEquals("p1", r.readNode().attr("id"));
        synchronized (backend) {
            assertEquals(Arrays.asList("watch 48600700800@s.whatsapp.net", "read 1-2@g.us [r1, r2]"),
                    backend.sent.subList(2, 4));
            assertEquals(4, backend.sent.size());
        }

        // The app takes a group message as read once this many have read it.
        Node toGroup = Node.of("message").setAttr("to", "1-2@g.us").setAttr("id", "g1").setAttr("type", "text");
        w.writeNode(toGroup.addChild(new Node("body", null, null, FunXmppWriter.utf8("hej"))));
        assertEquals(dictionary == 5 ? "2" : null, r.readNode().attr("count"));

        w.writeNode(Node.of("chatstate").setAttr("to", "1-2@g.us")
                .addChild(Node.of("composing").setAttr("media", "audio")));
        w.writeNode(Node.of("chatstate").setAttr("to", "48600700800@s.whatsapp.net").addChild(Node.of("paused")));
        w.writeNode(Node.of("iq").setAttr("id", "p2").setAttr("type", "get").setAttr("xmlns", "w:p"));
        assertEquals("p2", r.readNode().attr("id"));
        synchronized (backend) {
            assertEquals(Arrays.asList("typing 1-2@g.us true true", "typing 48600700800@s.whatsapp.net false false"),
                    backend.sent.subList(5, 7));
        }
        session.deliverTyping("1-2@g.us", "48600700800@s.whatsapp.net", true, true);
        Node typing = r.readNode();
        assertEquals("chatstate", typing.tag());
        assertEquals("48600700800@s.whatsapp.net", typing.attr("participant"));
        assertEquals("audio", typing.child("composing").attr("media"));
        toServer.close();
    }
}
