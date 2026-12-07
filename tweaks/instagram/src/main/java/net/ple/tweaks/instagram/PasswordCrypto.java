package net.ple.tweaks.instagram;

import java.io.UnsupportedEncodingException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Today's login wants {@code enc_password=#PWD_INSTAGRAM:4:<time>:<base64>}: a random AES-256 key wrapped with the
 * server's RSA key (published in the {@code ig-set-password-encryption-*} response headers), and the password
 * sealed with AES-GCM (the time as associated data). API 9's javax.crypto has RSA/PKCS1 and AES/ECB but not GCM,
 * and the engine's Bouncy Castle is not visible to tweaks, so GCM is built here from AES/ECB (NIST SP 800-38D).
 */
final class PasswordCrypto {
    private PasswordCrypto() {
    }

    static String encrypt(String password, int keyId, String pubKeyHeader, long time, SecureRandom rnd)
            throws GeneralSecurityException {
        byte[] key = new byte[32];
        byte[] iv = new byte[12];
        rnd.nextBytes(key);
        rnd.nextBytes(iv);
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, publicKey(pubKeyHeader), rnd);
        byte[] wrapped = rsa.doFinal(key);
        byte[] sealed = gcmEncrypt(key, iv, utf8(String.valueOf(time)), utf8(password));
        int tagAt = sealed.length - 16;
        byte[] out = new byte[1 + 1 + 12 + 2 + wrapped.length + 16 + tagAt];
        int p = 0;
        out[p++] = 1;
        out[p++] = (byte) keyId;
        System.arraycopy(iv, 0, out, p, 12);
        p += 12;
        out[p++] = (byte) (wrapped.length & 0xff);
        out[p++] = (byte) ((wrapped.length >> 8) & 0xff);
        System.arraycopy(wrapped, 0, out, p, wrapped.length);
        p += wrapped.length;
        System.arraycopy(sealed, tagAt, out, p, 16);
        p += 16;
        System.arraycopy(sealed, 0, out, p, tagAt);
        return "#PWD_INSTAGRAM:4:" + time + ":" + B64.encode(out);
    }

    /** The header value is base64 of a PEM "PUBLIC KEY" block. */
    static PublicKey publicKey(String header) throws GeneralSecurityException {
        String pem;
        try {
            pem = new String(B64.decode(header.trim()), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder b = new StringBuilder();
        for (String line : pem.split("\n")) {
            if (!line.startsWith("-----")) {
                b.append(line.trim());
            }
        }
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(B64.decode(b.toString())));
    }

    /** AES-GCM with a 96-bit IV and a 128-bit tag; returns ciphertext followed by the tag. */
    static byte[] gcmEncrypt(byte[] key, byte[] iv, byte[] aad, byte[] plain) throws GeneralSecurityException {
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        byte[] h = aes.doFinal(new byte[16]);
        byte[] j0 = new byte[16];
        System.arraycopy(iv, 0, j0, 0, 12);
        j0[15] = 1;
        byte[] out = new byte[plain.length + 16];
        byte[] ctr = j0.clone();
        for (int off = 0; off < plain.length; off += 16) {
            inc32(ctr);
            byte[] ks = aes.doFinal(ctr);
            for (int i = 0; i < 16 && off + i < plain.length; i++) {
                out[off + i] = (byte) (plain[off + i] ^ ks[i]);
            }
        }
        byte[] y = new byte[16];
        ghash(y, h, aad, aad.length);
        ghash(y, h, out, plain.length);
        byte[] len = new byte[16];
        putLong(len, 0, (long) aad.length * 8);
        putLong(len, 8, (long) plain.length * 8);
        ghash(y, h, len, 16);
        byte[] s = aes.doFinal(j0);
        for (int i = 0; i < 16; i++) {
            out[plain.length + i] = (byte) (y[i] ^ s[i]);
        }
        return out;
    }

    private static void ghash(byte[] y, byte[] h, byte[] data, int n) {
        for (int off = 0; off < n; off += 16) {
            for (int i = 0; i < 16 && off + i < n; i++) {
                y[i] ^= data[off + i];
            }
            mul(y, h);
        }
    }

    /** x = x * h in GF(2^128) with the GCM bit order. */
    private static void mul(byte[] x, byte[] h) {
        byte[] z = new byte[16];
        byte[] v = h.clone();
        for (int i = 0; i < 128; i++) {
            if (((x[i >> 3] >> (7 - (i & 7))) & 1) != 0) {
                for (int k = 0; k < 16; k++) {
                    z[k] ^= v[k];
                }
            }
            boolean lsb = (v[15] & 1) != 0;
            for (int k = 15; k > 0; k--) {
                v[k] = (byte) (((v[k] & 0xff) >>> 1) | ((v[k - 1] & 1) << 7));
            }
            v[0] = (byte) ((v[0] & 0xff) >>> 1);
            if (lsb) {
                v[0] ^= (byte) 0xe1;
            }
        }
        System.arraycopy(z, 0, x, 0, 16);
    }

    private static void inc32(byte[] c) {
        for (int i = 15; i >= 12; i--) {
            if (++c[i] != 0) {
                return;
            }
        }
    }

    private static void putLong(byte[] b, int at, long v) {
        for (int i = 7; i >= 0; i--) {
            b[at + i] = (byte) v;
            v >>>= 8;
        }
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
