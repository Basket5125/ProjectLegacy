package net.ple.tweaks.whatsapp.wauth;

import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * PBKDF2 with HMAC-SHA1 (PKCS#5 v2), implemented directly so it runs on API 9 without relying on a
 * {@code PBKDF2WithHmacSHA1} {@code SecretKeyFactory} (added later). WhatsApp 2.11 derives its WAUTH-2 keys with
 * SpongyCastle's {@code PKCS5S2ParametersGenerator}, which is this algorithm.
 */
public final class Pbkdf2 {

    private Pbkdf2() {
    }

    public static byte[] derive(byte[] password, byte[] salt, int iterations, int dkLenBytes) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(password.length == 0 ? new byte[1] : password, "HmacSHA1"));
            int hLen = mac.getMacLength();
            int blocks = (dkLenBytes + hLen - 1) / hLen;
            byte[] out = new byte[blocks * hLen];
            byte[] block = new byte[salt.length + 4];
            System.arraycopy(salt, 0, block, 0, salt.length);
            for (int i = 1; i <= blocks; i++) {
                block[salt.length] = (byte) (i >>> 24);
                block[salt.length + 1] = (byte) (i >>> 16);
                block[salt.length + 2] = (byte) (i >>> 8);
                block[salt.length + 3] = (byte) i;
                byte[] u = mac.doFinal(block);
                byte[] t = u.clone();
                for (int c = 1; c < iterations; c++) {
                    u = mac.doFinal(u);
                    for (int k = 0; k < t.length; k++) {
                        t[k] ^= u[k];
                    }
                }
                System.arraycopy(t, 0, out, (i - 1) * hLen, hLen);
            }
            if (out.length == dkLenBytes) {
                return out;
            }
            byte[] trimmed = new byte[dkLenBytes];
            System.arraycopy(out, 0, trimmed, 0, dkLenBytes);
            return trimmed;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("HmacSHA1 unavailable", e);
        } catch (InvalidKeyException e) {
            throw new IllegalStateException("PBKDF2 key setup failed", e);
        }
    }
}
