package net.ple.tweaks.vine;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Vine stretches pictures to a square. This puts the whole picture on a black one, where the video will be shown. */
final class Frame {
    private static final int EDGE = 480;

    private Frame() {
    }

    static byte[] square(InputStream picture) throws IOException {
        Bitmap b = BitmapFactory.decodeStream(picture);
        if (b == null) {
            throw new IOException("This picture cannot be read.");
        }
        int most = Math.max(b.getWidth(), b.getHeight());
        int width = b.getWidth() * EDGE / most;
        int height = b.getHeight() * EDGE / most;
        int left = (EDGE - width) / 2;
        int top = (EDGE - height) / 2;
        Bitmap all = Bitmap.createBitmap(EDGE, EDGE, Bitmap.Config.RGB_565);
        new Canvas(all).drawBitmap(b, null, new Rect(left, top, left + width, top + height),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        b.recycle();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        all.compress(Bitmap.CompressFormat.JPEG, 85, out);
        all.recycle();
        return out.toByteArray();
    }
}
