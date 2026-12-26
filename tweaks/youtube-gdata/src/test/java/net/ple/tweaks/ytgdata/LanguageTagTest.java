package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class LanguageTagTest {

    @Test
    void normalizesWhatYouTubeAccepts() {
        assertEquals("pt-BR", InnertubeEndpoint.languageTag("pt-br"));
        assertEquals("pt-BR", InnertubeEndpoint.languageTag(" pt_BR "));
        assertEquals("pt", InnertubeEndpoint.languageTag("PT"));
        assertEquals("he", InnertubeEndpoint.languageTag("iw"));
        assertEquals("zh-Hant", InnertubeEndpoint.languageTag("zh-hant"));
        assertEquals("en", InnertubeEndpoint.languageTag("en"));
    }

    @Test
    void rejectsWhatYouTubeAnswersWith400() {
        assertNull(InnertubeEndpoint.languageTag(""));
        assertNull(InnertubeEndpoint.languageTag("Portuguese"));
        assertNull(InnertubeEndpoint.languageTag("português"));
        assertNull(InnertubeEndpoint.languageTag("pt-BR-x"));
        assertNull(InnertubeEndpoint.languageTag(null));
    }
}
