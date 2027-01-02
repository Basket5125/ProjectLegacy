package net.ple.tweaks.vine;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** diVine's videos and people in the words of Vine's API. */
final class Shape {
    /** Plain HTTP: the app takes only Vine's own certificates, and its pictures and videos need none. */
    static final String FILES = "http://" + VineTweak.HOST + "/ple/";
    private static final String MEDIA = "https://media.divine.video/";
    private static final Pattern TAG = Pattern.compile("#([\\p{L}\\p{N}_]+)");
    /** People named in a text: an id, often with nothing between it and the next one. */
    private static final Pattern MENTION = Pattern.compile("(?:\\bw/?\\s*)?nostr:n(?:pub|profile)1[a-z0-9]+?(?=s?nostr:|[^a-z0-9]|$)");

    private final Ids ids;
    private final Me me;

    Shape(Ids ids, Me me) {
        this.ids = ids;
        this.me = me;
    }

    /** The number of a post: the one it had on Vine if it comes from there. */
    long post(JSONObject v) {
        long n = Ids.decode(v.optString("d_tag"));
        return n > 1000000000000L ? n : ids.of(v.optString("id"));
    }

    JSONObject video(JSONObject v) throws JSONException {
        String id = v.optString("id");
        String text = text(v.optString("title"));
        boolean liked = me.has("likes", id);
        boolean revined = me.has("revines", id);
        long post = post(v);
        String code = Ids.encode(post);
        String name = name(v.optString("author_name"));
        String avatar = picture(v.optString("author_avatar"));
        String url = file(v.optString("video_url"), "video/", ".mp4");
        String link = "https://vine.co/v/" + code;
        String picture = file(v.optString("thumbnail"), "image/", ".jpg");
        String tube = Ids.youTube(id);
        if (tube != null) {
            picture = FILES + "frame/" + tube + ".jpg";
            url = FILES + "short/" + tube + ".mp4";
            link = Shorts.LINK + tube;
        }
        return new JSONObject().put("postId", post).put("postIdStr", String.valueOf(post))
                .put("userId", ids.of(v.optString("pubkey"))).put("username", name).put("avatarUrl", avatar)
                .put("description", text).put("entities", tags(text)).put("tags", new JSONArray())
                .put("created", date(v.optLong("published_at", v.optLong("created_at"))))
                .put("videoUrl", url).put("videoLowURL", url)
                .put("thumbnailUrl", picture)
                .put("shareUrl", link).put("permalinkUrl", link)
                .put("liked", liked ? 1 : 0).put("myRepostId", revined ? post : 0)
                .put("verified", 0).put("private", 0).put("promoted", 0).put("postVerified", 0)
                .put("explicitContent", 0).put("location", "")
                .put("loops", new JSONObject().put("count", decimal(number(v, "loops", "loops")))
                        .put("velocity", decimal(0)).put("onFire", 0))
                .put("likes", likes(number(v, "likes", "embedded_likes", "reactions") + (liked ? 1 : 0)))
                .put("comments", counted(number(v, "comments", "embedded_comments", "comments")))
                .put("reposts", counted(number(v, "reposts", "embedded_reposts", "reposts") + (revined ? 1 : 0)));
    }

    /** The app reads the number of loops only from a number with a decimal point, and cuts the rest off. */
    private static double decimal(long n) {
        return n + 0.5;
    }

    /** Vine's count from the tags of a saved video, or the first of diVine's fields that has one. */
    private static long number(JSONObject v, String tag, String... fields) {
        long n = 0;
        JSONArray tags = v.optJSONArray("tags");
        for (int i = 0; tags != null && i < tags.length(); i++) {
            JSONArray t = tags.optJSONArray(i);
            if (t != null && tag.equals(t.optString(0))) {
                n = Math.max(n, t.optLong(1));
            }
        }
        for (String f : fields) {
            n = Math.max(n, v.optLong(f));
        }
        return n;
    }

    private static JSONObject counted(long n) throws JSONException {
        return new JSONObject().put("count", n).put("records", new JSONArray()).put("size", 0).put("nextPage", 0)
                .put("previousPage", 0).put("anchor", 0);
    }

    /** The app shows the number of likes only next to a like with a name. It shows the name itself up to 4 likes. */
    private static JSONObject likes(long n) throws JSONException {
        JSONObject likes = counted(n);
        if (n > 4) {
            likes.getJSONArray("records").put(new JSONObject().put("likeId", 1).put("userId", 1).put("username", "Vine"));
        }
        return likes;
    }

    static String text(String title) {
        String text = MENTION.matcher(title).replaceAll(" ").replaceAll("\\s+", " ").trim();
        // The app moves the end of a tag past an emoji only when something follows the tag.
        return text.length() == text.codePointCount(0, text.length()) ? text : text + " ";
    }

    private static JSONArray tags(String text) throws JSONException {
        JSONArray out = new JSONArray();
        Matcher m = TAG.matcher(text);
        while (m.find()) {
            // The app counts characters, not the halves of an emoji.
            int start = text.codePointCount(0, m.start());
            int end = text.codePointCount(0, m.end());
            out.put(new JSONObject().put("type", "tag").put("title", m.group(1))
                    .put("link", "vine://tag/" + Divine.encode(m.group(1))).put("id", 1)
                    .put("range", new JSONArray().put(start).put(end)));
        }
        return out;
    }

    JSONObject person(String pubkey, JSONObject u) throws JSONException {
        JSONObject p = u == null ? new JSONObject() : u.optJSONObject("profile") != null ? u.optJSONObject("profile") : u;
        JSONObject social = sub(u, "social");
        JSONObject stats = sub(u, "stats");
        JSONObject engagement = sub(u, "engagement");
        long id = ids.of(pubkey);
        String about = text(p.optString("about"));
        return new JSONObject().put("userId", id).put("userIdStr", String.valueOf(id))
                .put("username", name(p.optString("display_name").length() > 0 ? p.optString("display_name")
                        : p.optString("name")))
                .put("avatarUrl", picture(p.optString("picture"))).put("description", about).put("location", "")
                .put("verified", 0).put("private", 0).put("blocked", 0).put("blocking", 0).put("explicitContent", 0)
                .put("following", me.follows().contains(pubkey) ? 1 : 0)
                .put("followerCount", social.optLong("follower_count", p.optLong("follower_count")))
                .put("followingCount", social.optLong("following_count"))
                .put("postCount", stats.optLong("video_count", p.optLong("video_count")))
                .put("authoredPostCount", stats.optLong("video_count", p.optLong("video_count")))
                .put("likeCount", 0).put("loopCount", engagement.optLong("archived_loops"))
                .put("profileBackground", "0x00bf8f");
    }

    JSONObject self() throws JSONException {
        return new JSONObject().put("userId", Me.ID).put("userIdStr", String.valueOf(Me.ID))
                .put("username", me.name()).put("avatarUrl", "").put("description", me.get("description", ""))
                .put("location", me.get("location", "")).put("email", "vine@ple.invalid").put("phoneNumber", "")
                .put("verified", 0).put("private", 0).put("blocked", 0).put("blocking", 0).put("explicitContent", 0)
                .put("following", 0).put("followerCount", 0).put("followingCount", me.follows().size())
                .put("postCount", me.posts("revines").size()).put("authoredPostCount", 0)
                .put("likeCount", me.posts("likes").size()).put("includePromoted", 0).put("verifiedEmail", 1)
                .put("verifiedPhoneNumber", 0).put("twitterConnected", 0).put("repostsEnabled", 1)
                .put("edition", "us").put("profileBackground", me.get("profileBackground", "0x00bf8f"));
    }

    JSONObject comment(JSONObject c, JSONObject person) throws JSONException {
        JSONObject u = person(c.optString("pubkey"), person);
        String text = text(c.optString("content"));
        return new JSONObject().put("commentId", ids.of(c.optString("id"))).put("comment", text)
                .put("created", date(c.optLong("created_at"))).put("userId", u.optLong("userId"))
                .put("username", u.optString("username")).put("avatarUrl", u.optString("avatarUrl"))
                .put("location", "").put("verified", false).put("entities", tags(text)).put("user", u);
    }

    private static JSONObject sub(JSONObject o, String key) {
        JSONObject s = o == null ? null : o.optJSONObject(key);
        return s == null ? new JSONObject() : s;
    }

    private static String name(String s) {
        String t = s == null || "null".equals(s) ? "" : s.trim();
        return t.length() == 0 ? "Someone on Vine" : t;
    }

    static String date(long seconds) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(seconds * 1000)) + ".000000";
    }

    /** A file of diVine by way of PLE, which the old phone can reach without modern HTTPS. */
    private static String file(String url, String kind, String ending) {
        if (!url.startsWith(MEDIA)) {
            return picture(url);
        }
        String name = url.substring(MEDIA.length());
        int dot = name.indexOf('.');
        String hash = dot < 0 ? name : name.substring(0, dot);
        boolean plain = "image/".equals(kind) != name.endsWith(".jpg"); // not where file() will look
        return Ids.isHex(hash) && !plain ? FILES + kind + hash + ending : picture(url);
    }

    static String picture(String url) {
        if (url == null || !url.startsWith("https://")) {
            return "";
        }
        StringBuilder s = new StringBuilder(FILES + "picture/");
        for (byte b : utf8(url)) {
            s.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        return s.append(".jpg").toString();
    }

    /** The address that {@link #picture} hid in a name, or null. */
    static String pictureUrl(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int high = Character.digit(hex.charAt(2 * i), 16);
            int low = Character.digit(hex.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0) {
                return null;
            }
            b[i] = (byte) (high << 4 | low);
        }
        try {
            String url = new String(b, "UTF-8");
            return url.startsWith("https://") ? url : null;
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static JSONObject page(List<JSONObject> records, int page, int size, boolean more) throws JSONException {
        JSONArray a = new JSONArray();
        for (JSONObject r : records) {
            a.put(r);
        }
        return new JSONObject().put("records", a).put("count", (page - 1) * size + records.size() + (more ? size : 0))
                .put("size", size).put("nextPage", more ? page + 1 : 0).put("previousPage", page - 1)
                .put("anchor", 0);
    }

    List<JSONObject> videos(List<JSONObject> in) throws JSONException {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject v : in) {
            out.add(video(v));
        }
        return out;
    }
}
