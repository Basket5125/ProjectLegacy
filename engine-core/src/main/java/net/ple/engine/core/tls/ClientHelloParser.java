package net.ple.engine.core.tls;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses the TLS ClientHello from the first bytes of a connection, before handing them to {@code SSLEngine}
 * (prompt §5.3: SNI first, then local-address fallback). Handles a ClientHello fragmented across several
 * handshake records. Never looks past {@link #MAX_PEEK} bytes; every length field is bounds-checked.
 */
public final class ClientHelloParser {

    /** Upper bound of ClientHello handshake bytes buffered while looking for a complete message. */
    public static final int MAX_PEEK = 16 * 1024;

    private static final int CONTENT_HANDSHAKE = 22;
    private static final int HANDSHAKE_CLIENT_HELLO = 1;
    private static final int EXT_SERVER_NAME = 0;
    private static final int EXT_ALPN = 16;
    private static final int EXT_SUPPORTED_VERSIONS = 43;
    private static final int MAX_RECORD = 16384 + 2048;

    private ClientHelloParser() {
    }

    /** Parses {@code len} bytes starting at {@code off}. */
    public static ClientHello parse(byte[] buf, int off, int len) {
        if (len <= 0) {
            return ClientHello.of(ClientHello.Status.NEED_MORE, null);
        }
        int first = buf[off] & 0xff;
        if (first != CONTENT_HANDSHAKE) {
            if ((first & 0x80) != 0) {
                if (len < 3) {
                    return ClientHello.of(ClientHello.Status.NEED_MORE, null);
                }
                if ((buf[off + 2] & 0xff) == 1) {
                    return ClientHello.of(ClientHello.Status.SSLV2_HELLO, null);
                }
            }
            return ClientHello.of(ClientHello.Status.NOT_TLS, "first byte 0x" + Integer.toHexString(first));
        }
        // Reassemble handshake bytes from consecutive handshake records.
        byte[] hs = new byte[MAX_PEEK];
        int hsLen = 0;
        int pos = off;
        int end = off + len;
        int needed = -1;
        while (true) {
            if (pos + 5 > end) {
                return ClientHello.of(ClientHello.Status.NEED_MORE, null);
            }
            int type = buf[pos] & 0xff;
            int major = buf[pos + 1] & 0xff;
            int recLen = u16(buf, pos + 3);
            if (type != CONTENT_HANDSHAKE) {
                return malformed("non-handshake record before ClientHello completed");
            }
            if (major != 3) {
                return malformed("record version major " + major);
            }
            if (recLen == 0 || recLen > MAX_RECORD) {
                return malformed("record length " + recLen);
            }
            int take = needed >= 0 ? Math.min(recLen, needed - hsLen) : recLen;
            if (hsLen + take > hs.length) {
                return malformed("ClientHello larger than " + MAX_PEEK + " bytes");
            }
            if (pos + 5 + recLen > end) {
                return ClientHello.of(ClientHello.Status.NEED_MORE, null);
            }
            System.arraycopy(buf, pos + 5, hs, hsLen, take);
            hsLen += take;
            pos += 5 + recLen;
            if (needed < 0 && hsLen >= 4) {
                if ((hs[0] & 0xff) != HANDSHAKE_CLIENT_HELLO) {
                    return malformed("first handshake message type " + (hs[0] & 0xff));
                }
                needed = 4 + u24(hs, 1);
                if (needed > MAX_PEEK) {
                    return malformed("ClientHello larger than " + MAX_PEEK + " bytes");
                }
            }
            if (needed >= 0 && hsLen >= needed) {
                return parseBody(hs, 4, needed, pos - off);
            }
        }
    }

    /** Upper bound of raw bytes (records incl. headers) the caller should buffer before giving up. */
    public static int maxRawBytes() {
        // Worst case: the ClientHello split into 1-byte records, each with a 5-byte header.
        return MAX_PEEK * 6;
    }

    private static ClientHello malformed(String why) {
        return ClientHello.of(ClientHello.Status.MALFORMED, why);
    }

    private static ClientHello parseBody(byte[] b, int start, int end, int consumed) {
        try {
            Cursor c = new Cursor(b, start, end);
            int legacyVersion = c.u16();
            c.skip(32);
            c.skip(c.u8Max(32, "session id"));
            int suites = c.u16();
            if (suites < 2 || (suites & 1) != 0) {
                return malformed("cipher suites length " + suites);
            }
            c.skip(suites);
            int compressions = c.u8();
            if (compressions < 1) {
                return malformed("no compression methods");
            }
            c.skip(compressions);
            String sni = null;
            boolean alpn = false;
            List<Integer> versions = new ArrayList<Integer>();
            if (c.remaining() > 0) {
                int extLen = c.u16();
                if (extLen != c.remaining()) {
                    return malformed("extensions length mismatch");
                }
                while (c.remaining() > 0) {
                    int type = c.u16();
                    int len = c.u16();
                    Cursor e = c.slice(len);
                    if (type == EXT_SERVER_NAME && len > 0) {
                        sni = parseServerName(e);
                    } else if (type == EXT_ALPN) {
                        alpn = true;
                    } else if (type == EXT_SUPPORTED_VERSIONS) {
                        int listLen = e.u8();
                        if ((listLen & 1) != 0) {
                            return malformed("supported_versions length");
                        }
                        Cursor list = e.slice(listLen);
                        while (list.remaining() > 0) {
                            versions.add(list.u16());
                        }
                    }
                }
            }
            return new ClientHello(ClientHello.Status.CLIENT_HELLO, sni, legacyVersion, versions, alpn, consumed,
                    null);
        } catch (IndexOutOfBoundsException e) {
            return malformed("truncated ClientHello: " + e.getMessage());
        }
    }

    private static String parseServerName(Cursor e) {
        int listLen = e.u16();
        Cursor list = e.slice(listLen);
        while (list.remaining() > 0) {
            int nameType = list.u8();
            int nameLen = list.u16();
            Cursor name = list.slice(nameLen);
            if (nameType == 0) {
                return normalizeHost(name.bytes());
            }
        }
        return null;
    }

    /** Lower-cases and validates a DNS host name; returns {@code null} for anything else (IP literals included). */
    public static String normalizeHost(byte[] raw) {
        int len = raw.length;
        if (len > 0 && raw[len - 1] == '.') {
            len--;
        }
        if (len == 0 || len > 253) {
            return null;
        }
        StringBuilder sb = new StringBuilder(len);
        boolean allDigitsOrDots = true;
        for (int i = 0; i < len; i++) {
            int ch = raw[i] & 0xff;
            if (ch >= 'A' && ch <= 'Z') {
                ch += 'a' - 'A';
            }
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '-' || ch == '.';
            if (!ok) {
                return null;
            }
            if (ch != '.' && (ch < '0' || ch > '9')) {
                allDigitsOrDots = false;
            }
            sb.append((char) ch);
        }
        String host = sb.toString();
        if (allDigitsOrDots || host.startsWith(".") || host.indexOf("..") >= 0) {
            return null;
        }
        return host;
    }

    static int u16(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }

    static int u24(byte[] b, int i) {
        return ((b[i] & 0xff) << 16) | ((b[i + 1] & 0xff) << 8) | (b[i + 2] & 0xff);
    }

    /** Bounds-checked reader over a byte range. */
    private static final class Cursor {
        private final byte[] b;
        private int pos;
        private final int end;

        Cursor(byte[] b, int pos, int end) {
            this.b = b;
            this.pos = pos;
            this.end = end;
        }

        int remaining() {
            return end - pos;
        }

        private void need(int n) {
            if (n < 0 || pos + n > end) {
                throw new IndexOutOfBoundsException("need " + n + " bytes at " + pos + ", have " + remaining());
            }
        }

        int u8() {
            need(1);
            return b[pos++] & 0xff;
        }

        int u8Max(int max, String what) {
            int v = u8();
            if (v > max) {
                throw new IndexOutOfBoundsException(what + " length " + v);
            }
            return v;
        }

        int u16() {
            need(2);
            int v = ClientHelloParser.u16(b, pos);
            pos += 2;
            return v;
        }

        void skip(int n) {
            need(n);
            pos += n;
        }

        Cursor slice(int n) {
            need(n);
            Cursor c = new Cursor(b, pos, pos + n);
            pos += n;
            return c;
        }

        byte[] bytes() {
            byte[] out = new byte[remaining()];
            System.arraycopy(b, pos, out, 0, out.length);
            pos = end;
            return out;
        }
    }
}
