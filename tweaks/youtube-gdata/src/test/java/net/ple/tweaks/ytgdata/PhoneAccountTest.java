package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

final class PhoneAccountTest {

    private static String tile(String type, String id, String lines) {
        return "{\"tileRenderer\":{\"contentType\":\"TILE_CONTENT_TYPE_" + type + "\",\"contentId\":\"" + id + "\","
                + "\"header\":{\"tileHeaderRenderer\":{\"thumbnail\":{\"thumbnails\":[{\"url\":\"https://i/1.jpg\"}]},"
                + "\"thumbnailOverlays\":[{\"thumbnailOverlayTimeStatusRenderer\":{\"style\":\"DEFAULT\","
                + "\"text\":{\"simpleText\":\"3:07\"}}}]}},"
                + "\"metadata\":{\"tileMetadataRenderer\":{\"title\":{\"simpleText\":\"T " + id + "\"},\"lines\":[{"
                + "\"lineRenderer\":{\"items\":[" + lines + "]}}]}}}}";
    }

    private static String text(String text) {
        return "{\"lineItemRenderer\":{\"text\":{\"simpleText\":\"" + text + "\"}}}";
    }

    @Test
    void tvPageBecomesAWebList() throws Exception {
        String lines = text("Channel") + "," + text(" \u00a0 ")
                + ",{\"lineItemRenderer\":{\"icon\":{\"iconType\":\"PLAY_ARROW_OUTLINED\"}}}," + text("12K")
                + "," + text(" \u00a0 ") + "," + text("2 days ago");
        JSONObject tv = new JSONObject("{\"sectionListRenderer\":{\"contents\":[{\"horizontalListRenderer\":{\"items\":["
                + tile("VIDEO", "aaaaaaaaaaa", lines) + "," + tile("SHORTS", "bbbbbbbbbbb", lines) + ","
                + tile("PLAYLIST", "PL1", lines)
                + "],\"continuations\":[{\"nextContinuationData\":{\"continuation\":\"row\"}}]}}],"
                + "\"continuations\":[{\"nextContinuationData\":{\"continuation\":\"page\"}}]}}");

        JSONObject web = PhoneAccount.lists(tv);

        JSONArray contents = web.getJSONArray("contents");
        assertEquals(3, contents.length());
        InnertubeEndpoint.Video video = InnertubeEndpoint.parseVideo(
                contents.getJSONObject(0).getJSONObject("playlistVideoRenderer"));
        assertEquals("aaaaaaaaaaa|T aaaaaaaaaaa|Channel|12K|2 days ago|3:07|https://i/1.jpg", video.id + "|" + video.title
                + "|" + video.channel + "|" + video.views + "|" + video.published + "|" + video.duration
                + "|" + video.thumbnail);
        assertEquals("PL1", contents.getJSONObject(1).getJSONObject("lockupViewModel").getString("contentId"));
        assertEquals("tv:page", InnertubeEndpoint.lastContinuation(web));
    }

    @Test
    void newCommentNamesItsVideo() {
        assertEquals("EgtkUXc0dzlXZ1hjUSoCCABQBw%3D%3D", CommentActions.createParams("dQw4w9WgXcQ"));
        assertEquals("", CommentActions.createParams("not a video"));
    }
}
