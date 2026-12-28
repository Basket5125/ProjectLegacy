package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class StickersTest {
    private static byte[] field(int number, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int v : new int[] {number << 3 | 2, value.length}) {
            for (; v > 127; v >>>= 7) {
                out.write(v & 127 | 128);
            }
            out.write(v);
        }
        out.write(value, 0, value.length);
        return out.toByteArray();
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    @Test
    void findsAStickerAlsoInsideWrappers() throws Exception {
        byte[] sticker = field(26, join(field(1, "https://mmg.whatsapp.net/a".getBytes("UTF-8")), new byte[] {9 << 3, 5},
                field(4, new byte[32]), field(8, "/a".getBytes("UTF-8"))));
        assertEquals("/a", Stickers.parse(sticker).path);
        assertEquals(32, Stickers.parse(field(134, field(1, field(40, field(1, sticker))))).key.length);
        assertNull(Stickers.parse(field(1, "hello".getBytes("UTF-8"))));
        assertThrows(IOException.class, () -> Stickers.parse(new byte[] {(byte) 0xD2, 1, 100, 1}));
    }

    @Test
    void decryptsOnlyAnIntactFile() throws Exception {
        Stickers.Info info = new Stickers.Info();
        info.key = new byte[32];
        Arrays.fill(info.key, (byte) 7);
        byte[] k = Stickers.keys(info.key);
        Cipher aes = Cipher.getInstance("AES/CBC/PKCS5Padding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, 16, 32, "AES"), new IvParameterSpec(k, 0, 16));
        byte[] body = aes.doFinal("sticker".getBytes("UTF-8"));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(k, 48, 32, "HmacSHA256"));
        mac.update(k, 0, 16);
        byte[] file = join(body, Arrays.copyOf(mac.doFinal(body), 10));
        assertArrayEquals("sticker".getBytes("UTF-8"), Stickers.decrypt(file, info));
        file[3] ^= 1;
        assertThrows(IOException.class, () -> Stickers.decrypt(file, info));
    }

    @Test
    void followsOnlyWhatsappsServers() {
        assertTrue(Stickers.fromWhatsapp("https://mmg.whatsapp.net/v/t62?x=1"));
        assertFalse(Stickers.fromWhatsapp("http://mmg.whatsapp.net/a"));
        assertFalse(Stickers.fromWhatsapp("https://mmg.whatsapp.net.example.com/a"));
        assertFalse(Stickers.fromWhatsapp("https://example.com/a"));
        assertFalse(Stickers.fromWhatsapp(null));
    }

    private static byte[] chunk(String name, byte[] data) throws Exception {
        int n = data.length;
        return join(name.getBytes("UTF-8"), new byte[] {(byte) n, (byte) (n >> 8), 0, 0}, data, new byte[n & 1]);
    }

    @Test
    void takesTheFirstFrameOfAnAnimation() throws Exception {
        byte[] head = {2, 0, 0, 0, 9, 0, 0, 9, 0, 0};
        byte[] frame = {0, 0, 0, 0, 0, 0, 9, 0, 0, 8, 0, 0, 50, 0, 0, 0};
        byte[] picture = join(chunk("ALPH", new byte[] {1, 2, 3}), chunk("VP8 ", new byte[] {4, 5}));
        byte[] body = join("WEBP".getBytes("UTF-8"), chunk("VP8X", head), chunk("ANIM", new byte[6]),
                chunk("ANMF", join(frame, picture)), chunk("ANMF", join(frame, chunk("VP8 ", new byte[] {6, 7}))));
        byte[] still = Stickers.firstFrame(chunk("RIFF", body));
        assertArrayEquals(chunk("RIFF", join("WEBP".getBytes("UTF-8"),
                chunk("VP8X", new byte[] {0x10, 0, 0, 0, 9, 0, 0, 8, 0, 0}), picture)), still);
        assertSame(still, Stickers.firstFrame(still));
    }
}
