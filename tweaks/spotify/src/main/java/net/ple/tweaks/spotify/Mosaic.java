package net.ple.tweaks.spotify;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** The picture of a playlist without its own one: four covers in a square. */
final class Mosaic {
    private static final int EDGE = 300;

    private Mosaic() {
    }

    /** {@code ids} is up to four 40-digit cover ids in a row. */
    static byte[] get(Covers covers, String ids) throws IOException {
        int n = ids.length() / 40;
        if (n < 4) {
            return covers.get(Bytes.unhex(ids.substring(0, 40)));
        }
        Bitmap all = Bitmap.createBitmap(EDGE, EDGE, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(all);
        Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
        int half = EDGE / 2;
        for (int i = 0; i < 4; i++) {
            byte[] jpeg;
            try {
                jpeg = covers.get(Bytes.unhex(ids.substring(i * 40, i * 40 + 40)));
            } catch (IOException e) {
                continue; // that quarter stays black
            }
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            if (b != null) {
                int side = Math.min(b.getWidth(), b.getHeight());
                int x = (b.getWidth() - side) / 2;
                int y = (b.getHeight() - side) / 2;
                int left = i % 2 * half;
                int top = i / 2 * half;
                canvas.drawBitmap(b, new Rect(x, y, x + side, y + side),
                        new Rect(left, top, left + half, top + half), smooth);
                b.recycle();
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        all.compress(Bitmap.CompressFormat.JPEG, 85, out);
        all.recycle();
        return out.toByteArray();
    }
}
