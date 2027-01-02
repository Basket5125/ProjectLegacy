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
    /** Addresses that are in the app already: a method cannot name a text the app does not have. */
    static final String URL = "hm://radio-apollo/v1/all";
    static final String URL_3 = "hm://radio-apollo/v3/saved-station";
    private static final long TIMEOUT = 30000L;
    /** What the method is replaced with. The numbers of classes, methods and texts in it are those of one version of the app. */
    private static final AppQueue[] VERSIONS = {
        /*
         * 1.2.0.534 (1312323):
         * tracks = new ArrayList(); tracks.add(track.uri);
         * player.play(PlayerStateBuilder.create(PLAY).contextUri(view).index(0).tracks(tracks).viewUri(view)
         *         .nextPageUrl(new StringBuilder(URL).append(track.uri).toString()).build());
         */
        new AppQueue("Lcom/spotify/mobile/android/spotlets/search/player/a;", 76, URL, -1, ""
            + "220371167010778e03005474f52d72203a8f4300620108227110f35201000c016e20f252810012026e20f55221006e20"
            + "f85231006e20f9528100220019161a02f74370205b8d20006e20648d40006e106e8d00000c006e20f65201006e10f152"
            + "01000c015450222e6e20d85210000e00"),
        /*
         * 3.2.0.1197 (6562192):
         * page = new PlayerContextPage(new StringBuilder(URL_3).append(item.getUri()).toString(), null, null, null);
         * player.playWithViewUri(new PlayerContext(view, metadata, null, new PlayerContextPage[] {page}, null),
         *         new PlayOptions(new PlayerContextIndex(0, 0), null, false, null, null), view);
         * The page holds the song itself too. With the song in a page of its own and repeat on, the player would put
         * the song behind itself before it has the next page.
         */
        new AppQueue("Lcsz;", 136, URL_3, 0x74ee, ""
            + "220824261a09ee747020d0d1980072106390"
            + "0c000c096e20d9d198006e10ecd108000c08721065900c000c061205"
            + "12122327af2a4d060705220982117055b96589552324aa2a4d09040522007f1107d107e21203"
            + "7606a06500000706220181117030b1653103120222007511072407257606"
            + "5f65000054a16b487240886561d00e00"),
    };
    private final String player;
    /** Length of the method in units of two bytes. */
    private final int units;
    private final String url;
    /** The number of the address among the texts of the app, which tells the version; -1 to take any. */
    private final int urlIndex;
    private final byte[] oneSong;

    private AppQueue(String player, int units, String url, int urlIndex, String oneSong) {
        this.player = player;
        this.units = units;
        this.url = url;
        this.urlIndex = urlIndex;
        this.oneSong = Bytes.unhex(oneSong);
    }

    /** Makes the change or takes it back. True when the app is as asked for. */
    static synchronized boolean set(RootAccess root, File work, String apk, boolean on) throws IOException {
        File code = new File("/data/dalvik-cache/" + apk.substring(1).replace('/', '@') + "@classes.dex");
        File saved = new File(work, "search-player.bin");
        File bytes = on ? new File(work, "one-song.bin") : saved;
        long at;
        byte[] oneSong = null;
        RandomAccessFile f = new RandomAccessFile(code, "r");
        try {
            Dex dex = new Dex(f);
            at = -1;
            for (AppQueue v : VERSIONS) {
                if (at < 0 && (v.urlIndex < 0 || dex.find(v.url) == v.urlIndex)) {
                    at = dex.code(v.player, "a", v.units);
                    oneSong = v.oneSong;
                }
            }
            if (at < 0) {
                throw new IOException("this version of Spotify starts songs in another way");
            }
            byte[] now = dex.bytes(at, oneSong.length);
            if (Arrays.equals(now, oneSong) == on) {
                return true;
            }
            if (on) {
                write(saved, now);
                write(bytes, oneSong);
            } else if (saved.length() != oneSong.length) {
                return false;
            }
        } finally {
            f.close();
        }
        root.run("am force-stop " + AppLibrary.PACKAGE + "; dd if='" + bytes.getPath() + "' of='" + code.getPath()
                + "' bs=1 count=" + oneSong.length + " seek=" + at + " conv=notrunc && am force-stop "
                + AppLibrary.PACKAGE, TIMEOUT);
        f = new RandomAccessFile(code, "r");
        try {
            return Arrays.equals(new Dex(f).bytes(at, oneSong.length), oneSong) == on;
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
