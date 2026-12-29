package net.ple.tweaks.whatsapp.funxmpp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Parses the FunXMPP wire format produced by WhatsApp Android 2.11 ({@code com.whatsapp.fkb}): reads a 3-byte
 * frame header, optionally decrypts the payload through the {@link MessageCipher}, and decodes the token-compressed
 * stanza tree. Mirrors {@link FunXmppWriter} byte-for-byte.
 *
 * <p>Not thread-safe; one reader serves one connection.
 */
public final class FunXmppReader {

    private final InputStream in;
    private MessageCipher cipher;
    private String[] primary = FunXmppTokens.PRIMARY;
    private String[] secondary = FunXmppTokens.SECONDARY;
    private int dictionary = FunXmppWriter.MAGIC[3];

    public FunXmppReader(InputStream in) {
        this.in = in;
    }

    public void enableEncryption(MessageCipher cipher) {
        this.cipher = cipher;
    }

    /** Dictionary version named in the client's magic (4 for 2.11, 5 for 2.12.146). */
    public int dictionary() {
        return dictionary;
    }

    public void useDictionary(int version) {
        dictionary = version;
        primary = FunXmppTokens.primary(version);
        secondary = FunXmppTokens.secondary(version);
    }

    /** Reads the 4-byte magic and the opening stream-start stanza; returns its attributes. */
    public Map<String, String> readStreamStart() throws IOException {
        return readStreamStart(true);
    }

    /** Reads the opening stream-start stanza, preceded by the magic when {@code withMagic} (client side). */
    public Map<String, String> readStreamStart(boolean withMagic) throws IOException {
        if (withMagic) {
            byte[] magic = new byte[4];
            readFully(in, magic);
            if (magic[0] != FunXmppWriter.MAGIC[0] || magic[1] != FunXmppWriter.MAGIC[1]) {
                throw new FunXmppException("Bad FunXMPP magic");
            }
            useDictionary(magic[3]);
        }
        byte[] payload = readFramePayload(false);
        ByteArrayInputStream p = new ByteArrayInputStream(payload);
        int size = readListSize(p.read(), p);
        int marker = p.read();
        if (marker != FunXmppWriter.STREAM_START) {
            throw new FunXmppException("Expected STREAM_START, got " + marker);
        }
        Map<String, String> attrs = new LinkedHashMap<String, String>();
        int attrCount = (size - 1) / 2;
        for (int i = 0; i < attrCount; i++) {
            String k = readToken(p);
            attrs.put(k, readToken(p));
        }
        return attrs;
    }

    /** Reads one framed stanza, or null at the end of the stream. */
    public Node readNode() throws IOException {
        while (true) {
            Node n = readOneFrame();
            if (n != EMPTY) {
                return n;
            }
        }
    }

    /** Marker for a frame with no stanza (the 2.11 keep-alive is an empty frame). */
    private static final Node EMPTY = Node.of("");

    /** Header flag of a frame that carries a part of a stanza (2.12); an empty one ends the stanza. */
    private static final int PART = 0x100000;
    /** Header flag of a zlib-compressed frame (2.12, which sends its large stanzas so). */
    private static final int COMPRESSED = 0x400000;
    private static final int MAX_STANZA = 4 * 1024 * 1024;

    private Node readOneFrame() throws IOException {
        ByteArrayOutputStream parts = null;
        while (true) {
            int h0 = in.read();
            if (h0 < 0) {
                return null;
            }
            int h1 = in.read();
            int h2 = in.read();
            if (h1 < 0 || h2 < 0) {
                throw new FunXmppException("Truncated frame header");
            }
            int header = (h0 << 16) | (h1 << 8) | h2;
            byte[] body = new byte[header & 0xFFFFF];
            readFully(in, body);
            // The part that ends a stanza is empty and says "encrypted", but there is nothing in it to decode.
            if ((header & 0x800000) != 0 && body.length > 0) {
                if (cipher == null) {
                    throw new FunXmppException("Encrypted frame before handshake completed");
                }
                body = cipher.decode(body);
            }
            if ((header & COMPRESSED) != 0 && body.length > 0) {
                body = inflate(body);
            }
            if ((header & PART) != 0 && body.length > 0) {
                if (parts == null) {
                    parts = new ByteArrayOutputStream();
                }
                if (parts.size() + body.length > MAX_STANZA) {
                    throw new FunXmppException("Stanza too long");
                }
                parts.write(body, 0, body.length);
                continue;
            }
            if (parts != null) {
                body = parts.toByteArray();
            }
            return body.length == 0 ? EMPTY : readNodeFrom(new ByteArrayInputStream(body));
        }
    }

    private static byte[] inflate(byte[] body) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(body);
            ByteArrayOutputStream out = new ByteArrayOutputStream(body.length * 3);
            byte[] buf = new byte[4096];
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0 && !inflater.finished() || out.size() + n > MAX_STANZA) {
                    throw new FunXmppException("Bad compressed frame");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new FunXmppException("Bad compressed frame: " + e.getMessage());
        } finally {
            inflater.end();
        }
    }

    private byte[] readFramePayload(boolean allowEncrypted) throws IOException {
        int h0 = in.read();
        if (h0 < 0) {
            throw new FunXmppException("Truncated frame");
        }
        int header = (h0 << 16) | (in.read() << 8) | in.read();
        int length = header & 0xFFFFF;
        byte[] body = new byte[length];
        readFully(in, body);
        return body;
    }

    private Node readNodeFrom(ByteArrayInputStream p) throws IOException {
        int size = readListSize(p.read(), p);
        int tagByte = p.read();
        if (tagByte == 2) {
            return null; // stream end
        }
        String tag = readToken(p, tagByte);
        int attrCount = (size - 1) / 2;
        Map<String, String> attrs = new LinkedHashMap<String, String>();
        for (int i = 0; i < attrCount; i++) {
            String k = readToken(p);
            attrs.put(k, readToken(p));
        }
        if (size % 2 == 1) {
            return new Node(tag, attrs, null, null);
        }
        int v = p.read();
        if (isListToken(v)) {
            int childCount = readListSize(v, p);
            List<Node> children = new ArrayList<Node>(childCount);
            for (int i = 0; i < childCount; i++) {
                children.add(readNodeFrom(p));
            }
            return new Node(tag, attrs, children, null);
        }
        if (v == 0xFC) {
            byte[] data = new byte[read1(p)];
            readFully(p, data);
            return new Node(tag, attrs, null, data);
        }
        if (v == 0xFD) {
            byte[] data = new byte[read3(p)];
            readFully(p, data);
            return new Node(tag, attrs, null, data);
        }
        if (v == 0xFE) {
            byte[] data = new byte[read4(p)];
            readFully(p, data);
            return new Node(tag, attrs, null, data);
        }
        // A dictionary/token word used as element text: store its UTF-8 bytes as data.
        String text = readToken(p, v);
        return new Node(tag, attrs, null, FunXmppWriter.utf8(text));
    }

    private static boolean isListToken(int b) {
        return b == 0 || b == 0xF8 || b == 0xF9;
    }

    private int readListSize(int b, ByteArrayInputStream p) throws IOException {
        if (b == 0) {
            return 0;
        }
        if (b == 0xF8) {
            return read1(p);
        }
        if (b == 0xF9) {
            return read2(p);
        }
        throw new FunXmppException("Invalid list size token " + b);
    }

    private String readToken(ByteArrayInputStream p) throws IOException {
        return readToken(p, p.read());
    }

    private String readToken(ByteArrayInputStream p, int b) throws IOException {
        if (b < 0) {
            throw new FunXmppException("Unexpected end of stanza");
        }
        if (b == 0) {
            return null;
        }
        if (b >= 3 && b < 0xEC) {
            if (b >= primary.length) {
                throw new FunXmppException("Primary token out of range: " + b);
            }
            return primary[b];
        }
        if (b >= 0xEC && b <= 0xEF) {
            int idx = (b - 0xEC) * 0x100 + read1(p);
            if (idx >= secondary.length) {
                throw new FunXmppException("Secondary token out of range: " + idx);
            }
            return secondary[idx];
        }
        if (b == 0xFA) {
            String user = readToken(p);
            String server = readToken(p);
            return user == null ? server : user + "@" + server;
        }
        if (b == 0xFC) {
            byte[] bytes = new byte[read1(p)];
            readFully(p, bytes);
            return utf8(bytes);
        }
        if (b == 0xFD) {
            byte[] bytes = new byte[read3(p)];
            readFully(p, bytes);
            return utf8(bytes);
        }
        if (b == 0xFF) {
            return packed(p);
        }
        throw new FunXmppException("Unknown token byte " + b);
    }

    /**
     * Digits, '-' and '.' at two per byte, high half first (2.12, dictionary 5). The length byte counts the bytes;
     * its top bit says that the last half is padding.
     */
    private static String packed(ByteArrayInputStream p) throws IOException {
        int head = read1(p);
        byte[] bytes = new byte[head & 0x7F];
        readFully(p, bytes);
        int n = bytes.length * 2 - (head >> 7);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int half = i % 2 == 0 ? (bytes[i / 2] >> 4) & 0xF : bytes[i / 2] & 0xF;
            if (half > 11) {
                throw new FunXmppException("Bad packed digit " + half);
            }
            sb.append("0123456789-.".charAt(half));
        }
        return sb.toString();
    }

    private static int read1(InputStream p) throws IOException {
        int v = p.read();
        if (v < 0) {
            throw new FunXmppException("Truncated length");
        }
        return v;
    }

    private static int read2(InputStream p) throws IOException {
        return (read1(p) << 8) | read1(p);
    }

    private static int read3(InputStream p) throws IOException {
        return (read1(p) << 16) | (read1(p) << 8) | read1(p);
    }

    private static int read4(InputStream p) throws IOException {
        int n = ((read1(p) & 0x7F) << 24) | read3(p);
        if (n > 0xFFFFF) { // No frame is longer than this.
            throw new FunXmppException("Element too long: " + n);
        }
        return n;
    }

    private static void readFully(InputStream p, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = p.read(buf, off, buf.length - off);
            if (n < 0) {
                throw new FunXmppException("Truncated frame body");
            }
            off += n;
        }
    }

    private static String utf8(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unsupported", e);
        }
    }
}
