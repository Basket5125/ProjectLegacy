package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class CatalogTest {
    private static Song song(String id, String title, String artist, int seconds, boolean video) {
        Song s = new Song(id, title, artist);
        s.durationSec = seconds;
        s.video = video;
        return s;
    }

    @Test
    public void knownRecordingsReplaceVideosWithoutAskingYouTube(@TempDir Path dir) throws Exception {
        File file = dir.resolve("recordings.txt").toFile();
        Files.write(file.toPath(), ("videovideo1\tsongsongso1\tTitle\tArtist\t\tAlbum\t\thttps://x/y\t200\n"
                + "broken line\n").getBytes("UTF-8"));
        Catalog c = new Catalog(null, file);
        List<Song> r = c.withoutVideos(Arrays.asList(song("videovideo1", "Title", "Artist", 230, true),
                song("videovideo2", "Other", "Artist", 100, true), song("songsongso3", "Third", "Artist", 90, false)));
        assertEquals("songsongso1", r.get(0).videoId);
        assertEquals("Album", r.get(0).album);
        assertEquals("video:videovideo2", Art.of(r.get(1)));
        assertEquals("songsongso3", r.get(2).videoId);
        assertEquals("songsongso1", c.playable("videovideo1"));
        assertEquals("songsongso9", c.playable("songsongso9"));
    }

    @Test
    public void aCoverIsNotTheRecording() {
        Song wanted = song("a", "Take On Me", "a-ha", 228, true);
        List<Song> found = Arrays.asList(song("b", "Take On Me", "Karolina Protsenko", 228, false),
                song("c", "Take On Me (2015 Remaster)", "a-ha", 225, false));
        assertEquals("c", Match.choose(wanted, Match.by(wanted, found)).videoId);
    }
}
