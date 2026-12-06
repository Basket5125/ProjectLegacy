package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class ResponsesTest {

    private static JSONObject fixture(String name) throws Exception {
        try (InputStream in = ResponsesTest.class.getResourceAsStream("/" + name)) {
            return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void parsesYouTubeMusicSongSearch() throws Exception {
        List<MusicSearch.Track> tracks = MusicSearch.parseSearch(fixture("ytm-search-songs.json"));
        assertFalse(tracks.isEmpty());
        MusicSearch.Track first = tracks.get(0);
        assertEquals("BLZWkjBXfN8", first.videoId);
        assertEquals("In the End", first.title);
        assertTrue(first.artist.contains("Linkin Park"), first.artist);
        assertTrue(first.durationSeconds > 120, "duration " + first.durationSeconds);
        for (MusicSearch.Track t : tracks) {
            assertTrue(InnertubeEndpoint.isValidVideoId(t.videoId), t.videoId);
        }
    }

    @Test
    void trackJsonIsASkyjamTrack() throws Exception {
        MusicSearch.Track t = MusicSearch.parseSearch(fixture("ytm-search-songs.json")).get(0);
        JSONObject track = new JSONObject(GpmResponses.track(t));
        assertEquals("In the End", track.getString("title"));
        assertTrue(track.toString().contains("BLZWkjBXfN8"));
        JSONArray art = track.optJSONArray("albumArtRef");
        assertNotNull(art);
        assertTrue(art.getJSONObject(0).getString("url").startsWith(GpmEndpoint.ART_PREFIX));
    }

    @Test
    void offersSayPaidAllAccess() {
        JSONObject offers = new JSONObject(GpmResponses.offers());
        assertEquals(4, offers.getInt("accountStatus"));
        assertTrue(offers.getBoolean("lockerAvail"));
    }

    @Test
    void configMarksNautilusUser() {
        JSONObject config = new JSONObject(GpmResponses.forMethod("config", null, "", "", new Config(null), null));
        assertTrue(config.toString().contains("\"isNautilusUser\""));
    }

    @Test
    void unknownCallIsNotAnswered() {
        assertNull(GpmResponses.forMethod("nosuchcall", null, "", "", new Config(null), null));
    }

    @Test
    void videoIdValidation() {
        assertTrue(InnertubeEndpoint.isValidVideoId("BLZWkjBXfN8"));
        assertFalse(InnertubeEndpoint.isValidVideoId("TBLZWkjBXfN8"));
        assertFalse(InnertubeEndpoint.isValidVideoId("bad id/xx"));
    }

    @Test
    void picksOriginalAacTrackFromPlayerAnswer() {
        JSONObject player = new JSONObject("{\"streamingData\":{\"adaptiveFormats\":["
                + "{\"itag\":251,\"mimeType\":\"audio/webm; codecs=\\\"opus\\\"\",\"url\":\"u1\","
                + "\"initRange\":{\"start\":\"0\",\"end\":\"1\"},\"indexRange\":{\"start\":\"2\",\"end\":\"3\"}},"
                + "{\"itag\":139,\"mimeType\":\"audio/mp4; codecs=\\\"mp4a.40.5\\\"\",\"url\":\"u2\",\"averageBitrate\":48000,"
                + "\"initRange\":{\"start\":\"0\",\"end\":\"1\"},\"indexRange\":{\"start\":\"2\",\"end\":\"3\"}},"
                + "{\"itag\":140,\"mimeType\":\"audio/mp4; codecs=\\\"mp4a.40.2\\\"\",\"url\":\"u3\",\"averageBitrate\":128000,"
                + "\"initRange\":{\"start\":\"0\",\"end\":\"1\"},\"indexRange\":{\"start\":\"2\",\"end\":\"3\"}},"
                + "{\"itag\":140,\"mimeType\":\"audio/mp4; codecs=\\\"mp4a.40.2\\\"\",\"url\":\"u4\",\"isDrc\":true,"
                + "\"initRange\":{\"start\":\"0\",\"end\":\"1\"},\"indexRange\":{\"start\":\"2\",\"end\":\"3\"}}]}}");
        assertEquals("u3", YouTubePlayer.pickAudio(player).getString("url"));
    }
}
