package net.ple.tweaks.whatsapp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Wraps the raw AAC (ADTS) voice notes WhatsApp 2.11 records into a minimal M4A file, the audio format the linked
 * device accepts. Frames are copied unchanged; no re-encoding.
 */
final class AdtsToM4a {

    private static final int[] RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000,
        11025, 8000, 7350};

    /** The M4A file and its length in whole seconds (at least 1). */
    static final class Result {
        final byte[] m4a;
        final int seconds;

        Result(byte[] m4a, int seconds) {
            this.m4a = m4a;
            this.seconds = seconds;
        }
    }

    private AdtsToM4a() {
    }

    static boolean isAdts(byte[] a) {
        return a.length > 7 && (a[0] & 0xff) == 0xff && (a[1] & 0xf0) == 0xf0;
    }

    static Result convert(byte[] a) throws IOException {
        List<int[]> frames = new ArrayList<int[]>(); // {offset, length}
        int objectType = 0;
        int rateIndex = 0;
        int channels = 0;
        int i = 0;
        while (i + 7 <= a.length) {
            if ((a[i] & 0xff) != 0xff || (a[i + 1] & 0xf0) != 0xf0) {
                throw new IOException("not ADTS at " + i);
            }
            boolean noCrc = (a[i + 1] & 1) == 1;
            objectType = ((a[i + 2] >> 6) & 3) + 1;
            rateIndex = (a[i + 2] >> 2) & 15;
            channels = ((a[i + 2] & 1) << 2) | ((a[i + 3] >> 6) & 3);
            int length = ((a[i + 3] & 3) << 11) | ((a[i + 4] & 0xff) << 3) | ((a[i + 5] & 0xff) >> 5);
            int header = noCrc ? 7 : 9;
            if (length <= header || i + length > a.length) {
                break;
            }
            frames.add(new int[] {i + header, length - header});
            i += length;
        }
        if (frames.isEmpty() || rateIndex >= RATES.length) {
            throw new IOException("no AAC frames");
        }
        int rate = RATES[rateIndex];
        int n = frames.size();
        long duration = n * 1024L;
        int seconds = (int) Math.max(1, (duration + rate / 2) / rate);

        byte[] asc = {(byte) ((objectType << 3) | (rateIndex >> 1)), (byte) (((rateIndex & 1) << 7) | (channels << 3))};
        byte[] dsi = descriptor(5, asc);
        byte[] dcd = descriptor(4, cat(new byte[] {0x40, 0x15, 0, 0, 0}, int32(128000), int32(64000), dsi));
        byte[] esd = descriptor(3, cat(new byte[] {0, 1, 0}, dcd, descriptor(6, new byte[] {2})));
        byte[] mp4a = box("mp4a", new byte[6], int16(1), new byte[8], int16(channels), int16(16), int16(0),
                int16(0), int32(rate << 16), full("esds", 0, esd));
        byte[] stsd = full("stsd", 0, int32(1), mp4a);
        byte[] stts = full("stts", 0, int32(1), int32(n), int32(1024));
        byte[] stsc = full("stsc", 0, int32(1), int32(1), int32(n), int32(1));
        ByteArrayOutputStream sizes = new ByteArrayOutputStream();
        sizes.write(int32(0));
        sizes.write(int32(n));
        for (int[] f : frames) {
            sizes.write(int32(f[1]));
        }
        byte[] stsz = full("stsz", 0, sizes.toByteArray());
        byte[] ftyp = box("ftyp", ascii("M4A "), int32(0), ascii("M4A mp42isom"));
        long ms = duration * 1000 / rate;
        byte[] moov = moov(0, rate, duration, ms, stsd, stts, stsc, stsz);
        moov = moov(ftyp.length + moov.length + 8, rate, duration, ms, stsd, stts, stsc, stsz);

        ByteArrayOutputStream out = new ByteArrayOutputStream(a.length + 1024);
        out.write(ftyp);
        out.write(moov);
        int data = 0;
        for (int[] f : frames) {
            data += f[1];
        }
        out.write(int32(8 + data));
        out.write(ascii("mdat"));
        for (int[] f : frames) {
            out.write(a, f[0], f[1]);
        }
        return new Result(out.toByteArray(), seconds);
    }

    private static byte[] moov(int dataOffset, int rate, long duration, long ms, byte[] stsd, byte[] stts,
            byte[] stsc, byte[] stsz) throws IOException {
        byte[] stco = full("stco", 0, int32(1), int32(dataOffset));
        byte[] stbl = box("stbl", stsd, stts, stsc, stsz, stco);
        byte[] dref = full("dref", 0, int32(1), full("url ", 1));
        byte[] minf = box("minf", full("smhd", 0, new byte[4]), box("dinf", dref), stbl);
        byte[] mdhd = full("mdhd", 0, int32(0), int32(0), int32(rate), int32((int) duration), int16(0x55c4),
                int16(0));
        byte[] hdlr = full("hdlr", 0, new byte[4], ascii("soun"), new byte[12], ascii("SoundHandler"), new byte[1]);
        byte[] mdia = box("mdia", mdhd, hdlr, minf);
        byte[] matrix = cat(int32(0x10000), int32(0), int32(0), int32(0), int32(0x10000), int32(0), int32(0),
                int32(0), int32(0x40000000));
        byte[] tkhd = full("tkhd", 7, int32(0), int32(0), int32(1), int32(0), int32((int) ms), new byte[8],
                int16(0), int16(0), int16(0x100), int16(0), matrix, int32(0), int32(0));
        byte[] mvhd = full("mvhd", 0, int32(0), int32(0), int32(1000), int32((int) ms), int32(0x10000),
                int16(0x100), new byte[10], matrix, new byte[24], int32(2));
        return box("moov", mvhd, box("trak", tkhd, mdia));
    }

    private static byte[] box(String type, byte[]... parts) throws IOException {
        byte[] body = cat(parts);
        return cat(int32(8 + body.length), ascii(type), body);
    }

    private static byte[] full(String type, int flags, byte[]... parts) throws IOException {
        return box(type, cat(int32(flags & 0xffffff), cat(parts)));
    }

    private static byte[] descriptor(int tag, byte[] body) throws IOException {
        return cat(new byte[] {(byte) tag, (byte) body.length}, body);
    }

    private static byte[] cat(byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p);
        }
        return out.toByteArray();
    }

    private static byte[] int32(int v) {
        return new byte[] {(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    private static byte[] int16(int v) {
        return new byte[] {(byte) (v >>> 8), (byte) v};
    }

    private static byte[] ascii(String s) {
        byte[] b = new byte[s.length()];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) s.charAt(i);
        }
        return b;
    }
}
