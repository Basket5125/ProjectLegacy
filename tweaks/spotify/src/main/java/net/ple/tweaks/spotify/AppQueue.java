package net.ple.tweaks.spotify;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import net.ple.sdk.RootAccess;

/**
 * A song tapped in the search results makes the app play on through the results. With this its method that starts the
 * song hands over that song alone, and {@link #URL} with the song's uri as the place where the player finds what comes
 * next ({@link Backend}). The change is made in the copy of the app's code that Android made when the app was installed
 * ({@code /data/dalvik-cache}); the APK stays as it is, and installing the app again undoes it.
 */
final class AppQueue {
    /** An address that is in the app already: a method cannot name a text the app does not have. */
    static final String URL = "hm://radio-apollo/v1/all";
    private static final String PLAYER = "Lcom/spotify/mobile/android/spotlets/search/player/a;";
    /** Length of the method in units of two bytes, in 1.2.0.534. */
    private static final int UNITS = 76;
    private static final long TIMEOUT = 30000L;
    /**
     * <pre>
     * tracks = new ArrayList(); tracks.add(track.uri);
     * player.play(PlayerStateBuilder.create(PLAY).contextUri(view).index(0).tracks(tracks).viewUri(view)
     *         .nextPageUrl(new StringBuilder(URL).append(track.uri).toString()).build());
     * </pre>
     * The numbers of classes and methods in it are those of 1.2.0.534 (1312323), the only version the tweak takes.
     */
    private static final byte[] ONE_SONG = Bytes.unhex(""
            + "220371167010778e03005474f52d72203a8f4300620108227110f35201000c016e20f252810012026e20f55221006e20"
            + "f85231006e20f9528100220019161a02f74370205b8d20006e20648d40006e106e8d00000c006e20f65201006e10f152"
            + "01000c015450222e6e20d85210000e00");

    private AppQueue() {
    }

    /** Makes the change or takes it back. True when the app is as asked for. */
    static synchronized boolean set(RootAccess root, File work, String apk, boolean on) throws IOException {
        File code = new File("/data/dalvik-cache/" + apk.substring(1).replace('/', '@') + "@classes.dex");
        File saved = new File(work, "search-player.bin");
        File bytes = on ? new File(work, "one-song.bin") : saved;
        long at;
        RandomAccessFile f = new RandomAccessFile(code, "r");
        try {
            Dex dex = new Dex(f);
            at = dex.code(PLAYER, "a", UNITS);
            if (at < 0) {
                throw new IOException("this version of Spotify starts songs in another way");
            }
            byte[] now = dex.bytes(at, ONE_SONG.length);
            if (Arrays.equals(now, ONE_SONG) == on) {
                return true;
            }
            if (on) {
                write(saved, now);
                write(bytes, ONE_SONG);
            } else if (saved.length() != ONE_SONG.length) {
                return false;
            }
        } finally {
            f.close();
        }
        root.run("am force-stop " + AppLibrary.PACKAGE + "; dd if='" + bytes.getPath() + "' of='" + code.getPath()
                + "' bs=1 count=" + ONE_SONG.length + " seek=" + at + " conv=notrunc && am force-stop "
                + AppLibrary.PACKAGE, TIMEOUT);
        f = new RandomAccessFile(code, "r");
        try {
            return Arrays.equals(new Dex(f).bytes(at, ONE_SONG.length), ONE_SONG) == on;
        } finally {
            f.close();
        }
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
