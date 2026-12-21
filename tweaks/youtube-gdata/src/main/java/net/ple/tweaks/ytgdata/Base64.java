package net.ple.tweaks.ytgdata;

/** The part of android.util.Base64 the proxy uses (encodeToString with NO_WRAP / URL_SAFE / NO_PADDING). */
final class Base64 {

    static final int DEFAULT = 0;
    static final int NO_PADDING = 1;
    static final int NO_WRAP = 2;
    static final int URL_SAFE = 8;

    private static final char[] STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final char[] URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private Base64() {
    }

    static String encodeToString(byte[] in, int flags) {
        char[] table = (flags & URL_SAFE) != 0 ? URL : STD;
        boolean pad = (flags & NO_PADDING) == 0;
        StringBuilder sb = new StringBuilder((in.length + 2) / 3 * 4 + 1);
        for (int i = 0; i < in.length; i += 3) {
            int b0 = in[i] & 0xff;
            int b1 = i + 1 < in.length ? in[i + 1] & 0xff : 0;
            int b2 = i + 2 < in.length ? in[i + 2] & 0xff : 0;
            sb.append(table[b0 >> 2]).append(table[((b0 & 3) << 4) | (b1 >> 4)]);
            if (i + 1 < in.length) {
                sb.append(table[((b1 & 15) << 2) | (b2 >> 6)]);
            } else if (pad) {
                sb.append('=');
            }
            if (i + 2 < in.length) {
                sb.append(table[b2 & 63]);
            } else if (pad) {
                sb.append('=');
            }
        }
        if ((flags & NO_WRAP) == 0) {
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Decodes standard or URL-safe Base64, padded or not; whitespace is skipped. */
    static byte[] decode(String in, int flags) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(in.length() * 3 / 4);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            int v;
            if (c >= 'A' && c <= 'Z') v = c - 'A';
            else if (c >= 'a' && c <= 'z') v = c - 'a' + 26;
            else if (c >= '0' && c <= '9') v = c - '0' + 52;
            else if (c == '+' || c == '-') v = 62;
            else if (c == '/' || c == '_') v = 63;
            else if (c == '=') break;
            else if (c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
            else throw new IllegalArgumentException("bad base-64");
            buffer = (buffer << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xff);
            }
        }
        return out.toByteArray();
    }
}
