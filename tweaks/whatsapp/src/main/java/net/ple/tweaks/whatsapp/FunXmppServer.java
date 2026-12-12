package net.ple.tweaks.whatsapp;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.RawStreamHandler;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppException;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppReader;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter;
import net.ple.tweaks.whatsapp.funxmpp.Node;
import net.ple.tweaks.whatsapp.wauth.KeyStream;

/**
 * The local stand-in for {@code e*.whatsapp.net} (ADR-0018 §2, §6): WAUTH-2 login with the password the tweak
 * seeded, then 1:1 text, server acks, contact sync and ping. Everything else gets an empty, harmless reply.
 * Timestamps cross the clock shift: the old app lives {@link Backend#clockOffset()} seconds in the past.
 */
final class FunXmppServer implements RawStreamHandler {

    static final String SERVER = "s.whatsapp.net";
    /** GETs answered with a bare result (a pong / ack): echoing their element is unnecessary. */
    static final java.util.Set<String> NO_BODY = new java.util.HashSet<String>(java.util.Arrays.asList(
            "w:p", "urn:xmpp:ping", "w:stats", "urn:xmpp:whatsapp:dirty", "w:g"));
    static final String USER_SUFFIX = "@" + SERVER;

    interface Backend {
        /** The WAUTH-2 password seeded for {@code user} (the JID user part), or null if unknown. */
        byte[] password(String user);

        /** Seconds the old app's clock runs behind the real one. */
        long clockOffset();

        /** The nonce given in the last {@code <success>}, for a resumed login; null if none. */
        byte[] resumeNonce();

        void storeResumeNonce(byte[] nonce);

        void sessionStarted(Session session);

        void sessionEnded(Session session);

        /** Sends one text to {@code jid} through the linked device. */
        void sendText(String jid, String text) throws IOException;

        /** For contact sync: which of these (full international digit) numbers are on WhatsApp. */
        List<String> registered(List<String> numbers);

        /**
         * Profile photo of {@code jid} (full international number, no suffix) as JPEG: a small square when
         * {@code preview}, else the full image. Null when there is none.
         */
        byte[] avatar(String jid, boolean preview);

        /** Country calling code of the account, for numbers saved without one. */
        String countryCode();

        void log(String message);
    }

    private final Backend backend;
    private final SecureRandom random = new SecureRandom();

    FunXmppServer(Backend backend) {
        this.backend = backend;
    }

    @Override
    public void serve(String host, InputStream in, OutputStream out) throws IOException {
        Session session = new Session(new FunXmppReader(in), new FunXmppWriter(out));
        try {
            if (session.login()) {
                backend.sessionStarted(session);
                try {
                    session.loop();
                } finally {
                    backend.sessionEnded(session);
                }
            }
        } catch (FunXmppException e) {
            backend.log("whatsapp: session closed: " + e.getMessage());
        }
    }

    final class Session {
        private final FunXmppReader reader;
        private final FunXmppWriter writer;
        private String user;

        Session(FunXmppReader reader, FunXmppWriter writer) {
            this.reader = reader;
            this.writer = writer;
        }

        String user() {
            return user;
        }

        boolean login() throws IOException {
            reader.readStreamStart(true);
            Node auth = null;
            Node n;
            while (auth == null && (n = reader.readNode()) != null) {
                if (n.tag().equals("auth")) {
                    auth = n;
                }
            }
            if (auth == null) {
                return false;
            }
            user = auth.attr("user");
            byte[] password = user == null ? null : backend.password(user);
            Map<String, String> start = new LinkedHashMap<String, String>();
            start.put("from", SERVER);
            writer.writeStreamStart(start, false);
            writer.writeNode(Node.of("stream:features"));
            if (password == null) {
                backend.log("whatsapp: login for an unknown account refused");
                writer.writeNode(failure());
                return false;
            }
            KeyStream keys = null;
            byte[] resume = backend.resumeNonce();
            if (auth.data() != null && auth.data().length > 0 && resume != null) {
                KeyStream resumed = new KeyStream(password, resume);
                try {
                    resumed.decodeAuth(auth.data());
                    keys = resumed;
                } catch (FunXmppException e) {
                    // Like the real server: an unusable resume blob just means a fresh challenge.
                    backend.log("whatsapp: resumed login not accepted; sending a fresh challenge");
                }
            }
            if (keys == null) {
                byte[] nonce = new byte[20];
                random.nextBytes(nonce);
                writer.writeNode(new Node("challenge", null, null, nonce));
                Node response = reader.readNode();
                if (response == null || !response.tag().equals("response") || response.data() == null) {
                    return false;
                }
                keys = new KeyStream(password, nonce);
                try {
                    keys.decodeAuth(response.data());
                } catch (FunXmppException e) {
                    backend.log("whatsapp: login rejected (wrong password)");
                    writer.writeNode(failure());
                    return false;
                }
            }
            reader.enableEncryption(keys);
            writer.enableEncryption(keys);
            byte[] next = new byte[20];
            random.nextBytes(next);
            backend.storeResumeNonce(next);
            long now = appNow();
            Node success = new Node("success", null, null, next);
            success.setAttr("status", "active");
            success.setAttr("kind", "free");
            success.setAttr("creation", Long.toString(now - 30 * OldAppSetup.DAY));
            success.setAttr("expiration", Long.toString(now + 365 * OldAppSetup.DAY));
            success.setAttr("props", "1");
            success.setAttr("t", Long.toString(now));
            writer.writeNode(success);
            backend.log("whatsapp: old app logged in");
            return true;
        }

        void loop() throws IOException {
            Node n;
            while ((n = reader.readNode()) != null) {
                String tag = n.tag();
                if (tag.equals("iq")) {
                    onIq(n);
                } else if (tag.equals("message")) {
                    onMessage(n);
                }
                // presence, receipt, ack, chatstate: nothing to answer.
            }
        }

        private void onIq(Node iq) throws IOException {
            String type = iq.attr("type");
            if ("result".equals(type) || "error".equals(type)) {
                return;
            }
            String xmlnsEarly = iq.attr("xmlns");
            // 2.11 registers a result callback for the account "crypto" exchange and dereferences fields of the
            // reply that only a genuine key setup carries; any reply we can forge makes it throw. Leaving the GET
            // unanswered is harmless (the callback just stays pending) and stops the crash-reconnect loop.
            if ("urn:xmpp:whatsapp:account".equals(xmlnsEarly)) {
                backend.log("whatsapp: iq " + type + " " + xmlnsEarly + " (left unanswered)");
                return;
            }
            Node reply = Node.of("iq");
            reply.setAttr("type", "result");
            reply.setAttr("from", iq.attr("to") != null ? iq.attr("to") : SERVER);
            if (iq.attr("id") != null) {
                reply.setAttr("id", iq.attr("id"));
            }
            String xmlns = iq.attr("xmlns");
            Node first = iq.children().isEmpty() ? null : iq.children().get(0);
            backend.log("whatsapp: iq " + type + " " + xmlns + " <" + (first == null ? "" : first.tag()) + ">");
            Node sync = iq.child("sync");
            if ("urn:xmpp:whatsapp:sync".equals(xmlns) && sync != null) {
                reply.addChild(syncResult(sync));
            } else if ("w:profile:picture".equals(xmlns)) {
                String target = iq.attr("to");
                Node asked = iq.child("picture");
                boolean preview = asked != null && "preview".equals(asked.attr("type"));
                String who = target == null ? user() : target.substring(0, Math.max(0, target.indexOf('@')));
                byte[] jpeg = "get".equals(type) && who != null && who.length() > 0
                        ? backend.avatar(who, preview) : null;
                if (jpeg != null) {
                    Node pic = new Node("picture", null, null, jpeg);
                    pic.setAttr("type", preview ? "preview" : "image");
                    pic.setAttr("id", Integer.toString(java.util.Arrays.hashCode(jpeg) & 0x7fffffff));
                    if (target != null) {
                        reply.setAttr("from", target);
                    }
                    reply.addChild(pic);
                } else {
                    // No photo: "not found" makes the app show its default picture.
                    reply.setAttr("type", "error");
                    Node error = Node.of("error");
                    error.setAttr("code", "404");
                    error.setAttr("text", "item-not-found");
                    reply.addChild(error);
                }
            } else if (first != null && !NO_BODY.contains(xmlns)) {
                // Most GETs (privacy list, push config, server props, status...) require the asked-for element
                // back in the result; 2.11 throws "failed require" without it. An empty copy is enough.
                reply.addChild(shell(first));
            }
            send(reply);
        }

        /** Copy of a request element's tag, attributes and child elements, without payload data. */
        private Node shell(Node n) {
            Node copy = Node.of(n.tag());
            for (java.util.Map.Entry<String, String> a : n.attributes().entrySet()) {
                copy.setAttr(a.getKey(), a.getValue());
            }
            for (Node c : n.children()) {
                copy.addChild(shell(c));
            }
            return copy;
        }

        private Node syncResult(Node sync) {
            List<String> raw = new ArrayList<String>();
            List<String> numbers = new ArrayList<String>();
            for (Node u : sync.children()) {
                if (u.tag().equals("user") && u.data() != null) {
                    String r = new String(u.data(), utf8());
                    raw.add(r);
                    numbers.add(normalize(r, backend.countryCode()));
                }
            }
            List<String> on = backend.registered(numbers);
            Node in = Node.of("in");
            Node outList = Node.of("out");
            for (int i = 0; i < raw.size(); i++) {
                Node u = new Node("user", null, null, FunXmppWriter.utf8(raw.get(i)));
                if (numbers.get(i) != null && on.contains(numbers.get(i))) {
                    u.setAttr("jid", numbers.get(i) + USER_SUFFIX);
                    in.addChild(u);
                } else {
                    outList.addChild(u);
                }
            }
            Node result = Node.of("sync");
            result.setAttr("sid", sync.attr("sid") != null ? sync.attr("sid") : "1");
            result.setAttr("index", sync.attr("index") != null ? sync.attr("index") : "0");
            result.setAttr("last", "true");
            result.setAttr("wait", "86400");
            result.setAttr("version", Long.toString(appNow()));
            result.addChild(in);
            result.addChild(outList);
            result.addChild(Node.of("invalid"));
            return result;
        }

        private void onMessage(Node m) throws IOException {
            String to = m.attr("to");
            String id = m.attr("id");
            Node body = m.child("body");
            if (to == null || id == null || body == null || body.data() == null) {
                return;
            }
            Node ack = Node.of("ack");
            ack.setAttr("class", "message");
            ack.setAttr("from", to);
            ack.setAttr("id", id);
            ack.setAttr("t", Long.toString(appNow()));
            if (!to.endsWith(USER_SUFFIX)) {
                backend.log("whatsapp: group/broadcast send not supported yet");
                ack.setAttr("error", "406");
                send(ack);
                return;
            }
            try {
                backend.sendText(to, new String(body.data(), utf8()));
            } catch (IOException e) {
                backend.log("whatsapp: send failed: " + e.getMessage());
                return; // No ack: the old app keeps the clock icon and retries after reconnecting.
            }
            send(ack);
        }

        /** Delivers one incoming text; {@code realSeconds} is the real send time. */
        void deliverText(String id, String fromJid, String pushName, String text, long realSeconds)
                throws IOException {
            Node m = Node.of("message");
            m.setAttr("from", fromJid);
            m.setAttr("id", id);
            m.setAttr("type", "text");
            m.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            if (pushName != null && pushName.length() > 0) {
                m.setAttr("notify", pushName);
            }
            m.addChild(new Node("body", null, null, FunXmppWriter.utf8(text)));
            send(m);
        }

        /** Tells the old app that {@code jid} received the message {@code id} (two ticks). */
        void deliverReceipt(String id, String jid, long realSeconds) throws IOException {
            Node r = Node.of("receipt");
            r.setAttr("from", jid);
            r.setAttr("id", id);
            r.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            send(r);
        }

        synchronized void send(Node n) throws IOException {
            writer.writeNode(n);
        }

        private long appNow() {
            return System.currentTimeMillis() / 1000 - backend.clockOffset();
        }
    }

    private static Node failure() {
        Node f = Node.of("failure");
        f.addChild(Node.of("not-authorized"));
        return f;
    }

    private static java.nio.charset.Charset utf8() {
        return java.nio.charset.Charset.forName("UTF-8");
    }

    /** Full international digits for a number from the address book, or null if it has too few digits. */
    static String normalize(String raw, String cc) {
        StringBuilder digits = new StringBuilder();
        boolean plus = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '+' && digits.length() == 0) {
                plus = true;
            } else if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }
        String d = digits.toString();
        if (!plus) {
            if (d.startsWith("00")) {
                d = d.substring(2);
            } else if (d.startsWith("0")) {
                d = cc + d.substring(1);
            } else if (cc != null && !d.startsWith(cc)) {
                d = cc + d;
            }
        }
        return d.length() < 7 ? null : d;
    }
}
