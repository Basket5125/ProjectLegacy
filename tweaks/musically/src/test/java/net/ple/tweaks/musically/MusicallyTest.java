package net.ple.tweaks.musically;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class MusicallyTest {
    private static final String CDN = "https://p16-common-sign.tiktokcdn-eu.com/a~b:1.jpeg?x=%2B&y=\u017c";

    private static JSONObject rate(String codec, long size, String url) throws Exception {
        return new JSONObject().put("CodecType", codec).put("PlayAddr",
                new JSONObject().put("DataSize", size).put("UrlList", new JSONArray().put(url)));
    }

    private static JSONObject item() throws Exception {
        return new JSONObject().put("id", "7721262244444638516").put("desc", "hi #fyp")
                .put("video", new JSONObject().put("duration", 25).put("width", 576).put("height", 1024)
                        .put("cover", CDN).put("codecType", "h264").put("playAddr", "https://v16.tiktok.com/v"))
                .put("author", new JSONObject().put("uniqueId", "some.one").put("nickname", "Some One"))
                .put("stats", new JSONObject().put("diggCount", 308600).put("commentCount", 5724))
                .put("music", new JSONObject().put("id", "6817195494956075009").put("title", "Song"));
    }

    @Test
    void mediaLinksSurviveTheRoundTrip() {
        for (String url : new String[] {CDN, CDN + "a", CDN + "ab"}) {
            String link = Media.file(url, "jpg");
            assertTrue(link.matches("http://www\\.musical\\.ly/ple/f/[A-Za-z0-9_-]+\\.jpg"), link);
            assertEquals(url, Media.target(link.substring((Media.BASE + "f/").length())));
        }
    }

    @Test
    void mediaRouteRefusesOtherHosts() {
        for (String url : new String[] {"https://example.com/a", "http://p16.tiktokcdn.com/a",
            "https://eviltiktokcdn.com/a", "https://example.com/?.tiktokcdn.com", "https://x.tiktokcdn.com@evil.com/",
            "https://evil.com\\.tiktokcdn.com/", "https://127.0.0.1/"}) {
            assertFalse(Media.allowed(url), url);
            assertEquals("", Media.file(url, "jpg"));
        }
        assertNull(Media.target("not*valid.jpg"));
    }

    @Test
    void picksTheSmallestH264File() throws Exception {
        JSONObject v = new JSONObject().put("bitrateInfo", new JSONArray()
                .put(rate("h265_hvc1", 10, "https://v1.tiktok.com/h265"))
                .put(rate("h264", 300, "https://v1.tiktok.com/big"))
                .put(rate("h264", 200, "https://v1.tiktok.com/small")));
        assertEquals("https://v1.tiktok.com/small", Translate.playUrl(v));
        assertNull(Translate.playUrl(new JSONObject().put("codecType", "h265_hvc1")
                .put("playAddr", "https://v1.tiktok.com/x")));
    }

    @Test
    void translatesAVideo() throws Exception {
        JSONObject m = Translate.musical(item(), 5000L, true, false);
        assertEquals(7721262244444638516L, m.getLong("musicalId"));
        assertEquals("http://www.musical.ly/ple/v/7721262244444638516.mp4", m.getString("videoUri"));
        assertEquals(308600, m.getLong("likedNum"));
        assertTrue(m.getBoolean("liked"));
        assertEquals("some.one", m.getJSONObject("author").getString("bid"));
        assertEquals("Song", m.getJSONObject("track").getJSONObject("song").getString("title"));
    }

    @Test
    void leavesOutPhotosAndLongVideos() throws Exception {
        assertNull(Translate.musical(item().put("imagePost", new JSONObject()), 0, false, false));
        JSONObject lengthy = item();
        lengthy.getJSONObject("video").put("duration", Translate.MAX_SECONDS + 1);
        assertNull(Translate.musical(lengthy, 0, false, false));
    }

    @Test
    void shortensCaptions() {
        assertEquals("a b", Translate.caption(" a \n\n b "));
        StringBuilder words = new StringBuilder();
        StringBuilder emoji = new StringBuilder("x");
        for (int i = 0; i < 100; i++) {
            words.append("word ");
            emoji.append("\ud83d\ude00");
        }
        String w = Translate.caption(words.toString());
        assertTrue(w.endsWith("word\u2026") && w.length() <= 111, w);
        String e = Translate.caption(emoji.toString());
        assertFalse(Character.isHighSurrogate(e.charAt(e.length() - 2)));
    }

    @Test
    void userNumbersAreStableAndPositive() {
        assertEquals(Translate.userId("tiktok"), Translate.userId("tiktok"));
        for (String h : new String[] {"tiktok", "a", "some.one", "\u017c"}) {
            assertTrue(Translate.userId(h) > 0);
            assertTrue(Translate.tagId(h) > 0);
        }
    }

    @Test
    void readsOneFieldOfAForm() throws Exception {
        String body = "password=a%26username%3Dx&username=Some%40mail.com&remember_me=on&";
        assertEquals("Some@mail.com", MusicallyTweak.field(body, "username"));
        assertNull(MusicallyTweak.field(body, "social"));
        assertEquals("x", MusicallyTweak.field("{\"username\":\"x\"}", "username"));
        assertEquals("some.one_1", MusicallyTweak.cleanHandle(" @Some.One_1! "));
    }

    @Test
    void readsPageData() throws Exception {
        String html = "<script id=\"__FRONTITY_CONNECT_STATE__\" type=\"application/json\">{\"source\":{\"data\":{"
                + "\"strategy\":{},\"/embed/@a\":{\"videoList\":[{\"id\":\"1\"}]}}}}</script>";
        assertEquals(1, TikTok.embed(html).getJSONArray("videoList").length());
        String page = "<script id=\"__UNIVERSAL_DATA_FOR_REHYDRATION__\">{\"a\":{\"itemStruct\":{\"id\":\"7\","
                + "\"video\":{\"x\":\"}\"}}},\"z\":1}</script>";
        assertEquals("7", TikTok.part(page, "itemStruct").getString("id"));
        assertNull(TikTok.part(page, "userInfo"));
    }

    @Test
    void ordersTheLeaderboard() throws Exception {
        JSONObject less = Translate.musical(item(), 0, false, false);
        JSONObject more = Translate.musical(item().put("stats", new JSONObject().put("diggCount", 3000000000L)), 0,
                false, false);
        JSONObject other = Translate.musical(item().put("author", new JSONObject().put("uniqueId", "b")), 0, false,
                false).put("likedNum", 400000);
        JSONArray l = new JSONArray(MusicallyTweak.leaders(new JSONArray().put(less).put(other).put(more)));
        assertEquals(2, l.length());
        assertEquals("some.one", l.getJSONObject(0).getString("bid"));
        assertEquals(Integer.MAX_VALUE, l.getJSONObject(0).getInt("musicalLikedNum"));
        assertEquals("b", l.getJSONObject(1).getString("bid"));
    }

    @Test
    void readsThePastedSession() throws Exception {
        String id = "0123456789abcdef0123456789abcdef";
        for (String p : new String[] {id, " " + id + "\n", "sessionid=" + id, "a=b; sessionid_ss=x; sessionid=" + id + "; c=d"}) {
            assertEquals(id, TikTok.session(p), p);
        }
        for (String p : new String[] {null, "", "short", "sessionid_ss=" + id, id + "\r\nX: y"}) {
            assertNull(TikTok.session(p), p);
        }
        String path = TikTok.followingPath(new TikTok.Account("a", "55", "pl"), "7", "15", true);
        assertTrue(path.contains("&cursor=15&") && path.contains("&device_id=7&") && !path.contains(" "), path);
    }

    @Test
    void findsTheNextPage() throws Exception {
        assertEquals("20", TikTok.next(new JSONObject("{\"hasMore\":true,\"cursor\":\"20\"}"), "0"));
        assertEquals("a|b", TikTok.next(new JSONObject("{\"hasMore\":1,\"cursor\":\"a|b\"}"), "0"));
        assertNull(TikTok.next(new JSONObject("{\"hasMore\":false,\"cursor\":\"20\"}"), "0"));
        assertEquals("0", TikTok.next(new JSONObject("{\"hasMore\":true}"), "0"));
    }

    @Test
    void asksForTheForYouList() throws Exception {
        String path = TikTok.forYouPath(new TikTok.Account("a", "55", "pl"), "7", false);
        assertTrue(path.startsWith("api/recommend/item_list/?") && path.contains("&from_page=fyp&")
                && path.contains("&pullType=2&") && path.contains("&X-Bogus=") && path.contains("&X-Gnarly="), path);
        assertTrue(path.contains("&odinId=55&") && path.contains("&region=PL&"), path);
        assertFalse(TikTok.followingPath(new TikTok.Account("a", "55", "pl"), "7", "0", true).contains("X-Bogus"));
    }

    @Test
    void translatesNotifications() throws Exception {
        String user = "{\"unique_id\":\"a.b\",\"nickname\":\"A\",\"avatar_thumb\":{\"url_list\":["
                + "\"https://p16.tiktokcdn.com/x.heic\",\"https://p16.tiktokcdn.com/x.jpeg\"]}}";
        String video = "{\"aweme_id\":\"7721262244444638516\"}";
        JSONObject me = new JSONObject().put("userId", 5);
        JSONObject like = Translate.notice(new JSONObject("{\"nid\":9,\"create_time\":100,\"digg\":{\"merge_count\":3,"
                + "\"from_user\":[" + user + "],\"aweme\":" + video + "}}"), me);
        assertEquals(Translate.LIKED_VIDEO, like.getInt("notifyType"));
        assertEquals(100000L, like.getLong("notifyTime"));
        assertEquals(7721262244444638516L, like.getLong("refId"));
        assertEquals("A +2", like.getJSONObject("notifyBy").getString("nickName"));
        assertEquals(Media.file("https://p16.tiktokcdn.com/x.jpeg", "jpg"), like.getJSONObject("notifyBy").getString("icon"));
        JSONObject reply = Translate.notice(new JSONObject("{\"comment\":{\"comment\":{\"text\":\"hi\",\"user\":" + user
                + "},\"reply_comment\":{},\"aweme\":" + video + "}}"), me);
        assertEquals(Translate.ALSO_COMMENTED, reply.getInt("notifyType"));
        assertEquals("hi", reply.getString("message"));
        assertEquals(Translate.FOLLOWED, Translate.notice(new JSONObject("{\"follow\":{\"from_user\":" + user + "}}"), me)
                .getInt("notifyType"));
        assertNull(Translate.notice(new JSONObject("{\"template_notice\":{}}"), me));
        assertNull(Translate.notice(new JSONObject("{\"follow\":{}}"), me));
    }
}
