package net.ple.tweaks.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/** Sample JSON below is made up in today's shapes; no real account data. */
public class ActivityTest {
    private static JSONObject story(int type, String args) throws Exception {
        return new JSONObject().put("type", type).put("story_type", 999).put("args", new JSONObject(args));
    }

    private static final String PIC = "\"profile_image\":\"https://x/p.jpg\",\"profile_id\":42,\"timestamp\":1700000000.5";

    private static JSONArray shown(JSONObject... stories) throws Exception {
        JSONArray a = new JSONArray();
        for (JSONObject s : stories) {
            a.put(s);
        }
        return Activity.inbox(new JSONObject().put("old_stories", a).toString(), 0).getJSONArray("old_stories");
    }

    @Test
    public void storiesGetAKindTheOldAppKnows() throws Exception {
        String post = "{\"id\":\"1_2\",\"image\":\"https://x/a.jpg\"}";
        JSONArray a = shown(story(101, "{\"text\":\"ann liked\",\"media\":[" + post + "]," + PIC + "}"),
                story(77, "{\"text\":\"ann liked\",\"media\":[" + post + "," + post + "]," + PIC + "}"),
                story(3, "{\"text\":\"ann follows\",\"inline_follow\":{\"following\":true,\"user_info\":"
                        + "{\"pk\":42,\"username\":\"ann\"}}," + PIC + "}"),
                story(500, "{\"text\":\"hello\"," + PIC + "}"), story(13, "{\"text\":\"no picture\"}"),
                story(13, "{" + PIC + "}"));
        assertEquals(4, a.length());
        for (int i = 0; i < 4; i++) {
            assertEquals(i + 1, a.getJSONObject(i).getInt("type"));
        }
        assertTrue(a.getJSONObject(2).getJSONObject("args").getJSONObject("inline_follow").getBoolean("following"));
        assertEquals("1700000000", a.getJSONObject(0).getJSONObject("args").get("timestamp").toString());
    }

    @Test
    public void dropsLinksTheOldAppCannotDraw() throws Exception {
        JSONArray l = shown(story(1, "{\"text\":\"ann liked\",\"links\":[{\"type\":\"user\",\"id\":42,\"start\":0,\"end\":3},"
                + "{\"type\":\"reel\",\"id\":1,\"start\":0,\"end\":3},{\"type\":\"user\",\"id\":1,\"start\":0,\"end\":99}],"
                + PIC + "}")).getJSONObject(0).getJSONObject("args").getJSONArray("links");
        assertEquals(1, l.length());
    }

    @Test
    public void readsRichText() throws Exception {
        JSONObject a = shown(story(1, "{\"rich_text\":\"{ann|000000|1|user?id=42} and {bo|000000|1|user?username=b&id=7}"
                + " liked {it|1|2}. 3h\"," + PIC + "}")).getJSONObject(0).getJSONObject("args");
        assertEquals("ann and bo liked it. 3h", a.getString("text"));
        JSONObject second = a.getJSONArray("links").getJSONObject(1);
        assertEquals("7", second.getString("id"));
        assertEquals("bo", a.getString("text").substring(second.getInt("start"), second.getInt("end")));
    }

    @Test
    public void bubbleOnlyForNewerStories() throws Exception {
        String in = new JSONObject().put("counts", new JSONObject().put("likes", 3)).put("new_stories",
                new JSONArray().put(story(1, "{\"text\":\"t\"," + PIC + "}"))).toString();
        JSONObject first = Activity.inbox(in, 0);
        assertEquals(3, first.getJSONObject("counts").getInt("likes"));
        assertEquals(0, Activity.inbox(in, Activity.newest(first)).getJSONObject("counts").getInt("likes"));
        assertFalse(Activity.shape(in).contains("p.jpg"));
    }
}
