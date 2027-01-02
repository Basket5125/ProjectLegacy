package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;

/** Albums are made of recordings, not of music videos (issue #20). */
class CatalogTest {

    private static Song song(String id, int seconds, boolean video) {
        Song s = new Song(id, "T", "A");
        s.durationSec = seconds;
        s.video = video;
        return s;
    }

    @Test
    void theRecordingReplacesTheVideo() {
        Song video = song("BEz8N8AT-yo", 258, true);
        Catalog.useRecordings(Arrays.asList(video), Arrays.asList(song("O8Hgs3WF1mQ", 258, false)));
        assertEquals("O8Hgs3WF1mQ", video.videoId);
        assertEquals("T", video.title);
    }

    @Test
    void anotherSongAtTheSamePlaceIsLeftAlone() {
        Song video = song("BEz8N8AT-yo", 258, true);
        Catalog.useRecordings(Arrays.asList(video), Arrays.asList(song("SaOVWvqnWak", 223, false)));
        assertEquals("BEz8N8AT-yo", video.videoId);
        Catalog.useRecordings(Arrays.asList(video), Collections.<Song>emptyList());
        assertTrue(video.video);
    }
}
