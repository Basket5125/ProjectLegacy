package net.ple.tweaks.whatsapp;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import java.io.ByteArrayOutputStream;
import java.io.File;

/** Preview and length of a video file. API 10+ only: callers check {@code Build.VERSION.SDK_INT >= 10}. */
@TargetApi(10)
final class VideoFrames {

    private VideoFrames() {
    }

    /**
     * A small JPEG of the first frame, or null; {@code seconds[0]} receives the length in whole seconds (0 if
     * unknown).
     */
    static byte[] firstFrame(File video, long[] seconds) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(video.getAbsolutePath());
            String ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (ms != null) {
                try {
                    seconds[0] = (Long.parseLong(ms.trim()) + 500) / 1000;
                } catch (NumberFormatException ex) {
                    seconds[0] = 0;
                }
            }
            Bitmap frame = r.getFrameAtTime(0);
            if (frame == null) {
                return null;
            }
            int w = frame.getWidth();
            int h = frame.getHeight();
            float scale = 100f / Math.max(w, h);
            Bitmap small = Bitmap.createScaledBitmap(frame, Math.max(1, (int) (w * scale)),
                    Math.max(1, (int) (h * scale)), true);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            small.compress(Bitmap.CompressFormat.JPEG, 80, out);
            if (small != frame) {
                small.recycle();
            }
            frame.recycle();
            return out.toByteArray();
        } catch (RuntimeException ex) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
                // Nothing left to free.
            }
        }
    }
}
