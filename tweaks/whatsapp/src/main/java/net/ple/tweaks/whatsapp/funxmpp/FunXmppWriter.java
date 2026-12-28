package net.ple.tweaks.whatsapp.funxmpp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Serialises FunXMPP stanzas on the wire exactly as WhatsApp Android 2.11 ({@code com.whatsapp.zv}) does:
 * a 3-byte frame header (4-bit flag nibble, 20-bit length) followed by the token-compressed payload. The
 * stream opens with the 4-byte magic {@code "WA" 0x01 0x04} and a stream-start stanza, both unencrypted;
 * every frame after the handshake is passed through the {@link MessageCipher}.
 *
 * <p>Not thread-safe; one writer serves one connection.
 */
public final class FunXmppWriter {

    /** Frame magic: ASCII "WA", protocol class 1, dictionary version 4 (the 2.11 dictionary). */
    public static final byte[] MAGIC = {0x57, 0x41, 0x01, 0x04};

    static final int STREAM_START = 1;
    static final int FLAG_ENCRYPTED = 0x8;

    private final OutputStream out;
    private Map<String, Integer> tokens;
    private MessageCipher cipher;

    public FunXmppWriter(OutputStream out) {
        this.out = out;
        this.tokens = buildTokenMap(MAGIC[3]);
    }

    /** Switches to the dictionary {@code version} the client named in its magic. Call before the first stanza. */
    public void useDictionary(int version) {
        tokens = buildTokenMap(version);
    }

    private static Map<String, Integer> buildTokenMap(int version) {
        String[] primary = FunXmppTokens.primary(version);
        String[] secondary = FunXmppTokens.secondary(version);
        Map<String, Integer> m = new HashMap<String, Integer>();
        for (int i = 3; i < primary.length; i++) {
            m.put(primary[i], i);
        }
        for (int i = 0; i < secondary.length; i++) {
            // The client stores secondary words as 0x100 + index; writeToken splits that back out.
            m.put(secondary[i], 0x100 + i);
        }
        return m;
    }

    /** Turns on frame encryption for every subsequent stanza. Call once, after {@code <success/>}. */
    public void enableEncryption(MessageCipher cipher) {
        this.cipher = cipher;
    }

    /** Writes the 4-byte magic and the opening stream-start stanza (unencrypted), as the client does. */
    public void writeStreamStart(Map<String, String> attributes) throws IOException {
        writeStreamStart(attributes, true);
    }

    /** Writes the opening stream-start stanza; the server's reply carries no magic ({@code withMagic} false). */
    public void writeStreamStart(Map<String, String> attributes, boolean withMagic) throws IOException {
        if (withMagic) {
            out.write(MAGIC);
        }
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeListStart(payload, 1 + attributes.size() * 2);
        payload.write(STREAM_START);
        writeAttributes(payload, attributes);
        flushFrame(payload.toByteArray(), false);
    }

    /** Writes one stanza as a framed block, encrypted if {@link #enableEncryption} has been called. */
    public void writeNode(Node node) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeNodeInner(payload, node);
        flushFrame(payload.toByteArray(), cipher != null);
    }

    private void flushFrame(byte[] payload, boolean encrypt) throws IOException {
        byte[] body = payload;
        int flags = 0;
        if (encrypt) {
            body = cipher.encode(payload);
            flags = FLAG_ENCRYPTED;
        }
        int header = (flags << 20) | (body.length & 0xFFFFF);
        if (body.length > 0xFFFFF) {
            throw new FunXmppException("Frame too large: " + body.length);
        }
        out.write((header >> 16) & 0xFF);
        out.write((header >> 8) & 0xFF);
        out.write(header & 0xFF);
        out.write(body);
        out.flush();
    }

    private void writeNodeInner(ByteArrayOutputStream o, Node node) throws IOException {
        Map<String, String> attrs = node.attributes();
        List<Node> children = node.children();
        byte[] data = node.data();
        int count = 1 + attrs.size() * 2 + (data != null && data.length > 0 ? 1 : 0)
                + (!children.isEmpty() ? 1 : 0);
        writeListStart(o, count);
        writeToken(o, node.tag());
        writeAttributes(o, attrs);
        if (data != null && data.length > 0) {
            writeBytes(o, data);
        }
        if (!children.isEmpty()) {
            writeListStart(o, children.size());
            for (Node c : children) {
                writeNodeInner(o, c);
            }
        }
    }

    private void writeAttributes(ByteArrayOutputStream o, Map<String, String> attrs) throws IOException {
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            writeToken(o, e.getKey());
            // An id always goes as a plain string: 2.11 matches a result to its request only when the id is not
            // a dictionary token, and "5" and "6" are tokens. Results with those ids were dropped, so the ping
            // watchdog cut the connection every 32 s and photo uploads never got their answer.
            if ("id".equals(e.getKey()) && e.getValue() != null) {
                writeBytes(o, utf8(e.getValue()));
            } else {
                writeToken(o, bmpOnly(e.getValue()));
            }
        }
    }

    /**
     * WhatsApp 2.11 stalls reading an attribute that holds a 4-byte UTF-8 sequence (emoji outside the BMP in a
     * group subject or push name), so those characters become U+FFFD there. Node data (message text) is not
     * touched.
     */
    static String bmpOnly(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isSurrogate(c)) {
                if (sb == null) {
                    sb = new StringBuilder(s.length());
                    sb.append(s, 0, i);
                }
                if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                    i++;
                }
                sb.append('\uFFFD');
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? s : sb.toString();
    }

    private void writeListStart(ByteArrayOutputStream o, int size) throws IOException {
        if (size == 0) {
            o.write(0);
        } else if (size < 256) {
            o.write(0xF8);
            o.write(size & 0xFF);
        } else {
            o.write(0xF9);
            o.write((size >> 8) & 0xFF);
            o.write(size & 0xFF);
        }
    }

    private void writeToken(ByteArrayOutputStream o, String value) throws IOException {
        if (value == null) {
            o.write(0);
            return;
        }
        Integer idx = tokens.get(value);
        if (idx != null) {
            int i = idx.intValue();
            if (i < 0x100) {
                o.write(i);
            } else {
                int rel = i - 0x100;
                o.write(0xEC + (rel / 0x100));
                o.write(rel % 0x100);
            }
            return;
        }
        int at = value.indexOf('@');
        if (at >= 0) {
            String user = value.substring(0, at);
            String server = value.substring(at + 1);
            o.write(0xFA);
            if (user.length() > 0) {
                writeToken(o, user);
            } else {
                o.write(0);
            }
            writeToken(o, server);
            return;
        }
        writeBytes(o, utf8(value));
    }

    private void writeBytes(ByteArrayOutputStream o, byte[] bytes) throws IOException {
        if (bytes.length >= 0x100) {
            o.write(0xFD);
            o.write((bytes.length >> 16) & 0xFF);
            o.write((bytes.length >> 8) & 0xFF);
            o.write(bytes.length & 0xFF);
        } else {
            o.write(0xFC);
            o.write(bytes.length & 0xFF);
        }
        o.write(bytes);
    }

    public static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unsupported", e);
        }
    }
}
