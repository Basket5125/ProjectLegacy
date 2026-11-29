package net.ple.format.util;

/**
 * Standard Base64 (RFC 4648 §4) with mandatory padding and no whitespace. Decoding is strict: every input
 * has exactly one valid encoding, so signatures and keys have a single canonical textual form.
 *
 * <p>{@code java.util.Base64} is API 26 and {@code android.util.Base64} is Android-only, hence this class.
 */
public final class Base64Strict {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] DECODE = new int[128];

    static {
        for (int i = 0; i < DECODE.length; i++) {
            DECODE[i] = -1;
        }
        for (int i = 0; i < ALPHABET.length; i++) {
            DECODE[ALPHABET[i]] = i;
        }
    }

    private Base64Strict() {
    }

    public static String encode(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        int i = 0;
        for (; i + 2 < data.length; i += 3) {
            int n = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8) | (data[i + 2] & 0xff);
            sb.append(ALPHABET[n >>> 18]).append(ALPHABET[(n >>> 12) & 63])
                    .append(ALPHABET[(n >>> 6) & 63]).append(ALPHABET[n & 63]);
        }
        int rest = data.length - i;
        if (rest == 1) {
            int n = (data[i] & 0xff) << 16;
            sb.append(ALPHABET[n >>> 18]).append(ALPHABET[(n >>> 12) & 63]).append("==");
        } else if (rest == 2) {
            int n = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8);
            sb.append(ALPHABET[n >>> 18]).append(ALPHABET[(n >>> 12) & 63]).append(ALPHABET[(n >>> 6) & 63])
                    .append('=');
        }
        return sb.toString();
    }

    /**
     * Strictly decodes padded standard Base64.
     *
     * @throws IllegalArgumentException for wrong length, characters outside the alphabet, misplaced padding
     *         or non-zero padding bits (non-canonical encoding)
     */
    public static byte[] decode(String s) {
        int len = s.length();
        if (len % 4 != 0) {
            throw new IllegalArgumentException("Base64 length must be a multiple of 4");
        }
        if (len == 0) {
            return new byte[0];
        }
        int pad = 0;
        if (s.charAt(len - 1) == '=') {
            pad = s.charAt(len - 2) == '=' ? 2 : 1;
        }
        byte[] out = new byte[len / 4 * 3 - pad];
        int o = 0;
        for (int i = 0; i < len; i += 4) {
            boolean last = i + 4 == len;
            int c0 = value(s, i);
            int c1 = value(s, i + 1);
            int c2 = last && pad == 2 ? 0 : value(s, i + 2);
            int c3 = last && pad >= 1 ? 0 : value(s, i + 3);
            int n = (c0 << 18) | (c1 << 12) | (c2 << 6) | c3;
            out[o++] = (byte) (n >>> 16);
            if (!(last && pad == 2)) {
                out[o++] = (byte) (n >>> 8);
            } else if ((n & 0xffff) != 0) {
                throw new IllegalArgumentException("Non-canonical Base64 padding bits");
            }
            if (!(last && pad >= 1)) {
                out[o++] = (byte) n;
            } else if (pad == 1 && (n & 0xff) != 0) {
                throw new IllegalArgumentException("Non-canonical Base64 padding bits");
            }
        }
        return out;
    }

    private static int value(String s, int index) {
        char c = s.charAt(index);
        int v = c < 128 ? DECODE[c] : -1;
        if (v < 0) {
            throw new IllegalArgumentException("Invalid Base64 character at " + index);
        }
        return v;
    }
}
