package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public final class ScreensTest {
    @Test
    public void findsTheTempoInTheNameOfAPlaylist() {
        assertTrue(Screens.names("160 BPM Running", 160));
        assertTrue(Screens.names("Rock | 160bpm", 160));
        assertFalse(Screens.names("150-160 BPM", 160));
        assertFalse(Screens.names("1160 BPM", 160));
        assertFalse(Screens.names("Top 160 songs", 160));
    }

    @Test
    public void everyHourHasAMoment() {
        assertEquals("sleep", Screens.moment(0));
        assertEquals("commute", Screens.moment(9));
        assertEquals("sleep", Screens.moment(23));
    }

    @Test
    public void stationsNameTheirSeed() {
        assertEquals("spotify:artist:x", Radio.seed("spotify:station:artist:x"));
        assertEquals("spotify:artist:x", Radio.seed("spotify:artist:x"));
    }
}
