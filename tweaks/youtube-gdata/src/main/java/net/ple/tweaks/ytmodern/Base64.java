/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayOutputStream;

final class Base64 {
    static final int DEFAULT = 0;
    static final int NO_PADDING = 1;
    static final int NO_WRAP = 2;
    private static final char[] STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final char[] URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
    static final int URL_SAFE = 8;

    private Base64() {
    }

    public static String encodeToString(byte[] bArr, int i) {
        char[] cArr = (i & URL_SAFE) == 0 ? STD : URL;
        boolean z = (i & 1) == 0;
        StringBuilder sb = new StringBuilder((((bArr.length + 2) / 3) * 4) + 1);
        for (int i2 = 0; i2 < bArr.length; i2 += 3) {
            int i3 = bArr[i2] & 255;
            int i4 = i2 + 1 >= bArr.length ? 0 : bArr[i2 + 1] & 255;
            int i5 = i2 + 2 >= bArr.length ? 0 : bArr[i2 + 2] & 255;
            sb.append(cArr[i3 >> 2]).append(cArr[((i3 & 3) << 4) | (i4 >> 4)]);
            if (i2 + 1 < bArr.length) {
                sb.append(cArr[((i4 & 15) << 2) | (i5 >> 6)]);
            } else if (z) {
                sb.append('=');
            }
            if (i2 + 2 < bArr.length) {
                sb.append(cArr[i5 & 63]);
            } else if (z) {
                sb.append('=');
            }
        }
        if ((i & 2) == 0) {
            sb.append('\n');
        }
        return sb.toString();
    }

    public static byte[] decode(String str, int i) {
        int i2;
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream((str.length() * 3) / 4);
        int i3 = 0;
        int i4 = 0;
        for (int i5 = 0; i5 < str.length(); i5++) {
            char charAt = str.charAt(i5);
            if (charAt >= 'A' && charAt <= 'Z') {
                i2 = charAt - 'A';
            } else if (charAt >= 'a' && charAt <= 'z') {
                i2 = (charAt - 'a') + 26;
            } else if (charAt >= '0' && charAt <= '9') {
                i2 = (charAt - '0') + 52;
            } else if (charAt == '+' || charAt == '-') {
                i2 = 62;
            } else if (charAt == '/' || charAt == '_') {
                i2 = 63;
            } else {
                if (charAt == '=') {
                    break;
                }
                if (charAt != ' ' && charAt != '\n' && charAt != '\r' && charAt != '\t') {
                    throw new IllegalArgumentException("bad base-64");
                }
                continue;
            }
            i3 = (i3 << 6) | i2;
            i4 += 6;
            if (i4 >= URL_SAFE) {
                i4 -= 8;
                byteArrayOutputStream.write((i3 >> i4) & 255);
            }
        }
        return byteArrayOutputStream.toByteArray();
    }
}
