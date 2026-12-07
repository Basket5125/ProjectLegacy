package net.ple.tweaks.instagram;

import java.io.ByteArrayOutputStream;

/** Standard base64 (android.util.Base64 is not on the JVM test path and java.util.Base64 needs API 26). */
final class B64 {
    private static final String ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    private B64() {
    }

    static String encode(byte[] in) {
        StringBuilder b = new StringBuilder((in.length + 2) / 3 * 4);
        for (int i = 0; i < in.length; i += 3) {
            int n = (in[i] & 0xff) << 16 | (i + 1 < in.length ? (in[i + 1] & 0xff) << 8 : 0)
                    | (i + 2 < in.length ? in[i + 2] & 0xff : 0);
            b.append(ABC.charAt(n >> 18 & 63)).append(ABC.charAt(n >> 12 & 63));
            b.append(i + 1 < in.length ? ABC.charAt(n >> 6 & 63) : '=');
            b.append(i + 2 < in.length ? ABC.charAt(n & 63) : '=');
        }
        return b.toString();
    }

    /** Accepts the standard and URL-safe alphabets; skips padding and whitespace. */
    static byte[] decode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length() * 3 / 4);
        int acc = 0;
        int bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int v = c == '-' ? 62 : c == '_' ? 63 : ABC.indexOf(c);
            if (v < 0) {
                continue;
            }
            acc = acc << 6 | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write(acc >> bits & 0xff);
            }
        }
        return out.toByteArray();
    }
}
