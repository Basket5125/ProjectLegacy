package net.ple.tweaks.instagram;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Cuts posts down to the fields the parsers of 6.11 and 7.5 read. Today's posts carry many times more, and an old
 * phone spends its time and memory on reading and throwing that away.
 */
final class Slim {
    private static final int COMMENTS = 6;
    private static final int LARGEST = 1080;
    private static final Set<String> POST = set("id", "pk", "media_type", "taken_at", "original_width", "original_height",
            "has_audio", "has_liked", "has_more_comments", "like_count", "comment_count", "caption_is_edited",
            "photo_of_you", "lat", "lng", "location", "next_max_id", "organic_tracking_token", "last_comment_at",
            "last_seen_at", "algorithm", "explore_context", "impression_token", "collapse_comments", "recipients",
            Posts.PREVIEW);
    private static final Set<String> USER = set("id", "pk", "username", "full_name", "profile_pic_url", "is_private",
            "is_verified", "is_staff", "is_favorite", "is_unpublished", "friendship_status", "extra_display_name",
            "has_chaining", "biography", "external_url", "follower_count", "following_count", "media_count",
            "usertags_count", "geo_media_count");
    private static final Set<String> COMMENT = set("pk", "id", "text", "type", "created_at", "media_id");
    private static final Set<String> VIDEO = set("type", "url", "width", "height", "id");

    private Slim() {
    }

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    static JSONObject post(JSONObject in) throws JSONException {
        JSONObject out = pick(in, POST);
        if (in.optJSONObject("user") != null) {
            out.put("user", user(in.getJSONObject("user")));
        }
        if (in.optJSONObject("caption") != null) {
            out.put("caption", comment(in.getJSONObject("caption")));
        }
        out.put("image_versions2", new JSONObject().put("candidates",
                pictures(in.getJSONObject("image_versions2").getJSONArray("candidates"))));
        JSONArray videos = in.optJSONArray("video_versions");
        if (videos != null) {
            JSONArray v = new JSONArray();
            for (int i = 0; i < videos.length(); i++) {
                if (videos.optJSONObject(i) != null) {
                    v.put(pick(videos.getJSONObject(i), VIDEO));
                }
            }
            out.put("video_versions", v);
        }
        JSONArray comments = new JSONArray();
        JSONArray from = in.optJSONArray("comments");
        for (int i = 0; from != null && i < from.length() && comments.length() < COMMENTS; i++) {
            if (from.optJSONObject(i) != null) {
                comments.put(comment(from.getJSONObject(i)));
            }
        }
        out.put("comments", comments);
        JSONArray likers = in.optJSONArray("likers");
        if (likers != null) {
            JSONArray l = new JSONArray();
            for (int i = 0; i < likers.length(); i++) {
                if (likers.optJSONObject(i) != null) {
                    l.put(user(likers.getJSONObject(i)));
                }
            }
            out.put("likers", l);
        }
        JSONObject tags = in.optJSONObject("usertags");
        JSONArray tagged = tags == null ? null : tags.optJSONArray("in");
        if (tagged != null) {
            JSONArray t = new JSONArray();
            for (int i = 0; i < tagged.length(); i++) {
                JSONObject one = tagged.optJSONObject(i);
                if (one != null && one.optJSONObject("user") != null && one.optJSONArray("position") != null) {
                    t.put(new JSONObject().put("user", user(one.getJSONObject("user")))
                            .put("position", one.getJSONArray("position")));
                }
            }
            out.put("usertags", new JSONObject().put("in", t));
        }
        return out;
    }

    private static JSONObject user(JSONObject u) throws JSONException {
        return pick(Translate.user(u), USER);
    }

    private static JSONObject comment(JSONObject c) throws JSONException {
        JSONObject out = pick(c, COMMENT);
        if (c.optJSONObject("user") != null) {
            out.put("user", user(c.getJSONObject("user")));
        }
        return out;
    }

    /** The picture in up to four sizes. The list also has square cuts of it, which would show in the wrong shape. */
    static JSONArray pictures(JSONArray in) throws JSONException {
        JSONArray out = new JSONArray();
        JSONObject first = in.optJSONObject(0);
        double shape = first == null || first.optInt("height") <= 0 ? 0
                : (double) first.optInt("width") / first.optInt("height");
        int last = Integer.MAX_VALUE;
        for (int i = 0; i < in.length() && out.length() < 4; i++) {
            JSONObject c = in.optJSONObject(i);
            if (c == null || c.isNull("url")) {
                continue;
            }
            int w = c.optInt("width");
            int h = c.optInt("height");
            boolean fits = shape == 0 || h > 0 && Math.abs((double) w / h - shape) < shape * 0.05;
            if (fits && w <= LARGEST && w < last * 0.8) {
                out.put(pick(c, VIDEO));
                last = w;
            }
        }
        return out.length() == 0 ? in : out;
    }

    private static JSONObject pick(JSONObject from, Set<String> names) throws JSONException {
        JSONObject out = new JSONObject();
        for (String n : names) {
            if (from.has(n) && !from.isNull(n)) {
                out.put(n, from.get(n));
            }
        }
        return out;
    }
}
