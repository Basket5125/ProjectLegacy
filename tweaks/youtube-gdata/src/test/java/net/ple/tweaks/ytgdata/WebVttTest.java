package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WebVttTest {

    @Test
    void invidiousWebVttBecomesTranscript() {
        String vtt = "WEBVTT\nKind: captions\nLanguage: en\n\n"
                + "00:00:01.360 --> 00:00:03.040 align:start position:0%\nHello <c>there</c>\n& you\n\n"
                + "01:02.5 --> 01:04.000\nsecond\n";
        assertEquals("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<transcript>"
                + "<text start=\"1.360\" dur=\"1.680\">Hello there\n&amp; you</text>"
                + "<text start=\"62.500\" dur=\"1.500\">second</text></transcript>",
                CaptionsEndpoint.toTranscript(vtt));
    }
}
