package net.ple.tweaks.tunein;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TuneInTweakTest {

    @Test
    void rewritesHttpsStreamsOnly() throws Exception {
        String json = "{\"url\": \"https://radio.example.pl/listen/a.mp3\", \"x\": \"http://plain.example/b.mp3\"}";
        String out = TuneInTweak.rewrite(json, null);
        assertTrue(out.contains("\"url\": \"" + TuneInTweak.RELAY + "https%3A%2F%2Fradio.example.pl%2Flisten%2Fa.mp3\""));
        assertTrue(out.contains("http://plain.example/b.mp3"));
    }

    @Test
    void resolvesRelativePlaylistEntries() throws Exception {
        String m3u8 = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow/index.m3u8\n";
        String out = TuneInTweak.rewrite(m3u8, "https://cdn.example.com/live/master.m3u8");
        String line = out.split("\n")[2];
        assertEquals("https://cdn.example.com/live/low/index.m3u8", TuneInTweak.unwrap(line));
    }

    @Test
    void detectsPlaylists() {
        assertTrue(TuneInTweak.isPlaylist("https://a/x.pls?t=1", "application/octet-stream"));
        assertTrue(TuneInTweak.isPlaylist("https://a/live", "application/vnd.apple.mpegurl"));
        assertTrue(!TuneInTweak.isPlaylist("https://a/radio.mp3", "audio/mpeg"));
    }
}
