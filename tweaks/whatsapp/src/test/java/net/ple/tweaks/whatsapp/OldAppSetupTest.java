package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.whatsapp.App;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import javax.crypto.Cipher;
import org.junit.jupiter.api.Test;

class OldAppSetupTest {

    @Test
    void meFileMatchesJavaSerialization() throws Exception {
        App.Me me = new App.Me();
        me.cc = "48";
        me.number = "500100200";
        me.jabber_id = "48500100200";
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        ObjectOutputStream out = new ObjectOutputStream(expected);
        out.writeObject(me);
        out.close();
        assertArrayEquals(expected.toByteArray(), Registration.meFile("48", "500100200", "48500100200"));
    }

    @Test
    void pwFileDecryptsWithTheOldAppsRecipe() throws Exception {
        byte[] pw = new byte[20];
        for (int i = 0; i < pw.length; i++) {
            pw[i] = (byte) (i * 7 + 1);
        }
        byte[] salt = {1, 2, 3, 4};
        byte[] iv = new byte[16];
        byte[] file = Registration.pwFile(pw, "48500100200", salt, iv);
        byte[] blob = (byte[]) new ObjectInputStream(new ByteArrayInputStream(file)).readObject();
        assertEquals(2 + 4 + 16 + 20, blob.length);
        assertEquals(0, blob[0]);
        assertEquals(1, blob[1]);
        byte[] ct = new byte[20];
        System.arraycopy(blob, 22, ct, 0, 20);
        assertArrayEquals(pw, Registration.pwCipher(Cipher.DECRYPT_MODE, ct, "48500100200", salt, iv));
    }

    @Test
    void preferencesKeepOtherEntries() {
        String xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
                + "    <boolean name=\"custom_ringtone\" value=\"true\" />\n"
                + "    <int name=\"registration_state\" value=\"1\" />\n</map>\n";
        String out = Registration.preferences(xml, "48", "500100200");
        assertTrue(out.contains("custom_ringtone"));
        assertTrue(out.contains("<int name=\"registration_state\" value=\"2\" />"));
        assertEquals(out.indexOf("registration_state"), out.lastIndexOf("registration_state"));
        assertTrue(out.contains("<string name=\"ph\">500100200</string>"));
        assertTrue(Registration.preferences("", "48", "1").contains("<map>"));
    }

    @Test
    void clockOffsetLandsInsideTheWindowInWholeWeeks() {
        long now = 1796947200L; // 2026-12-12
        long offset = OldAppSetup.chooseOffset(now, 0, OldAppSetup.expiry(48446));
        long fake = now - offset;
        assertEquals(0, offset % (7 * OldAppSetup.DAY));
        assertTrue(fake < OldAppSetup.BUILD_EXPIRY_SECONDS - 3 * OldAppSetup.DAY);
        assertTrue(fake > OldAppSetup.BUILD_EXPIRY_SECONDS - 90 * OldAppSetup.DAY);
        assertEquals(offset, OldAppSetup.chooseOffset(now + 30 * OldAppSetup.DAY, offset, OldAppSetup.expiry(48446)));
        assertTrue(OldAppSetup.chooseOffset(now + 120 * OldAppSetup.DAY, offset, OldAppSetup.expiry(48446)) > offset);
    }

    @Test
    void theNewerAppLivesIn2015() {
        long now = 1796947200L; // 2026-12-12
        long expiry = OldAppSetup.expiry(OldAppSetup.VERSION_2015);
        long offset = OldAppSetup.chooseOffset(now, OldAppSetup.chooseOffset(now, 0, OldAppSetup.expiry(48446)), expiry);
        assertEquals(0, offset % (7 * OldAppSetup.DAY));
        assertTrue(now - offset < expiry - 3 * OldAppSetup.DAY);
        assertTrue(now - offset > expiry - 120 * OldAppSetup.DAY);
        assertEquals(OldAppSetup.BUILD_EXPIRY_SECONDS, OldAppSetup.expiry(0));
    }

    @Test
    void addressBookNumbersBecomeInternational() {
        assertEquals("48500100200", FunXmppServer.normalize("+48 500-100-200", "48"));
        assertEquals("4915112345678", FunXmppServer.normalize("0151 12345678", "49"));
        assertEquals("4915112345678", FunXmppServer.normalize("0049 151 12345678", "48"));
        assertEquals("48500100200", FunXmppServer.normalize("500100200", "48"));
        assertEquals(null, FunXmppServer.normalize("112", "48"));
    }

    @Test
    void staleWeeksUndoesAClockShiftChange() {
        long week = 7 * OldAppSetup.DAY * 1000L;
        long now = 1399570000000L;
        assertEquals(0, OldAppSetup.staleWeeks(now - 60000L, now)); // In the past: nothing to undo.
        assertEquals(0, OldAppSetup.staleWeeks(now + 3600000L, now)); // A server clock a bit ahead.
        assertEquals(1, OldAppSetup.staleWeeks(now + 5 * OldAppSetup.DAY * 1000L, now)); // Offset grew by a week.
        assertEquals(1, OldAppSetup.staleWeeks(now + week + 3600000L, now)); // Same, with a zone-correction hour.
        assertEquals(11, OldAppSetup.staleWeeks(now + 11 * week - OldAppSetup.DAY * 1000L, now)); // Window jump.
    }
}
