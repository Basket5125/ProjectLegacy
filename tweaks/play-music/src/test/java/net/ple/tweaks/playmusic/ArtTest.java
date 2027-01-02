package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class ArtTest {
    private static String url(String real, String size, String tail) {
        String a = Art.address(real);
        return Art.sized(Art.inside(a.substring(a.lastIndexOf('/') + 1) + tail), size);
    }

    @Test
    public void picturesComeInTheWantedSize() {
        String real = "https://lh3.googleusercontent.com/ab-c_d=w120-h120-l90-rj";
        assertEquals("https://lh3.googleusercontent.com/ab-c_d=w200-h200-l90-rj", url(real, "w200-h200", ""));
        assertEquals("https://lh3.googleusercontent.com/ab-c_d=w544-h544-l90-rj", url(real, null, "=s512-c"));
        assertEquals("https://i.ytimg.com/vi/abc/hq.jpg?x=1", url("https://i.ytimg.com/vi/abc/hq.jpg?x=1", "w9-h9", ""));
        assertEquals("", url("https://example.com/googleusercontent.com/a", null, ""));
        assertEquals("", url("http://127.0.0.1/", null, ""));
        assertEquals("", Art.inside("%%"));
        assertEquals("https://lh3.googleusercontent.com/ab-c_d=w200-h200-l90-rj-fcrop64=1,7fff0000ffff7fff",
                url(Art.quarter(real, 1), "w200-h200", ""));
    }
}
