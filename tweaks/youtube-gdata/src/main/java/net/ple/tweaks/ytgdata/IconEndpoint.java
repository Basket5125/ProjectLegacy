package net.ple.tweaks.ytgdata;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Small images the proxy draws itself, for rows whose icon the apps have no drawable for:
 * GET /proxy/icon/add.png is the blue "+" of the Library's "New playlist" row (12.45.56 has only
 * a white "+" in its icon table, which is invisible on the white Library). Trending category
 * icons and the signed-out profile picture come from {@link IconAssets}.
 *
 * <p>The tweak has no android.graphics: the shapes are filled by {@link Raster} (4x4 samples a
 * pixel, which is the anti-aliasing the app's Paint gave) and written as PNG here. Each picture is
 * made once and kept.
 */
public class IconEndpoint implements Endpoint {

    /** Where the apps fetch these pictures: gdata.youtube.com is handled whole by the tweak. */
    static final String BASE = "http://" + YouTubeGDataTweak.GDATA + "/proxy/icon/";

    /** The blue of YouTube's links in the 2017 apps. */
    static final int BLUE = 0xFF167AC6;
    private static volatile byte[] add;
    private static volatile byte[] subscriptions;
    private static volatile byte[] nativeSubscriptions;
    private static volatile byte[] profile;

    private static final java.util.Map<String, byte[]> CATEGORIES =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, byte[]>());

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params,
                                     Config config, Ctx context) throws Exception {
        String uri = session.getUri();
        String name = uri.substring(uri.lastIndexOf('/') + 1);
        String type = "image/png";
        byte[] image;
        if (name.equals("youtube-profile.jpg")) {
            if (profile == null) profile = Base64.decode(IconAssets.PROFILE_JPG, Base64.DEFAULT);
            image = profile;
            type = "image/jpeg";
        } else if (name.equals("add.png")) {
            if (add == null) add = drawPlus();
            image = add;
        } else if (name.equals("subscriptions-native-2019.png")
                || name.equals("subscriptions-sharp-2019.png")) {
            if (nativeSubscriptions == null) nativeSubscriptions = drawNativeSubscriptions();
            image = nativeSubscriptions;
        } else if (name.equals("subscriptions.png") || name.equals("subscriptions-2019.png")
                || name.equals("subscriptions-original-2019.png")) {
            if (subscriptions == null) subscriptions = drawSubscriptions();
            image = subscriptions;
        } else if (name.startsWith("category_") && name.endsWith(".png")) {
            image = category(name.substring("category_".length(), name.length() - 4));
        } else {
            image = null;
        }
        if (image == null) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND,
                    "text/plain", "no such icon");
        }
        NanoHTTPD.Response response = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK,
                type, new java.io.ByteArrayInputStream(image), image.length);
        response.addHeader("Cache-Control", "max-age=86400");
        return response;
    }

    private static byte[] category(String name) {
        byte[] known = CATEGORIES.get(name);
        if (known != null) return known;
        String data;
        if (name.equals("Music")) data = IconAssets.MUSIC_PNG;
        else if (name.equals("Gaming")) data = IconAssets.GAMING_PNG;
        else if (name.equals("News")) data = IconAssets.NEWS_PNG;
        else if (name.equals("Movies")) data = IconAssets.MOVIES_PNG;
        else return null;
        byte[] png = Base64.decode(data, Base64.DEFAULT);
        CATEGORIES.put(name, png);
        return png;
    }

    private static byte[] drawPlus() {
        int size = 96;
        Raster r = new Raster(size, size);
        float stroke = size * 0.09f;
        float from = size * 0.22f;
        float to = size * 0.78f;
        float middle = size / 2f;
        r.rect(middle - stroke / 2, from, middle + stroke / 2, to, BLUE);
        r.rect(from, middle - stroke / 2, to, middle + stroke / 2, BLUE);
        return r.png();
    }

    private static byte[] drawNativeSubscriptions() {
        Raster r = new Raster(512, 512);
        // canvas.scale(512/200); translate(40, 40); scale(5): x' = (40 + 5x) * 2.56.
        float k = 512f / 200f;
        r.transform(5 * k, 40 * k);
        // The 14.38.53 APK's ic_shortcut_subscriptions_foreground vector, without its padding.
        r.rect(4, 6, 20, 8, 0xFF757575);
        r.rect(6, 2, 18, 4, 0xFF757575);
        r.roundRect(2, 10, 22, 22, 2, 0xFF757575);
        r.polygon(new float[] {16, 10, 10}, new float[] {16, 12.73f, 19.26f}, 0xFFFFFFFF);
        return r.png();
    }

    private static byte[] drawSubscriptions() {
        Raster r = new Raster(200, 200);
        r.rect(75, 58, 125, 67, 0xFF757575);
        r.rect(67, 74, 133, 83, 0xFF757575);
        r.rect(59, 90, 141, 140, 0xFF757575);
        r.polygon(new float[] {92, 92, 111}, new float[] {103, 127, 115}, 0xFFFFFFFF);
        return r.png();
    }

    /** An ARGB picture filled shape by shape, each pixel covered by 16 samples, and its PNG. */
    static final class Raster {
        private static final int SAMPLES = 4;
        final int width;
        final int height;
        final int[] argb;
        private float scale = 1;
        private float offset;

        Raster(int width, int height) {
            this.width = width;
            this.height = height;
            this.argb = new int[width * height];
        }

        /** Later shapes are given in units: pixel = offset + unit * scale (both axes). */
        void transform(float scale, float offset) {
            this.scale = scale;
            this.offset = offset;
        }

        void rect(float l, float t, float rgt, float b, int color) {
            final float x0 = map(l), y0 = map(t), x1 = map(rgt), y1 = map(b);
            fill(x0, y0, x1, y1, color, new Shape() {
                public boolean inside(float x, float y) {
                    return x >= x0 && x < x1 && y >= y0 && y < y1;
                }
            });
        }

        void roundRect(float l, float t, float rgt, float b, float radius, int color) {
            final float x0 = map(l), y0 = map(t), x1 = map(rgt), y1 = map(b);
            final float rad = radius * scale;
            fill(x0, y0, x1, y1, color, new Shape() {
                public boolean inside(float x, float y) {
                    if (x < x0 || x >= x1 || y < y0 || y >= y1) return false;
                    float cx = x < x0 + rad ? x0 + rad : x > x1 - rad ? x1 - rad : x;
                    float cy = y < y0 + rad ? y0 + rad : y > y1 - rad ? y1 - rad : y;
                    float dx = x - cx, dy = y - cy;
                    return dx * dx + dy * dy <= rad * rad;
                }
            });
        }

        /** A convex or concave polygon, even-odd rule. */
        void polygon(float[] xs, float[] ys, int color) {
            final int n = xs.length;
            final float[] px = new float[n];
            final float[] py = new float[n];
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                px[i] = map(xs[i]);
                py[i] = map(ys[i]);
                minX = Math.min(minX, px[i]);
                maxX = Math.max(maxX, px[i]);
                minY = Math.min(minY, py[i]);
                maxY = Math.max(maxY, py[i]);
            }
            fill(minX, minY, maxX, maxY, color, new Shape() {
                public boolean inside(float x, float y) {
                    boolean in = false;
                    for (int i = 0, j = n - 1; i < n; j = i++) {
                        if ((py[i] > y) != (py[j] > y)
                                && x < (px[j] - px[i]) * (y - py[i]) / (py[j] - py[i]) + px[i]) {
                            in = !in;
                        }
                    }
                    return in;
                }
            });
        }

        private float map(float v) {
            return offset + v * scale;
        }

        private interface Shape {
            boolean inside(float x, float y);
        }

        private void fill(float x0, float y0, float x1, float y1, int color, Shape shape) {
            int left = Math.max(0, (int) Math.floor(x0));
            int top = Math.max(0, (int) Math.floor(y0));
            int right = Math.min(width, (int) Math.ceil(x1));
            int bottom = Math.min(height, (int) Math.ceil(y1));
            float step = 1f / SAMPLES;
            for (int y = top; y < bottom; y++) {
                for (int x = left; x < right; x++) {
                    int hits = 0;
                    for (int sy = 0; sy < SAMPLES; sy++) {
                        for (int sx = 0; sx < SAMPLES; sx++) {
                            if (shape.inside(x + (sx + 0.5f) * step, y + (sy + 0.5f) * step)) hits++;
                        }
                    }
                    if (hits > 0) blend(y * width + x, color, hits / (float) (SAMPLES * SAMPLES));
                }
            }
        }

        /** Source-over of one colour at the given coverage. */
        private void blend(int i, int color, float coverage) {
            float sa = ((color >>> 24) / 255f) * coverage;
            int dst = argb[i];
            float da = (dst >>> 24) / 255f;
            float oa = sa + da * (1 - sa);
            if (oa <= 0) return;
            int r = channel(color >> 16, dst >> 16, sa, da, oa);
            int g = channel(color >> 8, dst >> 8, sa, da, oa);
            int b = channel(color, dst, sa, da, oa);
            argb[i] = (Math.round(oa * 255) << 24) | (r << 16) | (g << 8) | b;
        }

        private static int channel(int src, int dst, float sa, float da, float oa) {
            float value = ((src & 0xff) * sa + (dst & 0xff) * da * (1 - sa)) / oa;
            return Math.min(255, Math.round(value));
        }

        /** RGBA, 8 bits, no filter: these pictures are flat and deflate well as they are. */
        byte[] png() {
            try {
                byte[] raw = new byte[height * (1 + width * 4)];
                int p = 0;
                for (int y = 0; y < height; y++) {
                    raw[p++] = 0;
                    for (int x = 0; x < width; x++) {
                        int c = argb[y * width + x];
                        raw[p++] = (byte) (c >> 16);
                        raw[p++] = (byte) (c >> 8);
                        raw[p++] = (byte) c;
                        raw[p++] = (byte) (c >>> 24);
                    }
                }
                Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
                deflater.setInput(raw);
                deflater.finish();
                ByteArrayOutputStream idat = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                while (!deflater.finished()) idat.write(buffer, 0, deflater.deflate(buffer));
                deflater.end();

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                DataOutputStream data = new DataOutputStream(out);
                data.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
                ByteArrayOutputStream header = new ByteArrayOutputStream();
                DataOutputStream h = new DataOutputStream(header);
                h.writeInt(width);
                h.writeInt(height);
                h.write(new byte[] {8, 6, 0, 0, 0});
                chunk(data, "IHDR", header.toByteArray());
                chunk(data, "IDAT", idat.toByteArray());
                chunk(data, "IEND", new byte[0]);
                return out.toByteArray();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private static void chunk(DataOutputStream out, String type, byte[] body) throws IOException {
            byte[] name = type.getBytes("US-ASCII");
            out.writeInt(body.length);
            out.write(name);
            out.write(body);
            CRC32 crc = new CRC32();
            crc.update(name);
            crc.update(body);
            out.writeInt((int) crc.getValue());
        }
    }
}
