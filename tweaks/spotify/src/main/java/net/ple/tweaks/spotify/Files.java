package net.ple.tweaks.spotify;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** The files of the access-point protocol: keys (0x0c), pieces of encrypted audio (0x08) and pictures (0x19). */
final class Files {
    static final int STREAM_CHUNK = 0x08;
    private static final int STREAM_CHUNK_ANSWER = 0x09;
    private static final int CHANNEL_ERROR = 0x0a;
    static final int KEY = 0x0c;
    static final int IMAGE = 0x19;
    private static final int KEY_ANSWER = 0x0d;
    private static final int PIECE = 4096;
    private static final BigInteger IV = new BigInteger("72e067fbddcbcf77ebe8bc643f630d93", 16);
    private final Audio audio;
    private final Covers covers;
    private final Log log;

    Files(Audio audio, Covers covers, Log log) {
        this.audio = audio;
        this.covers = covers;
        this.log = log;
    }

    void key(ApConnection conn, byte[] p) throws IOException {
        conn.send(KEY_ANSWER, Bytes.concat(Bytes.slice(p, 36, 4), keyOf(Bytes.slice(p, 0, 20))));
    }

    /** The files never leave the phone; the player just wants them encrypted. */
    private static byte[] keyOf(byte[] fileId) {
        return Bytes.slice(Ids.sha1("key " + Bytes.hex(fileId)), 0, 16);
    }

    void chunk(ApConnection conn, byte[] p, AtomicBoolean cancelled) throws IOException {
        byte[] channel = Bytes.slice(p, 0, 2);
        byte[] id = Bytes.slice(p, 18, 20);
        int from = Bytes.i32(p, 38) * 4;
        int to = Bytes.i32(p, 42) * 4;
        try {
            Audio.Entry e = audio.play(id);
            to = Math.min(to, e.size);
            log.debug("audio " + e.video + " " + e.kbps + " kbps, bytes " + from + "-" + to + " of " + e.size);
            // headers: {u16 length, id, value}, ended by a length of 0; 3 = file size in words, 6 = number of parts
            // the file is split into (as a power of two; the player refuses anything but 0)
            conn.send(STREAM_CHUNK_ANSWER, Bytes.concat(channel, Bytes.be16(5), new byte[] {3},
                    Bytes.be32(e.size / 4), Bytes.be16(2), new byte[] {6, 0}, Bytes.be16(0)));
            Cipher c = cipher(id, from);
            e.want(from);
            try {
                for (int at = from; at < to; at += PIECE) {
                    byte[] b = e.read(at, Math.min(PIECE, to - at), cancelled);
                    if (b == null) {
                        return;
                    }
                    conn.send(STREAM_CHUNK_ANSWER, Bytes.concat(channel, c.update(b)));
                }
            } finally {
                e.leave();
            }
            conn.send(STREAM_CHUNK_ANSWER, channel);
        } catch (IOException e) {
            // The app asks again every few seconds while the tweak waits for YouTube.
            if (e instanceof Streams.Paused) {
                log.debug("audio: " + e.getMessage());
            } else {
                log.info("audio: " + e);
            }
            conn.send(CHANNEL_ERROR, Bytes.concat(channel, Bytes.be16(1)));
        }
    }

    /** {channel, 0, 20-byte cover id}: the picture comes back over the same kind of channel, unencrypted. */
    void image(ApConnection conn, byte[] p) throws IOException {
        byte[] channel = Bytes.slice(p, 0, 2);
        try {
            byte[] b = covers.get(Bytes.slice(p, 4, 20));
            conn.send(STREAM_CHUNK_ANSWER, Bytes.concat(channel, Bytes.be16(0)));
            for (int at = 0; at < b.length; at += PIECE) {
                conn.send(STREAM_CHUNK_ANSWER, Bytes.concat(channel, Bytes.slice(b, at, Math.min(PIECE, b.length - at))));
            }
            conn.send(STREAM_CHUNK_ANSWER, channel);
        } catch (IOException e) {
            log.debug("cover: " + e);
            conn.send(CHANNEL_ERROR, Bytes.concat(channel, Bytes.be16(1)));
        }
    }

    private static Cipher cipher(byte[] id, int from) throws IOException {
        try {
            byte[] iv = IV.add(BigInteger.valueOf(from / 16)).toByteArray();
            Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyOf(id), "AES"),
                    new IvParameterSpec(Bytes.slice(iv, iv.length - 16, 16)));
            if (from % 16 > 0) {
                c.update(new byte[from % 16]);
            }
            return c;
        } catch (GeneralSecurityException e) {
            throw new IOException(e.toString());
        }
    }
}
