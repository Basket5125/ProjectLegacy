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
}
