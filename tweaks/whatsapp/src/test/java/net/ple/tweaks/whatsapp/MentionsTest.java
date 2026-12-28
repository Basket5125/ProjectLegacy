package net.ple.tweaks.whatsapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class MentionsTest {
    private static final List<Mentions.Person> PEOPLE = Arrays.asList(
            new Mentions.Person("111111111@lid", "Łukasz Żak", "48600700800"),
            new Mentions.Person("222222222@lid", "~Anna", "48600700801"),
            new Mentions.Person("333333333@lid", "Anna Maria", null),
            new Mentions.Person("444444444@lid", "Jan A", null),
            new Mentions.Person("555555555@lid", "Jan B", null));

    private static String sent(String text) throws Exception {
        byte[] m = Mentions.message(text, PEOPLE);
        return m == null ? null : new String(m, "UTF-8");
    }

    @Test
    void showsNamesForNumbers() {
        assertEquals("hej @Łukasz $1, @999999999 a@111111111", Mentions.show("hej @111111111, @999999999 a@111111111",
                Collections.singletonMap("111111111", "Łukasz $1")));
        assertTrue(Mentions.unknown("@999999999", Collections.<String, String>emptyMap()));
        assertFalse(Mentions.unknown("mail a@999999999", Collections.<String, String>emptyMap()));
    }

    @Test
    void mentionsByNameOrPhone() throws Exception {
        // Field 6: {1: "@111111111", 17: {15: the jid}}.
        byte[] message = Mentions.message("@lukasz zak", PEOPLE);
        assertEquals("\n\n@111111111", new String(message, 2, 12, "UTF-8"));
        assertEquals(6 << 3 | 2, message[0]);
        assertEquals(message.length - 2, message[1]);
        assertTrue(sent("@lukasz zak hej").contains("@111111111 hej"));
        assertTrue(sent("@lukasz zak hej").endsWith("111111111@lid"));
        assertTrue(sent("no @Łukasz!").contains("no @111111111!"));
        assertTrue(sent("@600 700 800 co tam").contains("@111111111 co tam"));
        assertTrue(sent("@+48600700801").contains("@222222222"));
        assertTrue(sent("@anna maria").contains("@333333333"));
        assertTrue(sent("@anna mario").contains("@222222222 mario"));
    }

    @Test
    void leavesUnclearTextAlone() throws Exception {
        assertNull(sent("@Jan hej"));
        assertNull(sent("anna@example.com"));
        assertNull(sent("@nikt"));
        assertNull(sent("@"));
    }
}
