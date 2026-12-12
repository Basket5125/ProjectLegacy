package net.ple.tweaks.whatsapp.wauth;

/**
 * RC4 stream cipher with an initial drop, as used by WhatsApp 2.11's WAUTH-2 keystream
 * ({@code com.whatsapp.rdb} over SpongyCastle's RC4). The handshake drops the first 768 bytes of keystream
 * ({@link #DROP}). The same object encrypts a continuous stream across many frames (the keystream never resets).
 */
public final class Rc4 {

    public static final int DROP = 768;

    private final int[] s = new int[256];
    private int i;
    private int j;

    public Rc4(byte[] key, int drop) {
        for (int k = 0; k < 256; k++) {
            s[k] = k;
        }
        int a = 0;
        for (int k = 0; k < 256; k++) {
            a = (a + s[k] + (key[k % key.length] & 0xFF)) & 0xFF;
            int t = s[k];
            s[k] = s[a];
            s[a] = t;
        }
        if (drop > 0) {
            process(new byte[drop], 0, drop);
        }
    }

    /** XORs {@code len} bytes in place starting at {@code off} with the next keystream bytes. */
    public void process(byte[] buf, int off, int len) {
        for (int n = 0; n < len; n++) {
            i = (i + 1) & 0xFF;
            j = (j + s[i]) & 0xFF;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
            int k = s[(s[i] + s[j]) & 0xFF];
            buf[off + n] = (byte) (buf[off + n] ^ k);
        }
    }
}
