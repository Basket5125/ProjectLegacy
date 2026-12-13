package net.ple.tweaks.ytgdata;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Pictures the tweak draws itself, served from gdata.youtube.com/ple/icon/NAME.png:
 * "popular" is the red circle with a white star of the 2015 #PopularOnYouTube channel, which
 * YouTube no longer has. Drawn in plain Java (no android.graphics), supersampled 4x4.
 */
public class IconEndpoint implements Endpoint {

    static final String POPULAR_URL = "http://" + YouTubeGDataTweak.GDATA + "/ple/icon/popular.png";

    private static final int SIZE = 176;
    private static final int RED = 0xE62117;
    private static byte[] popular;

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params,
                                     Config config, Ctx context) throws Exception {
        if (!session.getUri().endsWith("/popular.png")) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "");
        }
        byte[] png = popularPng();
        NanoHTTPD.Response response = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK,
                "image/png", new ByteArrayInputStream(png), png.length);
        response.addHeader("Cache-Control", "max-age=604800");
        return response;
    }

    static synchronized byte[] popularPng() throws IOException {
        if (popular == null) popular = encode(drawPopular(), SIZE, SIZE);
        return popular;
    }

    /** ARGB pixels: a red disc and a white five-pointed star in it. */
    private static int[] drawPopular() {
        double c = SIZE / 2.0;
        double outer = SIZE * 0.25;
        double inner = outer * 0.382;
        double[] xs = new double[10];
        double[] ys = new double[10];
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2 + i * Math.PI / 5;
            double r = i % 2 == 0 ? outer : inner;
            xs[i] = c + r * Math.cos(angle);
            ys[i] = c + r * Math.sin(angle) + SIZE * 0.015;
        }
        int[] pixels = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int disc = 0;
                int star = 0;
                for (int sy = 0; sy < 4; sy++) {
                    for (int sx = 0; sx < 4; sx++) {
                        double px = x + (sx + 0.5) / 4;
                        double py = y + (sy + 0.5) / 4;
                        double dx = px - c;
                        double dy = py - c;
                        if (dx * dx + dy * dy <= c * c) {
                            disc++;
                            if (inside(xs, ys, px, py)) star++;
                        }
                    }
                }
                if (disc == 0) continue;
                // White over red where the star is; the disc's edge sets the alpha.
                int r = (((RED >> 16) & 0xFF) * (disc - star) + 255 * star) / disc;
                int g = (((RED >> 8) & 0xFF) * (disc - star) + 255 * star) / disc;
                int b = ((RED & 0xFF) * (disc - star) + 255 * star) / disc;
                int a = disc * 255 / 16;
                pixels[y * SIZE + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return pixels;
    }

    /** Even-odd point-in-polygon. */
    private static boolean inside(double[] xs, double[] ys, double x, double y) {
        boolean in = false;
        for (int i = 0, j = xs.length - 1; i < xs.length; j = i++) {
            if ((ys[i] > y) != (ys[j] > y)
                    && x < (xs[j] - xs[i]) * (y - ys[i]) / (ys[j] - ys[i]) + xs[i]) {
                in = !in;
            }
        }
        return in;
    }

    /** An RGBA PNG of the pixels. */
    static byte[] encode(int[] argb, int width, int height) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream(height * (width * 4 + 1));
        for (int y = 0; y < height; y++) {
            raw.write(0);
            for (int x = 0; x < width; x++) {
                int p = argb[y * width + x];
                raw.write((p >> 16) & 0xFF);
                raw.write((p >> 8) & 0xFF);
                raw.write(p & 0xFF);
                raw.write((p >>> 24) & 0xFF);
            }
        }
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(raw.toByteArray());
        deflater.finish();
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (!deflater.finished()) compressed.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream h = new DataOutputStream(header);
        h.writeInt(width);
        h.writeInt(height);
        h.writeByte(8);   // bit depth
        h.writeByte(6);   // RGBA
        h.writeByte(0);
        h.writeByte(0);
        h.writeByte(0);
        chunk(out, "IHDR", header.toByteArray());
        chunk(out, "IDAT", compressed.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(data.length);
        byte[] name = type.getBytes("US-ASCII");
        d.write(name);
        d.write(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        d.writeInt((int) crc.getValue());
    }
}
