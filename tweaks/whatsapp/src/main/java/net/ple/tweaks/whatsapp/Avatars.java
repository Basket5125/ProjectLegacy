package net.ple.tweaks.whatsapp;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;

/** Profile photos for WhatsApp 2.11: it asks for a small square "preview" and, on tap, the full image. */
final class Avatars {

    /** Edge of the preview the 2014 server sent (WhatsApp used 96 px thumbnails). */
    static final int PREVIEW_EDGE = 96;

    private Avatars() {
    }

    /** Center-cropped square JPEG of {@code PREVIEW_EDGE} px, or the input when it cannot be decoded. */
    static byte[] preview(byte[] jpeg) {
        Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (src == null) {
            return jpeg;
        }
        int edge = Math.min(src.getWidth(), src.getHeight());
        Bitmap square = Bitmap.createBitmap(src, (src.getWidth() - edge) / 2, (src.getHeight() - edge) / 2, edge, edge);
        Bitmap small = Bitmap.createScaledBitmap(square, PREVIEW_EDGE, PREVIEW_EDGE, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 85, out);
        if (small != square) {
            small.recycle();
        }
        if (square != src) {
            square.recycle();
        }
        src.recycle();
        return out.toByteArray();
    }

    /** JPEG scaled so its longer edge is {@code edge} px (aspect kept), for media thumbnails. */
    static byte[] thumbnail(byte[] jpeg, int edge) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= edge) {
            sample *= 2;
        }
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, d);
        if (src == null) {
            return new byte[0];
        }
        float scale = (float) edge / Math.max(src.getWidth(), src.getHeight());
        Bitmap small = scale < 1 ? Bitmap.createScaledBitmap(src, Math.max(1, Math.round(src.getWidth() * scale)),
                Math.max(1, Math.round(src.getHeight() * scale)), true) : src;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 75, out);
        if (small != src) {
            small.recycle();
        }
        src.recycle();
        return out.toByteArray();
    }
}
