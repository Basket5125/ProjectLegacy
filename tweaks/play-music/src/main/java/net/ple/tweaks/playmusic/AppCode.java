package net.ple.tweaks.playmusic;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import net.ple.sdk.RootAccess;

/**
 * Two small changes in the app, made in the copy of its code that Android made when the app was installed
 * ({@code /data/dalvik-cache}); the APK stays as it is, and installing the app again undoes them. Android 5 and newer keep
 * other code there, which is left alone.
 */
final class AppCode {
    /** Its place among the texts tells the app's version: classes, methods and fields have other numbers in each. */
    private static final String SINGLE = "Lcom/google/android/music/medialist/NautilusSingleSongList;";
    private static final int[] PLACES = {6438, 6637};
    private static final long TIMEOUT = 30000L;

    /**
     * A song tapped in the search results plays alone and then the music stops. With this the app goes on with its own
     * endless mix of that song, which this tweak fills from YouTube Music's queue. In place of a line for the log:
     * <pre>
     * if (list instanceof NautilusSingleSongList) {
     *     player.enableInfiniteMixMode(new MixDescriptor(list.getNautilusId(), TRACK_SEED, list.getName(context), null));
     *     isSuggestedMix = true;
     * }
     * </pre>
     */
    static final AppCode QUEUE = new AppCode("queue", "Lcom/google/android/music/playback/LocalDevicePlayback$18;",
            "run", 356, 45, new String[] {
        // 5.1.1104K
        "54a1e10f20103b063800220054a5dd0f6e10923105000c026e202f2d21000c036e10852c01000c012200660662022a0f"
                + "12047605f82d00007020853105001216000000000000000000000000",
        // 5.2.1224L
        "54a1211020104f063800220054a51d106e10283205000c026e20c22d21000c036e10182d01000c0122007a0662026a0f"
                + "120476058b2e000070201b3205001216000000000000000000000000",
    });

    /**
     * In a song that is already here whole, the app goes on from a byte it works out from the time. MP3 can start anywhere,
     * AAC only where a frame starts, so moving in such a song ended with an error. In place of two lines for the log:
     * <pre>
     * StreamingInput in = getStreamingInput(start);
     * // up to 8192 bytes, until the last four are (x &amp; 0xffffc33f) == 0xfff14000, the start of a frame as Adts writes it
     * start = where that frame starts;
     * in.close();
     * </pre>
     */
    static final AppCode SEEK = new AppCode("seek", "Lcom/google/android/music/download/stream/StreamingContent;",
            "waitForContentType", 321, 258, new String[] {
        // 5.1.1104K
        "53d70f0e6e30682a7d080c09130500201206121a23aa670d120b121c72408d2aa9cb0a0c3d0c1f00480c0a0bd5ccff00"
                + "e0060608b6c6140b3fc3ffffb56b140c0040f1ff32cb0800d80505ff3c05e6ff29000900130bfd1fb15b81bbbbb75ad7"
                + "0f0e72108c2a0900000000000000000000000000000000000000",
        // 5.2.1224L
        "53d7470e6e30f32a7d080c09130500201206121a23aad00d120b121c7240182ba9cb0a0c3d0c1f00480c0a0bd5ccff00"
                + "e0060608b6c6140b3fc3ffffb56b140c0040f1ff32cb0800d80505ff3c05e6ff29000900130bfd1fb15b81bbbbb75ad7"
                + "470e7210172b0900000000000000000000000000000000000000",
    });

    private final String name;
    private final String type;
    private final String method;
    private final int units;
    private final int at;
    private final String[] codes;

    private AppCode(String name, String type, String method, int units, int at, String[] codes) {
        this.name = name;
        this.type = type;
        this.method = method;
        this.units = units;
        this.at = 2 * at;
        this.codes = codes;
    }

    /** Makes the change or takes it back. True when the app is as asked for. */
    boolean set(RootAccess root, File work, String apk, boolean on) throws IOException {
        File code = new File("/data/dalvik-cache/" + apk.substring(1).replace('/', '@') + "@classes.dex");
        File saved = new File(work, name + "-was.bin");
        File bytes = on ? new File(work, name + ".bin") : saved;
        byte[] wanted = null;
        long place;
        RandomAccessFile f = new RandomAccessFile(code, "r");
        try {
            Dex dex = new Dex(f);
            long version = dex.find(SINGLE);
            for (int i = 0; i < PLACES.length; i++) {
                wanted = version == PLACES[i] ? unhex(codes[i]) : wanted;
            }
            place = dex.code(type, method, units) + at;
            if (wanted == null || place < at) {
                throw new IOException("this version of the app has other code");
            }
            byte[] now = dex.bytes(place, wanted.length);
            if (Arrays.equals(now, wanted) == on) {
                return true;
            }
            if (on) {
                write(saved, now);
                write(bytes, wanted);
            } else if (saved.length() != wanted.length) {
                return false;
            }
        } finally {
            f.close();
        }
        root.run("am force-stop " + Subscription.PACKAGE + "; dd if='" + bytes.getPath() + "' of='" + code.getPath()
                + "' bs=1 count=" + wanted.length + " seek=" + place + " conv=notrunc && am force-stop "
                + Subscription.PACKAGE, TIMEOUT);
        f = new RandomAccessFile(code, "r");
        try {
            return Arrays.equals(new Dex(f).bytes(place, wanted.length), wanted) == on;
        } finally {
            f.close();
        }
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    private static void write(File f, byte[] b) throws IOException {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(b);
        } finally {
            o.close();
        }
    }
}
