package net.ple.tweaks.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/** Sample JSON below is made up in today's shapes; no real account data. */
public class DirectTest {
    private static String item(int n, String type, String rest) {
        return "{\"item_id\":\"" + n + "\",\"user_id\":42,\"timestamp\":170000000000000" + n + ",\"item_type\":\"" + type
                + "\"" + rest + "}";
    }

    private static final String THREAD = "{\"thread_id\":\"340\",\"thread_title\":\"ann\",\"users\":[{\"pk_id\":\"42\","
            + "\"username\":\"ann\"}],\"has_older\":true,\"oldest_cursor\":\"C1\",\"last_activity_at\":1700000000000001,"
            + "\"last_seen_at\":{\"42\":{\"timestamp\":\"1700000000000001\",\"item_id\":\"1\",\"x\":{}},\"7\":{}},\"items\":["
            + item(1, "text", ",\"text\":\"hi\"") + "," + item(2, "like", ",\"like\":\"x\"") + ","
            + item(3, "media", ",\"media\":{\"id\":\"9\",\"media_type\":1,\"image_versions2\":{\"candidates\":[{\"url\":"
                    + "\"https://x/a.jpg\"}]}}") + ","
            + item(4, "xma_media_share", ",\"xma_media_share\":[{\"title_text\":\"Cat\",\"target_url\":\"https://i/p/1\"}]")
            + "," + item(5, "voice_media", ",\"voice_media\":{}") + "," + item(6, "text", ",\"hide_in_thread\":1") + ","
            + item(7, "media", ",\"media\":null") + "]}";

    @Test
    public void messagesGetKindsTheOldAppKnows() throws Exception {
        JSONObject t = Direct.answer("{\"thread\":" + THREAD + "}", "7").getJSONObject("thread");
        JSONArray items = t.getJSONArray("items");
        String[] kinds = {"text", "like", "media", "text", "text", "text"};
        assertEquals(kinds.length, items.length());
        for (int i = 0; i < kinds.length; i++) {
            assertEquals(kinds[i], items.getJSONObject(i).getString("item_type"));
            assertEquals("ann", items.getJSONObject(i).getJSONObject("user").getString("username"));
        }
        assertEquals("ann", items.getJSONObject(2).getJSONObject("media").getJSONObject("user").getString("username"));
        assertEquals("[shared post] Cat https://i/p/1", items.getJSONObject(3).getString("text"));
        assertEquals("[voice message]", items.getJSONObject(4).getString("text"));
        assertTrue(t.getBoolean("more_available_max"));
        assertEquals(1, t.getJSONObject("last_seen_at").length());
    }

    @Test
    public void sharedPostsAreDrawnAsPosts() throws Exception {
        String x = "[{\"target_url\":\"https://www.instagram.com/reel/BAAAAAAAAAA/?id=77_88\",\"preview_url\":"
                + "\"https://x/r.jpg\",\"header_title_text\":\"bo.b\",\"preview_width\":360,\"preview_height\":640}]";
        String thread = THREAD.replace(item(2, "like", ",\"like\":\"x\""), item(2, "xma_clip", ",\"xma_clip\":" + x));
        JSONObject m = Direct.answer("{\"thread\":" + thread + "}", "7").getJSONObject("thread").getJSONArray("items")
                .getJSONObject(1);
        assertEquals("media_share", m.getString("item_type"));
        JSONObject p = m.getJSONObject("media_share");
        assertEquals("77_88", p.getString("id"));
        assertEquals("bo.b", p.getJSONObject("user").getString("username"));
        assertEquals("ann", m.getJSONObject("user").getString("username"));
        assertEquals("65", Direct.mediaId("BB"));
        assertEquals(0, p.getInt("like_count"));
        assertFalse(p.getBoolean("has_liked"));
    }

    @Test
    public void sharedReelsGetTheirVideo() throws Exception {
        JSONObject preview = new JSONObject("{\"id\":\"77_88\",\"ple_preview\":true}");
        JSONObject gone = new JSONObject("{\"id\":\"99_88\",\"ple_preview\":true}");
        JSONObject thread = new JSONObject().put("items", new JSONArray().put(new JSONObject().put("media_share", preview))
                .put(new JSONObject().put("media_share", gone)).put(new JSONObject().put("text", "x")));
        Posts p = new Posts();
        java.util.List<String> ask = p.fill(thread, 1000);
        assertEquals("media/infos/?media_ids=77%2C99", Posts.target(ask));
        assertEquals(1, p.learn(ask, "{\"items\":[{\"id\":\"77_88\",\"media_type\":2,\"user\":{\"pk\":88},"
                + "\"image_versions2\":{\"candidates\":[{\"url\":\"https://x/r.jpg\"}]},"
                + "\"video_versions\":[{\"url\":\"https://x/r.mp4\"}]}]}", 1000, false));
        assertEquals(0, p.fill(thread, 1000).size());
        assertEquals(2, thread.getJSONArray("items").getJSONObject(0).getJSONObject("media_share").getInt("media_type"));
        assertTrue(thread.getJSONArray("items").getJSONObject(1).getJSONObject("media_share").getBoolean("ple_preview"));
        assertEquals(1, p.fill(thread, 2 * 60 * Cache.MINUTE).size());
    }

    @Test
    public void sendsOneMessageInTodaysForm() throws Exception {
        Form f = Direct.sending(Form.parse("text=a%26b&thread_ids=%5B340%5D&client_context=abc&_csrftoken=x"), "abc", "u", "d");
        assertEquals("a&b", f.get("text"));
        assertEquals("[340]", f.get("thread_ids"));
        assertEquals(Direct.token("abc"), f.get("client_context"));
        assertTrue(f.get("client_context").matches("[0-9]{19}"));
        assertFalse(f.encode().contains("csrftoken"));
        assertTrue(Direct.canSend("direct_v2/threads/broadcast/text/"));
        assertFalse(Direct.canSend("direct_v2/threads/broadcast/upload_photo/"));
        assertFalse(Direct.canSend("direct_v2/threads/1/leave/"));
        assertEquals("340", Direct.sentTo(new JSONObject("{\"status\":\"ok\",\"payload\":{\"thread_id\":\"340\"}}")));
        assertEquals("", Direct.sentTo(new JSONObject("{\"status\":\"fail\"}")));
        String t = "{\"thread\":" + THREAD.replace("\"text\":\"hi\"", "\"text\":\"hi\",\"client_context\":\""
                + Direct.token("abc") + "\"") + "}";
        assertEquals("abc", Direct.sent(t, "7", "abc").getJSONArray("threads").getJSONObject(0).getJSONArray("items")
                .getJSONObject(0).getString("client_context"));
    }

    @Test
    public void inboxPages() throws Exception {
        JSONObject box = Direct.answer("{\"inbox\":{\"threads\":[" + THREAD + ",{\"thread_id\":\"1\",\"users\":[]}],"
                + "\"has_older\":true,\"oldest_cursor\":\"Z\",\"unseen_count\":2}}", "7").getJSONObject("inbox");
        assertEquals(1, box.getJSONArray("threads").length());
        assertEquals("Z", box.getString("next_max_id"));
        assertEquals("direct_v2/inbox/?cursor=Z&direction=older&limit=20&thread_message_limit=5",
                Direct.target("direct_v2/inbox/", "Z"));
        assertEquals("direct_v2/threads/340/?limit=20", Direct.target("direct_v2/threads/340/", null));
    }

    @Test
    public void nothingPrivateInTheLog() {
        assertEquals("{text=1}", Direct.shape("{\"item_type\": \"text\",\"text\":\"secret\"}"));
        assertTrue(Direct.isMark("direct_v2/threads/1/items/2/seen/"));
        assertFalse(Direct.isMark("direct_v2/threads/broadcast/text/"));
    }

    @Test
    public void homeFeedSwitchesDirectOn() throws Exception {
        assertTrue(Translate.timeline("{\"feed_items\":[]}", false, true).getBoolean("is_direct_v2_enabled"));
    }
}
