package net.ple.tweaks.whatsapp.wauth;

import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import net.ple.tweaks.whatsapp.funxmpp.FunXmppException;
import net.ple.tweaks.whatsapp.funxmpp.MessageCipher;

/**
 * The WAUTH-2 per-frame encryption of WhatsApp 2.11, reconstructed from {@code com.whatsapp.rdb} / {@code qg}.
 *
 * <p>Four 20-byte keys are derived with {@link Pbkdf2#derive} from the login password and the server challenge
 * (nonce): {@code key_i = PBKDF2(password, nonce || i, 2, 20)} for {@code i in 1..4}. Each direction has its own
 * RC4 stream (drop {@value Rc4#DROP}) and its own HMAC-SHA1 key and 32-bit frame counter. A frame's MAC is the
 * first 4 bytes of {@code HMAC(counter_be32 || ciphertext)}.
 *
 * <p>This class is the engine ("real server") side of the conversation, the mirror of the unmodified client:
 * <ul>
 *   <li>Server &rarr; client (this {@link #encode}): cipher key3, MAC key4, wire = {@code ciphertext || mac}.</li>
 *   <li>Client &rarr; server (this {@link #decode}): cipher key1, MAC key2, wire = {@code mac || ciphertext}.</li>
 * </ul>
 *
 * <p><b>Status:</b> the key derivation, RC4 drop768 and HMAC primitives are covered by known-answer tests. The
 * direction-to-key mapping and MAC placement above are read from the 2.11 bytecode and still need confirmation
 * against a live handshake capture before 1:1 messaging can be declared working (see ADR-0018).
 */
public final class KeyStream implements MessageCipher {

    private final Rc4 outCipher;
    private final Rc4 inCipher;
    private final byte[] outMacKey;
    private final byte[] inMacKey;
    private int outCounter;
    private int inCounter;

    public KeyStream(byte[] password, byte[] nonce) {
        byte[] k1 = key(password, nonce, 1);
        byte[] k2 = key(password, nonce, 2);
        byte[] k3 = key(password, nonce, 3);
        byte[] k4 = key(password, nonce, 4);
        this.outCipher = new Rc4(k3, Rc4.DROP);
        this.outMacKey = k4;
        this.inCipher = new Rc4(k1, Rc4.DROP);
        this.inMacKey = k2;
    }

    private static byte[] key(byte[] password, byte[] nonce, int i) {
        byte[] salt = new byte[nonce.length + 1];
        System.arraycopy(nonce, 0, salt, 0, nonce.length);
        salt[nonce.length] = (byte) i;
        return Pbkdf2.derive(password, salt, 2, 20);
    }

    /**
     * Server to client: ciphertext, then the 4-byte MAC (WhatsApp 2.11 {@code fkb.b(int)} checks the last four
     * bytes of the frame).
     */
    @Override
    public byte[] encode(byte[] plaintext) {
        byte[] ciphertext = plaintext.clone();
        outCipher.process(ciphertext, 0, ciphertext.length);
        byte[] mac = mac(outMacKey, outCounter++, ciphertext);
        byte[] wire = new byte[ciphertext.length + 4];
        System.arraycopy(ciphertext, 0, wire, 0, ciphertext.length);
        System.arraycopy(mac, 0, wire, ciphertext.length, 4);
        return wire;
    }

    /** Client to server stream frames: the ciphertext comes first and the 4-byte MAC is appended ({@code zv.a}). */
    @Override
    public byte[] decode(byte[] onWire) throws FunXmppException {
        return decode(onWire, onWire.length - 4, 0);
    }

    /** The login {@code response} (and a resumed {@code auth}) carries its MAC first ({@code qg.a}). */
    public byte[] decodeAuth(byte[] onWire) throws FunXmppException {
        return decode(onWire, 0, 4);
    }

    private byte[] decode(byte[] onWire, int macOffset, int dataOffset) throws FunXmppException {
        if (onWire.length < 4) {
            throw new FunXmppException("Encrypted frame too short");
        }
        int clen = onWire.length - 4;
        byte[] ciphertext = new byte[clen];
        System.arraycopy(onWire, dataOffset, ciphertext, 0, clen);
        byte[] expected = mac(inMacKey, inCounter++, ciphertext);
        for (int i = 0; i < 4; i++) {
            if (onWire[macOffset + i] != expected[i]) {
                throw new FunXmppException("MAC mismatch on incoming frame");
            }
        }
        inCipher.process(ciphertext, 0, clen);
        return ciphertext;
    }

    private static byte[] mac(byte[] key, int counter, byte[] ciphertext) {
        try {
            Mac m = Mac.getInstance("HmacSHA1");
            m.init(new SecretKeySpec(key, "HmacSHA1"));
            m.update(ciphertext);
            byte[] ctr = {(byte) (counter >>> 24), (byte) (counter >>> 16), (byte) (counter >>> 8), (byte) counter};
            m.update(ctr);
            byte[] full = m.doFinal();
            byte[] out = new byte[4];
            System.arraycopy(full, 0, out, 0, 4);
            return out;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("HmacSHA1 unavailable", e);
        } catch (InvalidKeyException e) {
            throw new IllegalStateException("HMAC key setup failed", e);
        }
    }
}
