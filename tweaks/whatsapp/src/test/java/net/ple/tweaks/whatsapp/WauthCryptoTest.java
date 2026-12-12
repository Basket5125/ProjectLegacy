package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import net.ple.tweaks.whatsapp.funxmpp.FunXmppException;
import net.ple.tweaks.whatsapp.wauth.KeyStream;
import net.ple.tweaks.whatsapp.wauth.Pbkdf2;
import net.ple.tweaks.whatsapp.wauth.Rc4;

class WauthCryptoTest {

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    private static byte[] ascii(String s) {
        try {
            return s.getBytes("US-ASCII");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void rc4MatchesClassicVector() {
        // Key = "Key", Plaintext = "Plaintext" -> ciphertext BBF316E8D940AF0AD3 (well-known RC4 vector).
        byte[] buf = ascii("Plaintext");
        new Rc4(ascii("Key"), 0).process(buf, 0, buf.length);
        assertArrayEquals(hex("bbf316e8d940af0ad3"), buf);
    }

    @Test
    void pbkdf2MatchesRfc6070Vector() {
        // RFC 6070: P="password", S="salt", c=1, dkLen=20.
        assertArrayEquals(hex("0c60c80f961f0e71f3a9b524af6012062fe037a6"),
                Pbkdf2.derive(ascii("password"), ascii("salt"), 1, 20));
    }

    @Test
    void pbkdf2MatchesRfc6070IteratedVector() {
        // RFC 6070: P="password", S="salt", c=2, dkLen=20.
        assertArrayEquals(hex("ea6c014dc72d6f8ccd1ed92ace1d41f0d8de8957"),
                Pbkdf2.derive(ascii("password"), ascii("salt"), 2, 20));
    }

    /** Mirror of the client side: produce a client->server frame the engine's KeyStream must accept. */
    private static byte[] clientToServerFrame(Rc4 clientOut, byte[] password, byte[] nonce, int counter,
            byte[] plaintext) throws Exception {
        byte[] k2 = key(password, nonce, 2);
        byte[] ct = plaintext.clone();
        clientOut.process(ct, 0, ct.length);
        javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA1");
        m.init(new javax.crypto.spec.SecretKeySpec(k2, "HmacSHA1"));
        m.update(ct);
        m.update(new byte[] {(byte) (counter >>> 24), (byte) (counter >>> 16), (byte) (counter >>> 8),
                (byte) counter});
        byte[] mac = m.doFinal();
        // Client stream frames carry the MAC after the ciphertext.
        byte[] wire = new byte[ct.length + 4];
        System.arraycopy(ct, 0, wire, 0, ct.length);
        System.arraycopy(mac, 0, wire, ct.length, 4);
        return wire;
    }

    private static byte[] key(byte[] password, byte[] nonce, int i) {
        byte[] salt = new byte[nonce.length + 1];
        System.arraycopy(nonce, 0, salt, 0, nonce.length);
        salt[nonce.length] = (byte) i;
        return Pbkdf2.derive(password, salt, 2, 20);
    }

    @Test
    void keyStreamDecodesClientFrame() throws Exception {
        byte[] password = ascii("secret-password-bytes");
        byte[] nonce = hex("0011223344556677");
        KeyStream server = new KeyStream(password, nonce);
        byte[] plain0 = ascii("<iq type=\"get\"/>");
        byte[] plain1 = ascii("<presence/>");
        // The client's RC4 stream continues across frames, like the real one.
        Rc4 clientOut = new Rc4(key(password, nonce, 1), Rc4.DROP);
        assertArrayEquals(plain0, server.decode(clientToServerFrame(clientOut, password, nonce, 0, plain0)));
        // Per-frame counter must advance on both ends or the MAC check fails on the next frame.
        assertArrayEquals(plain1, server.decode(clientToServerFrame(clientOut, password, nonce, 1, plain1)));
    }

    @Test
    void tamperedFrameIsRejected() throws Exception {
        byte[] password = ascii("secret");
        byte[] nonce = hex("aabbccdd");
        KeyStream server = new KeyStream(password, nonce);
        byte[] frame = clientToServerFrame(new Rc4(key(password, nonce, 1), Rc4.DROP), password, nonce, 0,
                ascii("hello"));
        frame[frame.length - 1] ^= 0x01;
        assertThrows(FunXmppException.class, () -> server.decode(frame));
    }

    @Test
    void encodeIsDeterministicForSameInputs() {
        byte[] p = ascii("pw");
        byte[] n = hex("1234");
        byte[] a = new KeyStream(p, n).encode(ascii("payload"));
        byte[] b = new KeyStream(p, n).encode(ascii("payload"));
        assertArrayEquals(a, b);
        assertEquals(ascii("payload").length + 4, a.length);
    }
}
