package net.ple.tweaks.musically;

import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Turns TikTok's website JSON into the objects of the musical.ly 1.1.2 API. */
final class Translate {
    // Row kinds of the app's messages page.
    static final int FOLLOWED = 1;
    static final int LIKED_VIDEO = 2;
    static final int LIKED_COMMENT = 8;
    static final int ALSO_COMMENTED = 9;
    static final int COMMENTED = 10;

    /** The app downloads a whole video before it plays, so long ones are left out. */
    static final int MAX_SECONDS = 90;
    private static final int MAX_CAPTION = 110;

    private Translate() {
    }

    static JSONObject ok(Object result) throws JSONException {
        return new JSONObject().put("success", true).put("result", result == null ? JSONObject.NULL : result);
    }

    static JSONObject fail(String title, String message) throws JSONException {
        return new JSONObject().put("success", false).put("errorCode", "ple").put("errorTitle", title)
                .put("errorMsg", message);
    }

    static JSONObject page(JSONArray content, int number, int size, boolean more) throws JSONException {
        int pages = more ? number + 1 : number;
        return new JSONObject().put("content", content).put("number", number).put("size", size)
                .put("totalPages", pages).put("total", more ? (long) pages * size : content.length());
    }

    /**
     * The app knows users by number and by name, and some TikTok answers carry only the name. The number is
     * therefore always derived from the name (63 bits of FNV-1a), never TikTok's own.
     */
    static long userId(String handle) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < handle.length(); i++) {
            h = (h ^ handle.charAt(i)) * 0x100000001b3L;
        }
        h &= Long.MAX_VALUE;
        return h == 0 ? 1 : h;
    }

    static int tagId(String tag) {
        return (int) (userId(tag) & 0x3fffffff) + 1;
    }

    static int clamp(long n) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, n));
    }

    /** A user from {@code {id, uniqueId, nickname, avatar...}} and optional counters. */
    static JSONObject user(JSONObject u, JSONObject stats, boolean followed) throws JSONException {
        String handle = u.optString("uniqueId");
        String icon = first(u, "avatarMedium", "avatarThumb", "avatarThumbUrl");
        JSONObject o = new JSONObject().put("userId", userId(handle)).put("bid", handle).put("handle", handle)
                .put("nickName", u.optString("nickname", handle)).put("icon", Media.file(icon, "jpg"))
                .put("userDesc", u.optString("signature")).put("introduction", u.optString("signature"))
                .put("verified", u.optBoolean("verified")).put("followed", followed).put("following", false);
        if (stats != null) {
            o.put("fansNum", clamp(stats.optLong("followerCount"))).put("followNum", stats.optInt("followingCount"))
                    .put("likesNum", clamp(stats.optLong("heartCount"))).put("musicalNum", stats.optInt("videoCount"));
        }
        return o;
    }

    /** A video of the explore list or a video page; null when the old app cannot show it. */
    static JSONObject musical(JSONObject item, long indexTime, boolean liked, boolean followed) throws JSONException {
        JSONObject video = item.optJSONObject("video");
        JSONObject author = item.optJSONObject("author");
        if (video == null || author == null || item.has("imagePost") || playUrl(video) == null
                || video.optInt("duration") > MAX_SECONDS) {
            return null;
        }
        JSONObject stats = item.optJSONObject("stats");
        JSONObject o = base(item.optString("id"), item.optString("desc"), first(video, "cover", "originCover"),
                video.optInt("width"), video.optInt("height"), indexTime, liked);
        o.put("author", user(author, item.optJSONObject("authorStats"), followed));
        if (stats != null) {
            o.put("likedNum", stats.optLong("diggCount")).put("commentNum", stats.optLong("commentCount"))
                    .put("readNum", stats.optLong("playCount"));
        }
        JSONObject music = item.optJSONObject("music");
        o.put("track", track(music == null ? new JSONObject() : music));
        return o;
    }

    /** A video of an embed page: it has no counters, no sound and only the author's name. */
    static JSONObject embedded(JSONObject v, JSONObject author, long indexTime, boolean liked, boolean followed)
            throws JSONException {
        if (v.optString("playAddr").length() == 0 || v.optBoolean("privateItem")) {
            return null;
        }
        JSONObject a = author != null ? author : new JSONObject().put("uniqueId", v.optString("authorUniqueId"));
        JSONObject o = base(v.optString("id"), v.optString("desc"), first(v, "coverUrl", "originCoverUrl"),
                v.optInt("width"), v.optInt("height"), indexTime, liked);
        return o.put("author", user(a, null, followed)).put("readNum", v.optLong("playCount"))
                .put("track", track(new JSONObject()));
    }

    /** The app prints the caption over the video, and musical.ly captions were short. */
    static String caption(String s) {
        String t = s.replaceAll("\\s+", " ").trim();
        if (t.length() <= MAX_CAPTION) {
            return t;
        }
        int cut = t.lastIndexOf(' ', MAX_CAPTION);
        if (cut < MAX_CAPTION / 2) {
            cut = Character.isHighSurrogate(t.charAt(MAX_CAPTION - 1)) ? MAX_CAPTION - 1 : MAX_CAPTION;
        }
        return t.substring(0, cut) + "\u2026";
    }

    private static JSONObject base(String id, String caption, String cover, int width, int height, long indexTime,
            boolean liked) throws JSONException {
        return new JSONObject().put("musicalId", Long.parseLong(id)).put("bid", id).put("caption", caption(caption))
                .put("thumbnailUri", Media.file(cover, "jpg")).put("videoUri", Media.video(id))
                .put("width", width).put("height", height).put("clientCreateTime", indexTime)
                .put("indexTime", indexTime).put("liked", liked).put("likedNum", 0).put("commentNum", 0)
                .put("status", 1).put("ost", false).put("duet", false).put("musicalSource", "MLServer")
                .put("startTime", 0).put("videoSource", 1);
    }

    static JSONObject track(JSONObject m) throws JSONException {
        String id = m.optString("id", "0");
        String title = m.optString("title", "original sound");
        String cover = Media.file(first(m, "coverMedium", "coverThumb"), "jpg");
        return new JSONObject().put("trackId", id.length() == 0 ? 0 : Long.parseLong(id)).put("foreignId", id)
                .put("source", "mu").put("previewUri", Media.file(m.optString("playUrl"), "m4a"))
                .put("song", new JSONObject().put("songId", 0).put("title", title))
                .put("author", new JSONObject().put("artistId", 0).put("name", m.optString("authorName")))
                .put("album", new JSONObject().put("albumId", 0).put("title", title).put("thumbnailUri", cover));
    }

    static JSONObject tag(String name) throws JSONException {
        return new JSONObject().put("tagId", tagId(name)).put("tag", name).put("displayName", "#" + name)
                .put("desc", "").put("musicalNum", 0).put("followedNum", 0).put("followed", false)
                .put("promoteType", 0);
    }

    static JSONObject comment(JSONObject c, String videoId) throws JSONException {
        JSONObject u = c.optJSONObject("user");
        JSONObject author = new JSONObject();
        if (u != null) {
            JSONObject thumb = u.optJSONObject("avatar_thumb");
            JSONArray urls = thumb == null ? null : thumb.optJSONArray("url_list");
            author.put("uniqueId", u.optString("unique_id")).put("nickname", u.optString("nickname"))
                    .put("avatarThumb", urls == null ? "" : urls.optString(0));
        }
        long time = c.optLong("create_time") * 1000L;
        return new JSONObject().put("commentId", Long.parseLong(c.getString("cid"))).put("bid", c.getString("cid"))
                .put("commentText", c.optString("text")).put("commentType", 1).put("commentBy", user(author, null, false))
                .put("insertTime", time).put("likedNum", c.optLong("digg_count")).put("liked", false)
                .put("owned", false).put("status", 1).put("targetId", Long.parseLong(videoId))
                .put("targetKey", videoId).put("targetType", 1);
    }

    /**
     * A TikTok notification as a row of the app's messages page, or null for kinds the app has no row for. The app
     * writes the sentence itself from {@code notifyType}.
     */
    static JSONObject notice(JSONObject n, JSONObject me) throws JSONException {
        JSONObject digg = n.optJSONObject("digg");
        JSONObject comment = n.optJSONObject("comment");
        JSONObject follow = n.optJSONObject("follow");
        JSONObject from = null;
        JSONObject video = null;
        String text = "";
        int type;
        int others = 0;
        if (digg != null) {
            JSONObject liked = digg.optJSONObject("comment");
            type = liked != null ? LIKED_COMMENT : LIKED_VIDEO;
            text = liked != null ? liked.optString("text") : "";
            JSONArray who = digg.optJSONArray("from_user");
            from = who == null ? null : who.optJSONObject(0);
            video = digg.optJSONObject("aweme");
            others = digg.optInt("merge_count") - 1;
        } else if (comment != null) {
            JSONObject c = comment.optJSONObject("comment");
            type = comment.optJSONObject("reply_comment") != null ? ALSO_COMMENTED : COMMENTED;
            text = c == null ? comment.optString("content") : c.optString("text");
            from = c == null ? null : c.optJSONObject("user");
            video = comment.optJSONObject("aweme");
        } else if (follow != null) {
            type = FOLLOWED;
            from = follow.optJSONObject("from_user");
        } else {
            return null;
        }
        String handle = from == null ? "" : from.optString("unique_id");
        if (handle.length() == 0) {
            return null;
        }
        String name = first(from, "nickname", "unique_id");
        JSONObject o = new JSONObject().put("notifyId", n.optLong("nid")).put("notifyType", type)
                .put("notifyTime", n.optLong("create_time") * 1000L).put("message", caption(text))
                .put("subject", "").put("url", "").put("checked", n.optBoolean("has_read"))
                .put("notifyBy", new JSONObject().put("userId", userId(handle)).put("bid", handle).put("handle", handle)
                        .put("nickName", others > 0 ? name + " +" + others : name)
                        .put("icon", Media.file(picture(from.optJSONObject("avatar_thumb")), "jpg")))
                .put("notifyTo", me);
        String id = video == null ? "" : video.optString("aweme_id");
        JSONObject file = video == null ? null : video.optJSONObject("video");
        return o.put("refId", id.matches("[0-9]{1,18}|[1-8][0-9]{18}") ? Long.parseLong(id) : 0L).put("refBid", id)
                .put("refImgPath", file == null ? "" : Media.file(picture(file.optJSONObject("cover")), "jpg"));
    }

    /** A picture link out of {@code {url_list}}; old phones cannot open HEIC. */
    private static String picture(JSONObject image) {
        JSONArray l = image == null ? null : image.optJSONArray("url_list");
        String any = "";
        for (int i = 0; l != null && i < l.length(); i++) {
            String u = l.optString(i);
            if (u.contains(".jpeg") || u.contains(".jpg")) {
                return u;
            }
            if (any.length() == 0 && !u.contains(".heic")) {
                any = u;
            }
        }
        return any;
    }

    /** The smallest H.264 file: phones of 2013 have no H.265 decoder. Null when there is none. */
    static String playUrl(JSONObject video) {
        String best = null;
        long bestSize = Long.MAX_VALUE;
        JSONArray rates = video.optJSONArray("bitrateInfo");
        List<JSONObject> all = TikTok.objects(rates == null ? new JSONArray() : rates);
        for (JSONObject r : all) {
            JSONObject p = r.optJSONObject("PlayAddr");
            JSONArray urls = p == null ? null : p.optJSONArray("UrlList");
            if (urls != null && urls.length() > 0 && r.optString("CodecType").startsWith("h264")
                    && p.optLong("DataSize", Long.MAX_VALUE - 1) < bestSize && Media.allowed(urls.optString(0))) {
                best = urls.optString(0);
                bestSize = p.optLong("DataSize", Long.MAX_VALUE - 1);
            }
        }
        if (best == null && video.optString("codecType", "h264").startsWith("h264")
                && Media.allowed(video.optString("playAddr"))) {
            best = video.optString("playAddr");
        }
        return best;
    }

    static String first(JSONObject o, String... keys) {
        for (String k : keys) {
            String s = o.optString(k);
            if (s.length() > 0) {
                return s;
            }
        }
        return "";
    }
}
