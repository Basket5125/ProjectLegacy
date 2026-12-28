package net.ple.tweaks.whatsapp;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;

/**
 * Turns a sticker into a picture, the only form the old apps know. The engine names a sticker only as "[Sticker]", but
 * keeps the message it came in; that holds the address and key of the file on WhatsApp's media servers. An animated
 * sticker becomes its first frame.
 */
final class Stickers {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final String MEDIA_SERVER = "https://mmg.whatsapp.net";

    private Stickers() {
    }

    /** What a sticker message says about its file; any part may be missing. */
    static final class Info {
        String url;
        String path;
        byte[] key;
        byte[] encryptedHash;
        byte[] preview;
    }

    /** True for the text the engine gives a sticker. */
    static boolean isLabel(String text) {
        return "[Sticker]".equals(text) || "[Sticker Audio]".equals(text);
    }

    /** The sticker of a message as JPEG, or null when the message has none or it cannot be read. */
    static byte[] jpeg(File messages, String chat, String id, UpstreamClient http) throws IOException {
        byte[] payload = payload(messages, chat, id);
        Info info = payload == null ? null : parse(payload);
        if (info == null) {
            return null;
        }
        Bitmap picture = null;
        IOException problem = null;
        try {
            byte[] webp = download(info, http);
            picture = webp == null ? null : decode(firstFrame(webp));
        } catch (IOException e) {
            problem = e;
        }
        if (picture == null && info.preview != null) {
            picture = decode(info.preview);
        }
        if (picture == null) {
            if (problem != null) {
                throw problem;
            }
            return null;
        }
        // JPEG has no transparency: without a background the clear parts would turn black.
        Bitmap flat = Bitmap.createBitmap(picture.getWidth(), picture.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(flat);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(picture, 0, 0, null);
        picture.recycle();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        flat.compress(Bitmap.CompressFormat.JPEG, 88, out);
        flat.recycle();
        return out.toByteArray();
    }

    private static Bitmap decode(byte[] image) {
        try {
            return BitmapFactory.decodeByteArray(image, 0, image.length);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static byte[] payload(File messages, String chat, String id) throws IOException {
        if (!messages.isFile()) {
            return null;
        }
        try {
            SQLiteDatabase db = SQLiteDatabase.openDatabase(messages.getPath(), null, SQLiteDatabase.OPEN_READONLY
                    | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            try {
                Cursor c = db.rawQuery("SELECT payload FROM message_details WHERE chat=? AND id=? AND length(payload)<="
                        + MAX_BYTES / 2, new String[] {chat, id});
                try {
                    return c.moveToFirst() ? c.getBlob(0) : null;
                } finally {
                    c.close();
                }
            } finally {
                db.close();
            }
        } catch (RuntimeException e) { // The engine may be writing, or keep its messages another way one day.
            throw new IOException("sticker not read: " + e.getClass().getSimpleName());
        }
    }

    private static byte[] download(Info info, UpstreamClient http) throws IOException {
        String url = info.url;
        if (!fromWhatsapp(url)) {
            url = info.path != null && info.path.startsWith("/") && !info.path.startsWith("//") ? MEDIA_SERVER + info.path
                    : null;
        }
        if (url == null || info.key == null || info.key.length != 32) {
            return null;
        }
        UpstreamResponse r = http.execute(UpstreamRequest.get(url));
        try {
            if (r.statusCode() != 200) {
                throw new IOException("sticker: HTTP " + r.statusCode());
            }
            InputStream in = r.body();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                if (out.size() > MAX_BYTES) {
                    throw new IOException("sticker too large");
                }
            }
            return decrypt(out.toByteArray(), info);
        } finally {
            r.close();
        }
    }

    /** The address comes from the sender, so it is only followed to WhatsApp's own servers. */
    static boolean fromWhatsapp(String url) {
        try {
            URI u = url == null ? null : new URI(url);
            return u != null && "https".equals(u.getScheme()) && u.getHost() != null && u.getUserInfo() == null
                    && u.getHost().endsWith(".whatsapp.net") && (u.getPort() == -1 || u.getPort() == 443);
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /** WhatsApp's media encryption: HKDF-SHA256 keys, AES-CBC, the first ten bytes of an HMAC at the end. */
    static byte[] decrypt(byte[] file, Info info) throws IOException {
        int length = file.length - 10;
        if (length < 16 || length % 16 != 0) {
            throw new IOException("sticker damaged");
        }
        try {
            if (info.encryptedHash != null && !MessageDigest.isEqual(info.encryptedHash,
                    MessageDigest.getInstance("SHA-256").digest(file))) {
                throw new IOException("sticker damaged");
            }
            byte[] keys = keys(info.key);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keys, 48, 32, "HmacSHA256"));
            mac.update(keys, 0, 16);
            mac.update(file, 0, length);
            if (!MessageDigest.isEqual(Arrays.copyOf(mac.doFinal(), 10), Arrays.copyOfRange(file, length, file.length))) {
                throw new IOException("sticker damaged");
            }
            Cipher aes = Cipher.getInstance("AES/CBC/PKCS5Padding");
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keys, 16, 32, "AES"), new IvParameterSpec(keys, 0, 16));
            return aes.doFinal(file, 0, length);
        } catch (GeneralSecurityException e) {
            throw new IOException("sticker not decrypted: " + e.getClass().getSimpleName());
        }
    }

    /** IV (16), cipher key (32) and MAC key (32) for a media key. */
    static byte[] keys(byte[] mediaKey) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        mac.init(new SecretKeySpec(mac.doFinal(mediaKey), "HmacSHA256"));
        byte[] info = net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter.utf8("WhatsApp Image Keys");
        byte[] out = new byte[96];
        byte[] block = new byte[0];
        for (int i = 0; i < 3; i++) {
            mac.update(block);
            mac.update(info);
            mac.update((byte) (i + 1));
            block = mac.doFinal();
            System.arraycopy(block, 0, out, i * 32, 32);
        }
        return out;
    }

    // ---- the message (protobuf) ----------------------------------------------------------------------------

    /** Finds the sticker in a message, also inside the wrappers of disappearing and animated ones; null if none. */
    static Info parse(byte[] message) throws IOException {
        try {
            return parse(message, 0, message.length, 0);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("sticker message damaged");
        }
    }

    private static Info parse(byte[] b, int from, int to, int depth) {
        if (depth > 6) {
            return null;
        }
        int[] f = {from, 0, 0, 0}; // Next position; then the field's number, start and end (0 unless it has bytes).
        while (f[0] < to) {
            field(b, f, to);
            if (f[1] == 26 && f[3] > 0) {
                return sticker(b, f[2], f[3]);
            }
            // ephemeralMessage (40), viewOnce and similar (37, 55), documents (53), lottie (74), associated child (134).
            if (f[3] > 0 && (f[1] == 37 || f[1] == 40 || f[1] == 53 || f[1] == 55 || f[1] == 74 || f[1] == 134)) {
                int[] g = {f[2], 0, 0, 0};
                while (g[0] < f[3]) {
                    field(b, g, f[3]);
                    if (g[1] == 1 && g[3] > 0) {
                        Info i = parse(b, g[2], g[3], depth + 1);
                        if (i != null) {
                            return i;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Info sticker(byte[] b, int from, int to) {
        Info info = new Info();
        int[] f = {from, 0, 0, 0};
        while (f[0] < to) {
            field(b, f, to);
            if (f[3] == 0) {
                continue;
            }
            byte[] v = Arrays.copyOfRange(b, f[2], f[3]);
            switch (f[1]) {
                case 1: info.url = text(v); break;
                case 3: info.encryptedHash = v; break;
                case 4: info.key = v; break;
                case 8: info.path = text(v); break;
                case 16: info.preview = v; break;
                default: break;
            }
        }
        return info;
    }

    private static String text(byte[] v) {
        try {
            return new String(v, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void field(byte[] b, int[] f, int to) {
        long tag = varint(b, f);
        f[1] = (int) (tag >>> 3);
        f[2] = 0;
        f[3] = 0;
        switch ((int) tag & 7) {
            case 0: varint(b, f); break;
            case 1: f[0] += 8; break;
            case 2:
                long n = varint(b, f);
                if (n < 0 || n > to - f[0]) {
                    throw new IndexOutOfBoundsException();
                }
                f[2] = f[0];
                f[0] += (int) n;
                f[3] = f[0];
                break;
            case 5: f[0] += 4; break;
            default: throw new IndexOutOfBoundsException();
        }
    }

    private static long varint(byte[] b, int[] f) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            byte x = b[f[0]++];
            v |= (long) (x & 0x7F) << shift;
            if (x >= 0) {
                return v;
            }
        }
        throw new IndexOutOfBoundsException();
    }

    // ---- WebP ----------------------------------------------------------------------------------------------

    /** Old Android cannot read an animated WebP at all: its first frame is made a file of its own. */
    static byte[] firstFrame(byte[] webp) {
        if (webp.length < 30 || !is(webp, 0, "RIFF") || !is(webp, 8, "WEBP") || !is(webp, 12, "VP8X")
                || (webp[20] & 2) == 0) {
            return webp;
        }
        for (int at = 12; at + 8 <= webp.length;) {
            int size = le(webp, at + 4, 4);
            if (size < 0 || size > webp.length - at - 8) {
                break;
            }
            if (is(webp, at, "ANMF") && size > 16) {
                // Frame header: x, y, width-1, height-1, duration (3 bytes each) and flags; then ALPH, VP8 or VP8L.
                byte[] body = Arrays.copyOfRange(webp, at + 24, at + 8 + size);
                boolean alpha = is(body, 0, "ALPH");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                put(out, "RIFF");
                put(out, body.length + (alpha ? 22 : 4), 4);
                put(out, "WEBP");
                if (alpha) {
                    put(out, "VP8X");
                    put(out, 10, 4);
                    put(out, 0x10, 4);
                    out.write(webp, at + 14, 6);
                }
                out.write(body, 0, body.length);
                return out.toByteArray();
            }
            at += 8 + size + (size & 1);
        }
        return webp;
    }

    private static boolean is(byte[] b, int at, String name) {
        for (int i = 0; i < 4; i++) {
            if (at + i >= b.length || b[at + i] != name.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int le(byte[] b, int at, int n) {
        int v = 0;
        for (int i = 0; i < n; i++) {
            v |= (b[at + i] & 0xFF) << 8 * i;
        }
        return v;
    }

    private static void put(ByteArrayOutputStream out, String name) {
        for (int i = 0; i < 4; i++) {
            out.write(name.charAt(i));
        }
    }

    private static void put(ByteArrayOutputStream out, int v, int n) {
        for (int i = 0; i < n; i++) {
            out.write(v >> 8 * i);
        }
    }
}
