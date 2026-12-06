package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChannelNamesAndBypassTest {

    @Test
    void creditShowsDisplayNameAndResolvesBack() {
        assertEquals("Allegro", ChannelNames.credit("Allegro", "UCKI3iYa4A86oD2R01Njr4oA"));
        assertEquals("UCKI3iYa4A86oD2R01Njr4oA", ChannelNames.idFor("Allegro"));
        assertEquals("UCx", ChannelNames.credit("  ", "UCx"));
        assertNull(ChannelNames.idFor("never written"));
    }

    @Test
    void bypassCommandSetsAndRemovesEveryKey() {
        String on = UpdateCheckBypass.command(true);
        String off = UpdateCheckBypass.command(false);
        assertTrue(on.startsWith("am broadcast -a com.google.gservices.intent.action.GSERVICES_OVERRIDE"));
        for (String key : UpdateCheckBypass.KEYS) {
            assertTrue(on.contains(" -e '" + key + "' 0"), key);
            assertTrue(off.contains(" --esn '" + key + "'"), key);
        }
        assertFalse(off.contains(" -e "));
    }

    @Test
    void hostHeaderWithoutPort() {
        assertEquals("gdata.youtube.com", YouTubeGDataTweak.stripPort("gdata.youtube.com:80"));
        assertEquals("gdata.youtube.com", YouTubeGDataTweak.stripPort("gdata.youtube.com"));
    }
}
