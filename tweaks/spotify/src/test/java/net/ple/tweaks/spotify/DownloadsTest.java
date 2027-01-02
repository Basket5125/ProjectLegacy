package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DownloadsTest {
    @TempDir
    File dir;

    private final Log log = new Log() {
        public void info(String m) { }

        public void debug(String m) { }

        public void tell(String title, String text) { }
    };

    private static void report(Downloads d, String... fields) {
        d.report(Bytes.utf8(String.join("\t", fields)));
    }

    @Test
    void makesTheNextSongsOfTheListInItsFormat() throws Exception {
        Store store = new Store(new File(dir, "ids.txt"));
        LinkedBlockingQueue<String> made = new LinkedBlockingQueue<>();
        Audio audio = new Audio(new Catalog(null, store), null, null, new File(dir, "audio"), 1, log) {
            @Override
            void make(byte[] fileId) {
                made.add(fileId[15] + "/" + (Bytes.i32(fileId, 16) & 0xff));
            }
        };
        List<byte[]> songs = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            byte[] gid = new byte[16];
            gid[15] = (byte) i;
            songs.add(gid);
        }
        Downloads d = new Downloads(audio, store, uri -> songs, log);
        report(d, "253", "1", "link-added", "spotify:user:x:playlist:y");
        assertTrue(audio.keep);
        assertEquals(null, made.poll(200, TimeUnit.MILLISECONDS)); // the format is not known yet
        d.read(Metadata.audioFile(songs.get(0), Metadata.OGG_160));
        for (String want : Arrays.asList("2/1", "3/1", "4/1")) {
            assertEquals(want, made.poll(2, TimeUnit.SECONDS));
        }
        assertEquals(null, made.poll(200, TimeUnit.MILLISECONDS)); // enough ahead
        d.read(Metadata.audioFile(songs.get(1), Metadata.OGG_160));
        assertEquals("5/1", made.poll(2, TimeUnit.SECONDS));
        report(d, "151", "3", "spotify:main", "", "state-handler", "not-syncing", "");
        assertFalse(audio.keep);
        d.read(Metadata.audioFile(songs.get(2), Metadata.OGG_160));
        assertEquals(null, made.poll(200, TimeUnit.MILLISECONDS));
        d.close();
    }
}
