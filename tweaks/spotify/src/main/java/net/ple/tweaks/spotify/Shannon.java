package net.ple.tweaks.spotify;

/**
 * The Shannon stream cipher (Rose et al., Qualcomm) with its built-in MAC, as used on Spotify access-point
 * connections. One instance per direction.
 */
final class Shannon {
    private static final int N = 16;
    private static final int INITKONST = 0x6996c53a;
    private static final int KEYP = 13;

    private final int[] r = new int[N];
    private final int[] crc = new int[N];
    private final int[] initR = new int[N];
    private int konst;
    private int sbuf;
    private int mbuf;
    private int nbuf;

    Shannon(byte[] key) {
        r[0] = 1;
        r[1] = 1;
        for (int i = 2; i < N; i++) {
            r[i] = r[i - 1] + r[i - 2];
        }
        konst = INITKONST;
        loadKey(key);
        konst = r[0];
        System.arraycopy(r, 0, initR, 0, N);
        nbuf = 0;
    }

    /** Starts a new message with the given packet counter. */
    void nonce(int n) {
        System.arraycopy(initR, 0, r, 0, N);
        konst = INITKONST;
        loadKey(new byte[] {(byte) (n >>> 24), (byte) (n >>> 16), (byte) (n >>> 8), (byte) n});
        konst = r[0];
        nbuf = 0;
    }

    void encrypt(byte[] buf, int off, int len) {
        crypt(buf, off, len, true);
    }

    void decrypt(byte[] buf, int off, int len) {
        crypt(buf, off, len, false);
    }

    private void crypt(byte[] buf, int off, int len, boolean enc) {
        for (int i = off; i < off + len; i++) {
            if (nbuf == 0) {
                cycle();
                mbuf = 0;
                nbuf = 32;
            }
            int shift = 32 - nbuf;
            int in = buf[i] & 0xff;
            int out = in ^ (sbuf >>> shift & 0xff);
            mbuf ^= (enc ? in : out) << shift;
            buf[i] = (byte) out;
            nbuf -= 8;
            if (nbuf == 0) {
                mac(mbuf);
            }
        }
    }

    /** Ends the message and returns its MAC. */
    byte[] finish(int len) {
        if (nbuf != 0) {
            mac(mbuf);
        }
        cycle();
        r[KEYP] ^= INITKONST ^ nbuf << 3;
        nbuf = 0;
        for (int i = 0; i < N; i++) {
            r[i] ^= crc[i];
        }
        diffuse();
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            if (i % 4 == 0) {
                cycle();
            }
            out[i] = (byte) (sbuf >>> 8 * (i % 4));
        }
        return out;
    }

    private void loadKey(byte[] key) {
        for (int i = 0; i < key.length; i += 4) {
            int k = 0;
            for (int j = 0; j < 4 && i + j < key.length; j++) {
                k |= (key[i + j] & 0xff) << 8 * j;
            }
            r[KEYP] ^= k;
            cycle();
        }
        r[KEYP] ^= key.length;
        cycle();
        System.arraycopy(r, 0, crc, 0, N);
        diffuse();
        for (int i = 0; i < N; i++) {
            r[i] ^= crc[i];
        }
    }

    private void diffuse() {
        for (int i = 0; i < N; i++) {
            cycle();
        }
    }

    private void cycle() {
        int t = r[12] ^ r[13] ^ konst;
        t = sbox(t, 5, 7, 19, 22) ^ rotl(r[0], 1);
        System.arraycopy(r, 1, r, 0, N - 1);
        r[N - 1] = t;
        t = sbox(r[2] ^ r[15], 7, 22, 5, 19);
        r[0] ^= t;
        sbuf = t ^ r[8] ^ r[12];
    }

    private void mac(int word) {
        int t = crc[0] ^ crc[2] ^ crc[15] ^ word;
        System.arraycopy(crc, 1, crc, 0, N - 1);
        crc[N - 1] = t;
        r[KEYP] ^= word;
    }

    private static int sbox(int w, int a, int b, int c, int d) {
        w ^= rotl(w, a) | rotl(w, b);
        w ^= rotl(w, c) | rotl(w, d);
        return w;
    }

    private static int rotl(int w, int n) {
        return w << n | w >>> 32 - n;
    }
}
