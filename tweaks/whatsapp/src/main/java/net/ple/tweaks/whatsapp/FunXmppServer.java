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
            "w:p", "urn:xmpp:ping", "w:stats", "urn:xmpp:whatsapp:dirty", "w:g", "w:g2"));
    static final String GROUP_SUFFIX = "@g.us";
    static final String USER_SUFFIX = "@" + SERVER;

    interface Backend {
        /** The WAUTH-2 password seeded for {@code user} (the JID user part), or null if unknown. */
        byte[] password(String user);

        /** Seconds the old app's clock runs behind the real one. */
        long clockOffset();

        /** The nonce given in the last {@code <success>}, for a resumed login; null if none. */
        byte[] resumeNonce();

        void storeResumeNonce(byte[] nonce);

        /** Ids of the messages already handed to the linked device, as {@link #storeSentIds} got them, or null. */
        String sentIds();

        void storeSentIds(String ids);

        /** True if the linked device did send the old app's message {@code id} to {@code jid}. */
        boolean wasSent(String id, String jid) throws IOException;

        void sessionStarted(Session session);

        void sessionEnded(Session session);

        /** Sends the old app's text {@code id} to {@code jid} through the linked device. */
        void sendText(String id, String jid, String text) throws IOException;

        /** For contact sync: which of these (full international digit) numbers are on WhatsApp. */
        List<String> registered(List<String> numbers);

        /**
         * Profile photo of {@code jid} (full international number, no suffix) as JPEG: a small square when
         * {@code preview}, else the full image. Null when there is none.
         */
        byte[] avatar(String jid, boolean preview);

        /** Groups the account is in: {local id, subject, owner (old-style jid or null), creation (real seconds)}. */
        List<String[]> groups();

        /** Old-style participant JIDs of {@code groupJid} ("id@g.us"). */
        List<String> participants(String groupJid);

        /** The old app went to the foreground ({@code true}) or the background. */
        void presence(boolean available);

        /** The old app shows the chat with {@code jid} and wants to know when that person is online. */
        void watch(String jid);

        /** The user started ({@code active}) or stopped typing, or recording a voice message, in the chat {@code jid}. */
        void typing(String jid, boolean active, boolean audio);

        /** The user read (or, for voice messages, played) these messages of the chat {@code jid}. */
        void read(String jid, List<String> ids, boolean played);

        /** Where the old app should upload a file it wants to send (an https URL on a handled host). */
        String uploadUrl(String hash, String type, long size);

        /** The old app sends a media message whose file it uploaded to {@code url}. */
        void sendMedia(String id, String jid, String type, String url, String caption) throws IOException;

        /** Country calling code of the account, for numbers saved without one. */
        String countryCode();

        void log(String message);
    }

    private final Backend backend;
    private final SecureRandom random = new SecureRandom();
    private final SendOnce once;

    FunXmppServer(final Backend backend) {
        this.backend = backend;
        once = new SendOnce(new SendOnce.Store() {
            @Override
            public String load() {
                return backend.sentIds();
            }

            @Override
            public void save(String ids) {
                backend.storeSentIds(ids);
            }
        });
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
            writer.useDictionary(reader.dictionary());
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
                } else if (tag.equals("receipt") && n.attr("id") != null) {
                    onReceipt(n);
                    if (!modern()) {
                        continue;
                    }
                    // 2.12 keeps a receipt in its job queue until the server acknowledges it.
                    Node ack = Node.of("ack");
                    ack.setAttr("class", "receipt");
                    ack.setAttr("from", n.attr("to") != null ? n.attr("to") : SERVER);
                    ack.setAttr("id", n.attr("id"));
                    if (n.attr("type") != null) {
                        ack.setAttr("type", n.attr("type"));
                    }
                    if (n.attr("participant") != null) {
                        ack.setAttr("participant", n.attr("participant"));
                    }
                    ack.setAttr("t", Long.toString(appNow()));
                    send(ack);
                } else if (tag.equals("presence") && n.attr("to") != null) {
                    if ("subscribe".equals(n.attr("type"))
                            && (n.attr("to").endsWith(USER_SUFFIX) || n.attr("to").endsWith(GROUP_SUFFIX))) {
                        backend.watch(n.attr("to"));
                    }
                } else if (tag.equals("presence")) {
                    String t = n.attr("type");
                    if ("unavailable".equals(t)) {
                        backend.presence(false);
                    } else if (t == null || "available".equals(t)) {
                        backend.presence(true);
                    }
                } else if (tag.equals("chatstate") && n.attr("to") != null) {
                    Node composing = n.child("composing");
                    if (composing != null || n.child("paused") != null) {
                        backend.typing(n.attr("to"), composing != null,
                                composing != null && "audio".equals(composing.attr("media")));
                    }
                }
                // ack: nothing to answer.
            }
        }

        /** Delivery receipts the linked device sends itself; what the user read only the old app knows. */
        private void onReceipt(Node n) {
            boolean played = "played".equals(n.attr("type"));
            if (n.attr("to") == null || !played && !"read".equals(n.attr("type"))) {
                return;
            }
            java.util.Set<String> ids = new java.util.LinkedHashSet<String>();
            ids.add(realId(n.attr("id")));
            Node list = n.child("list");
            if (list != null) {
                for (Node item : list.children()) {
                    if (item.attr("id") != null) {
                        ids.add(realId(item.attr("id")));
                    }
                }
            }
            backend.read(n.attr("to"), new ArrayList<String>(ids), played);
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
                String who = target == null ? user() : target.endsWith(GROUP_SUFFIX) ? target
                        : target.substring(0, Math.max(0, target.indexOf('@')));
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
            } else if ("encrypt".equals(xmlns) && "get".equals(type)) {
                // 2.12 asks for a contact's keys. A list without that contact means "no keys", so it sends plain
                // messages; a reply with no list at all is a corrupt stream to it: it reconnects and asks again.
                reply.addChild(Node.of("list"));
            } else if ("features".equals(xmlns) && first != null && first.child("list") != null) {
                reply.addChild(capabilities(first.child("list")));
            } else if ("w:g2".equals(xmlns) && "get".equals(type) && first != null) {
                // Every member list may need a call to the linked device: not on the thread that answers pings.
                final Node answer = reply;
                final String group = iq.attr("to") != null && iq.attr("to").endsWith(GROUP_SUFFIX) ? iq.attr("to") : null;
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            sendGroups(answer, group);
                        } catch (IOException e) {
                            backend.log("whatsapp: group list not delivered: " + e.getMessage());
                        }
                    }
                }, "ple-whatsapp-groups");
                t.setDaemon(true);
                t.start();
                return;
            } else if ("w:g".equals(xmlns) && "get".equals(type) && first != null && first.tag().equals("query")
                    && iq.attr("to") != null && iq.attr("to").endsWith(GROUP_SUFFIX)) {
                // Group info screen: one <group> with the same attributes as in the group list.
                String to = iq.attr("to");
                reply.setAttr("from", to);
                for (String[] g : backend.groups()) {
                    if (to.equals(g[0] + GROUP_SUFFIX)) {
                        reply.addChild(groupNode(g));
                        break;
                    }
                }
                if (reply.children().isEmpty()) {
                    // A result without <group> breaks 2.11's reader ("failed require ... group") and drops the
                    // stream with whatever was just delivered; "not found" is handled as an error instead.
                    reply.setAttr("type", "error");
                    Node error = Node.of("error");
                    error.setAttr("code", "404");
                    error.setAttr("text", "item-not-found");
                    reply.addChild(error);
                }
            } else if ("w:g".equals(xmlns) && "get".equals(type) && first != null && first.tag().equals("list")) {
                String to = iq.attr("to");
                if (to != null && to.endsWith(GROUP_SUFFIX)) {
                    reply.setAttr("from", to);
                    for (String p : backend.participants(to)) {
                        Node part = Node.of("participant");
                        part.setAttr("jid", p);
                        reply.addChild(part);
                    }
                } else {
                    for (String[] g : backend.groups()) {
                        reply.addChild(groupNode(g));
                    }
                }
            } else if ("w:m".equals(xmlns) && first != null && first.tag().equals("media")) {
                String url = backend.uploadUrl(first.attr("hash"), first.attr("type"),
                        parseLongOr(first.attr("size"), 0));
                backend.log("whatsapp: media upload requested (" + first.attr("type") + ", "
                        + first.attr("size") + " bytes)");
                // "duplicate": the server already has this file, so 2.11 skips its (certificate-pinned) upload and
                // sends the message straight away; the tweak picks the file up from the SD card.
                String mediaType = first.attr("type");
                Node media = Node.of("duplicate");
                media.setAttr("type", mediaType);
                media.setAttr("mimetype", "audio".equals(mediaType) ? "audio/aac" : "video".equals(mediaType) ? "video/mp4"
                        : "image/jpeg");
                media.setAttr("url", url);
                media.setAttr("size", first.attr("size") != null ? first.attr("size") : "0");
                media.setAttr("duration", first.attr("duration") != null ? first.attr("duration") : "0");
                reply.addChild(media);
            } else if (first != null && !NO_BODY.contains(xmlns)) {
                // Most GETs (privacy list, push config, server props, status...) require the asked-for element
                // back in the result; 2.11 throws "failed require" without it. An empty copy is enough.
                Node copy = shell(first);
                if (modern() && "w".equals(xmlns) && first.tag().equals("props")) {
                    copy.setAttr("version", "1");
                }
                reply.addChild(copy);
            }
            if ("w:g".equals(xmlns)) {
                backend.log("whatsapp: w:g reply id=" + reply.attr("id") + " to=" + iq.attr("to") + " children="
                        + reply.children().size() + " first=" + (reply.children().isEmpty() ? "-"
                        : reply.children().get(0).attributes().keySet()));
            }
            send(reply);
        }

        /** True for 2.12 and later, which speak dictionary 5. */
        private boolean modern() {
            return reader.dictionary() >= 5;
        }

        /** What each asked-for contact can do: calls yes, encryption no (the linked device does that part). */
        private Node capabilities(Node list) {
            Node feature = Node.of("feature");
            for (Node u : list.children()) {
                if (u.attr("jid") != null) {
                    Node user = Node.of("user").setAttr("jid", u.attr("jid"));
                    user.addChild(Node.of("voip").setAttr("value", "allow"));
                    feature.addChild(user);
                }
            }
            return feature;
        }

        /** 2.12's group list (all groups, or the one asked for), which carries the members. */
        private void sendGroups(Node reply, String only) throws IOException {
            Node groups = Node.of("groups");
            for (String[] g : backend.groups()) {
                if (only != null && !only.equals(g[0] + GROUP_SUFFIX)) {
                    continue;
                }
                Node node = groupNode(g);
                if (g[2] != null) {
                    node.setAttr("creator", g[2]);
                }
                for (String p : backend.participants(g[0] + GROUP_SUFFIX)) {
                    Node member = Node.of("participant").setAttr("jid", p);
                    if (p.equals(g[2])) {
                        member.setAttr("type", "admin");
                    }
                    node.addChild(member);
                }
                if (only != null) {
                    send(reply.addChild(node));
                    return;
                }
                groups.addChild(node);
            }
            if (only != null) {
                reply.setAttr("type", "error");
                reply.addChild(Node.of("error").setAttr("code", "404").setAttr("text", "item-not-found"));
            } else {
                reply.addChild(groups);
            }
            send(reply);
        }

        /**
         * Announces a voice call from {@code jid}. The app only needs a well-formed offer to ring: its own media
         * code never runs (see native/call), so the addresses and keys here are placeholders.
         */
        void deliverCall(String callId, String jid, long realSeconds, long lateSeconds) throws IOException {
            Node call = Node.of("call").setAttr("from", jid).setAttr("id", "call-" + callId);
            call.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            call.setAttr("e", Long.toString(Math.max(0, lateSeconds)));
            call.setAttr("platform", "android").setAttr("version", "2.12.146");
            Node offer = Node.of("offer").setAttr("call-id", callId);
            offer.addChild(Node.of("audio").setAttr("enc", "opus").setAttr("rate", "16000"));
            byte[] address = {127, 0, 0, 1, 0, 9};
            offer.addChild(new Node("te", null, null, address).setAttr("priority", "1"));
            Node relay = Node.of("relay");
            relay.addChild(new Node("te", null, null, address).setAttr("priority", "1"));
            relay.addChild(new Node("token", null, null, new byte[16]));
            offer.addChild(relay);
            offer.addChild(new Node("p2p", null, null, new byte[30]));
            offer.addChild(new Node("srtp", null, null, new byte[30]));
            call.addChild(offer);
            send(call);
        }

        private Node groupNode(String[] g) {
            Node group = Node.of("group");
            group.setAttr("id", g[0]);
            group.setAttr("subject", g[1]);
            if (g[2] != null) {
                group.setAttr("owner", g[2]);
                group.setAttr("s_o", g[2]);
            }
            long created = Math.max(parseLongOr(g[3], 0) - backend.clockOffset(), 0);
            group.setAttr("creation", Long.toString(created));
            group.setAttr("s_t", Long.toString(created));
            return group;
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
            final String id = m.attr("id");
            Node body = m.child("body");
            Node media = m.child("media");
            if (to == null || id == null) {
                return;
            }
            if (media != null && media.attr("url") != null) {
                onMedia(m, to, id, media);
                return;
            }
            if (body == null || body.data() == null) {
                return;
            }
            Node ack = Node.of("ack");
            ack.setAttr("class", "message");
            ack.setAttr("from", to);
            ack.setAttr("id", id);
            ack.setAttr("t", Long.toString(appNow()));
            if (!to.endsWith(USER_SUFFIX) && !to.endsWith(GROUP_SUFFIX)) {
                backend.log("whatsapp: broadcast send not supported yet");
                ack.setAttr("error", "406");
                send(ack);
                return;
            }
            final String text = new String(body.data(), utf8());
            final String jid = to;
            boolean first;
            try {
                first = once.run(to + "/" + id, new SendOnce.Send() {
                    @Override
                    public void run() throws IOException {
                        backend.sendText(id, jid, text);
                    }
                }, new SendOnce.Check() {
                    @Override
                    public boolean left(long since) throws IOException {
                        return backend.wasSent(id, jid);
                    }
                });
            } catch (IOException e) {
                backend.log("whatsapp: send failed: " + e.getMessage());
                return; // No ack: the old app keeps the clock icon and retries after reconnecting.
            }
            if (!first) {
                backend.log("whatsapp: repeated message acknowledged, not sent again");
            }
            countRecipients(ack, to);
            send(ack);
        }

        private void onMedia(Node m, final String to, final String id, final Node media) throws IOException {
            // Never the attributes themselves: the caption is what the user wrote.
            backend.log("whatsapp: media message, " + media.attr("type")
                    + (media.attr("caption") == null ? "" : " with a caption"));
            try {
                once.run(to + "/" + id, new SendOnce.Send() {
                    @Override
                    public void run() throws IOException {
                        backend.sendMedia(id, to, media.attr("type"), media.attr("url"), media.attr("caption"));
                    }
                }, new SendOnce.Check() {
                    @Override
                    public boolean left(long since) throws IOException {
                        return backend.wasSent(id, to);
                    }
                });
            } catch (IOException e) {
                backend.log("whatsapp: media send failed: " + e.getMessage());
                return;
            }
            Node ack = Node.of("ack");
            ack.setAttr("class", "message");
            ack.setAttr("from", to);
            ack.setAttr("id", id);
            ack.setAttr("t", Long.toString(appNow()));
            countRecipients(ack, to);
            send(ack);
        }

        /**
         * Delivers an incoming image the old app downloads from {@code url}; {@code thumb} is a small JPEG shown
         * until then. {@code participant} is null outside groups.
         */
        void deliverImage(String id, String fromJid, String participant, String pushName, String url, long size,
                String fileHash, byte[] thumb, long realSeconds) throws IOException {
            deliverMedia("image", id, fromJid, participant, pushName, url, size, fileHash, thumb, 0, realSeconds);
        }

        /** Like {@link #deliverImage}, for {@code type} "image" or "video" ({@code seconds} long). */
        void deliverMedia(String type, String id, String fromJid, String participant, String pushName, String url,
                long size, String fileHash, byte[] thumb, long seconds, long realSeconds) throws IOException {
            Node m = Node.of("message");
            m.setAttr("from", fromJid);
            if (participant != null) {
                m.setAttr("participant", participant);
            }
            m.setAttr("id", id);
            m.setAttr("type", "media");
            m.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            if (pushName != null && pushName.length() > 0) {
                m.setAttr("notify", pushName);
            }
            Node media = new Node("media", null, null, thumb);
            media.setAttr("type", type);
            media.setAttr("url", url);
            if (seconds > 0) {
                media.setAttr("seconds", Long.toString(seconds));
                media.setAttr("duration", Long.toString(seconds));
            }
            media.setAttr("file", url.substring(url.lastIndexOf('/') + 1));
            media.setAttr("size", Long.toString(size));
            // No "mimetype": 2.11 uses it verbatim as the file extension ("IMG-...-WA0000.image/jpeg"), so
            // the download lands nowhere. Without it the name comes from "file" (".jpg").
            media.setAttr("filehash", fileHash);
            media.setAttr("encoding", "raw");
            m.addChild(media);
            send(m);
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

        /** Delivers one incoming group text from {@code participant} (old-style jid) in {@code groupJid}. */
        void deliverGroupText(String id, String groupJid, String participant, String pushName, String text,
                long realSeconds) throws IOException {
            Node m = Node.of("message");
            m.setAttr("from", groupJid);
            m.setAttr("participant", participant);
            m.setAttr("id", id);
            m.setAttr("type", "text");
            m.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            if (pushName != null && pushName.length() > 0) {
                m.setAttr("notify", pushName);
            }
            m.addChild(new Node("body", null, null, FunXmppWriter.utf8(text)));
            send(m);
        }

        /**
         * Tells the old app that a message it sent to {@code jid} was delivered ({@code type} null), "read" or
         * "played", in a group by {@code participant}. 2.11 only knows delivery, and only outside groups.
         */
        void deliverReceipt(String id, String jid, String participant, String type, long realSeconds)
                throws IOException {
            if (!modern()) {
                if (participant != null) {
                    return;
                }
                type = null;
            }
            Node r = Node.of("receipt");
            r.setAttr("from", jid);
            r.setAttr("id", id);
            if (type != null) {
                r.setAttr("type", type);
            }
            if (participant != null) {
                r.setAttr("participant", participant);
            }
            r.setAttr("t", Long.toString(realSeconds - backend.clockOffset()));
            send(r);
        }

        /** Tells the old app that somebody ({@code participant} in a group, else null) types or records, or stopped. */
        void deliverTyping(String jid, String participant, boolean active, boolean audio) throws IOException {
            Node state = Node.of(active ? "composing" : "paused");
            if (active && audio) {
                state.setAttr("media", "audio");
            }
            Node c = Node.of("chatstate");
            c.setAttr("from", jid);
            if (participant != null) {
                c.setAttr("participant", participant);
            }
            send(c.addChild(state));
        }

        /**
         * The acknowledgement of a group message names how many people get it. The app shows a message as read when
         * that many have read it, so without the number the first receipt of anybody turned the ticks blue.
         */
        private void countRecipients(Node ack, String to) {
            if (!modern() || !to.endsWith(GROUP_SUFFIX)) {
                return;
            }
            int n = 0;
            for (String p : backend.participants(to)) {
                if (!p.equals(user + USER_SUFFIX)) {
                    n++;
                }
            }
            if (n > 0) {
                ack.setAttr("count", Integer.toString(n));
            }
        }

        /** Tells the old app that {@code jid} is online, or since when not; 0 when that person hides it. */
        void deliverPresence(String jid, boolean online, long lastRealSeconds) throws IOException {
            Node p = Node.of("presence");
            p.setAttr("from", jid);
            if (!online) {
                p.setAttr("type", "unavailable");
                p.setAttr("last", lastRealSeconds > 0 ? Long.toString(lastRealSeconds - backend.clockOffset())
                        : "deny");
            }
            send(p);
        }

        synchronized void send(Node n) throws IOException {
            writer.writeNode(n);
        }

        private long appNow() {
            return System.currentTimeMillis() / 1000 - backend.clockOffset();
        }
    }

    /** A caption is delivered as its own message, "-c" after the picture's id. */
    static final String CAPTION = "-c";

    private static String realId(String id) {
        return id.endsWith(CAPTION) ? id.substring(0, id.length() - CAPTION.length()) : id;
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

    static long parseLongOr(String s, long fallback) {
        try {
            return s == null ? fallback : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
