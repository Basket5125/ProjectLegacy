package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/** What YouTubeFix uses of this code: YouTube's own streams, and the counts under the thumbs. */
class DirectPlaybackTest {

    private static String format(int itag, String mime, String extra) {
        return "{\"itag\":" + itag + ",\"url\":\"https://r1.googlevideo.com/v?itag=" + itag + "\",\"mimeType\":\"" + mime
                + "\",\"bitrate\":1000,\"contentLength\":\"5000\"" + extra + "}";
    }

    private static final String RANGES =
            ",\"initRange\":{\"start\":\"0\",\"end\":\"739\"},\"indexRange\":{\"start\":\"740\",\"end\":\"1200\"}";

    private static YoutubeiResponses.PlayerInfo direct(String... formats) throws Exception {
        YoutubeiResponses.PlayerInfo info = new YoutubeiResponses.PlayerInfo();
        YoutubeiEndpoint.addDirectFormats(info, new JSONObject("{\"streamingData\":{\"adaptiveFormats\":["
                + String.join(",", formats) + "]}}"));
        return info;
    }

    @Test
    void offersWhatEveryPhoneDecodesAndTheSoundOnce() throws Exception {
        String avc = "video/mp4; codecs=\\\"avc1.64002a\\\"";
        String size = ",\"width\":1920,\"height\":1080,\"quality\":\"hd1080\",\"qualityLabel\":\"1080p60\"";
        YoutubeiResponses.PlayerInfo info = direct(format(299, avc, size + RANGES),
                format(137, avc, size), // no index: the app's player cannot seek in it
                format(303, "video/webm; codecs=\\\"vp9\\\"", size + RANGES),
                format(140, "audio/mp4; codecs=\\\"mp4a.40.2\\\"", RANGES));
        assertEquals(2, info.formats.size());
        YoutubeiResponses.StreamFormat video = info.formats.get(0);
        assertEquals(299, video.itag);
        assertTrue(video.adaptive);
        assertEquals("1080p60", video.label);
        assertEquals(1200, video.indexRange[1]);
        assertEquals(140, info.formats.get(1).itag);
    }

    @Test
    void picturesWithoutSoundAreNotOffered() throws Exception {
        assertTrue(direct(format(137, "video/mp4; codecs=\\\"avc1.64002a\\\"", RANGES)).formats.isEmpty());
    }

    private static String buttons(String likes, String dislikes, int version) throws Exception {
        InnertubeEndpoint.Video video = new InnertubeEndpoint.Video();
        video.id = "abcdefghijk";
        video.likes = likes;
        video.dislikes = dislikes;
        return new String(YoutubeiResponses.likeButtons(video, version).toByteArray(), "ISO-8859-1");
    }

    @Test
    void countsAreTextIn5x() throws Exception {
        String both = buttons("17432", "587", 5);
        assertTrue(both.contains("17.4K"));
        assertTrue(both.contains("587") && both.contains("588"));
        assertFalse(buttons("17432", "", 5).contains("588"));
        assertTrue(buttons("17432", "587", 12).contains("17432 likes"));
    }
}
