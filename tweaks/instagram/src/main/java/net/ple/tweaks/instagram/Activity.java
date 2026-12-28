package net.ple.tweaks.instagram;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The activity tab: today's {@code news/inbox/} in the shape of 2014. The old app crashes on kinds of stories and
 * links it does not know, so each story gets one of its four row kinds, chosen by what the story carries.
 */
final class Activity {
    private static final int ONE_POST = 1;
    private static final int SEVERAL_POSTS = 2;
    private static final int FOLLOW = 3;
    private static final int PLAIN = 4;
    private static final List<String> LINKS = Arrays.asList("user", "location", "hashtag", "mention");
    /** {@code {shown text|colour|bold|target}} inside today's rich_text. */
    private static final Pattern RICH = Pattern.compile("\\{([^{}|]*)\\|[^{}]*\\}");
    private static final Pattern RICH_USER = Pattern.compile("\\|user\\?(?:[^{}|]*&)?id=([0-9]+)");

    private Activity() {
    }

    /** {@code seen} is the time of the newest story shown before; without a newer one there is no "new" bubble. */
    static JSONObject inbox(String text, double seen) throws JSONException {
        JSONObject in = new JSONObject(text);
        JSONArray fresh = stories(in.optJSONArray("new_stories"));
        JSONArray old = stories(in.optJSONArray("old_stories"));
        JSONObject out = new JSONObject().put("status", "ok").put("new_stories", fresh).put("old_stories", old)
                .put("friend_request_stories", new JSONArray()).put("megaphone_stories", new JSONArray());
        JSONObject counts = new JSONObject();
        JSONObject c = in.optJSONObject("counts");
        for (String k : new String[] {"relationships", "photos_of_you", "usertags", "comments", "likes"}) {
            counts.put(k, c == null || newest(out) <= seen ? 0 : c.optInt(k));
        }
        return out.put("counts", counts);
    }

    static double newest(JSONObject inbox) throws JSONException {
        double t = 0;
        for (String k : new String[] {"new_stories", "old_stories"}) {
            JSONArray a = inbox.getJSONArray(k);
            for (int i = 0; i < a.length(); i++) {
                t = Math.max(t, a.getJSONObject(i).getJSONObject("args").optDouble("timestamp", 0));
            }
        }
        return t;
    }

    static int count(JSONArray a) {
        return a == null ? 0 : a.length();
    }

    private static JSONArray stories(JSONArray in) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; i < count(in); i++) {
            JSONObject s = in.optJSONObject(i);
            JSONObject args = s == null ? null : s.optJSONObject("args");
            JSONObject story = args == null ? null : story(args);
            if (story != null) {
                out.put(story);
            }
        }
        return out;
    }

    /** One row, or null for a story without a text or a picture (Instagram's own announcements). */
    private static JSONObject story(JSONObject in) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray links = new JSONArray();
        String text = in.isNull("text") ? "" : in.optString("text");
        if (text.length() > 0) {
            links = links(in.optJSONArray("links"), text.length());
        } else {
            text = in.isNull("rich_text") ? "" : rich(in.optString("rich_text"), links);
        }
        String picture = in.isNull("profile_image") ? "" : in.optString("profile_image");
        if (text.length() == 0 || !picture.startsWith("http")) {
            return null;
        }
        out.put("text", text).put("links", links).put("profile_image", picture);
        out.put("timestamp", (long) in.optDouble("timestamp", 0));
        if (!in.isNull("profile_id")) {
            out.put("profile_id", in.optString("profile_id"));
        }
        JSONArray media = media(in.optJSONArray("media"));
        JSONObject follow = in.optJSONObject("inline_follow");
        JSONObject user = follow == null ? null : follow.optJSONObject("user_info");
        int type = media.length() > 1 ? SEVERAL_POSTS : media.length() == 1 ? ONE_POST : PLAIN;
        if (media.length() > 0) {
            out.put("media", media);
        } else if (user != null) {
            Translate.user(user);
            if (user.has("pk") && !user.isNull("username")) {
                type = FOLLOW;
                out.put("inline_follow", new JSONObject().put("user_info", user)
                        .put("following", follow.optBoolean("following"))
                        .put("outgoing_request", follow.optBoolean("outgoing_request")));
            }
        }
        return new JSONObject().put("type", type).put("args", out);
    }

    private static JSONArray media(JSONArray in) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; i < count(in); i++) {
            JSONObject m = in.optJSONObject(i);
            if (m != null && m.optString("image").startsWith("http") && !m.isNull("id")) {
                out.put(new JSONObject().put("id", m.optString("id")).put("image", m.getString("image")));
            }
        }
        return out;
    }

    private static JSONArray links(JSONArray in, int length) throws JSONException {
        JSONArray out = new JSONArray();
        for (int i = 0; i < count(in); i++) {
            JSONObject l = in.optJSONObject(i);
            if (l != null && LINKS.contains(l.optString("type")) && !l.isNull("id") && l.optInt("start", -1) >= 0
                    && l.optInt("start") < l.optInt("end") && l.optInt("end") <= length) {
                out.put(link(l.getString("type"), l.optString("id"), l.optInt("start"), l.optInt("end")));
            }
        }
        return out;
    }

    private static JSONObject link(String type, String id, int start, int end) throws JSONException {
        return new JSONObject().put("type", type).put("id", id).put("start", start).put("end", end);
    }

    /** The plain text of a rich_text; the people named in it are added to {@code links}. */
    private static String rich(String s, JSONArray links) throws JSONException {
        StringBuilder out = new StringBuilder();
        Matcher m = RICH.matcher(s);
        int at = 0;
        while (m.find()) {
            out.append(s, at, m.start());
            int start = out.length();
            out.append(m.group(1));
            Matcher user = RICH_USER.matcher(m.group());
            if (user.find() && out.length() > start) {
                links.put(link("user", user.group(1), start, out.length()));
            }
            at = m.end();
        }
        return out.append(s.substring(at)).toString();
    }

    /** Names of the fields in the answer, for the log: no texts, names or numbers of people. */
    static String shape(String text) {
        List<String> out = new ArrayList<String>();
        try {
            JSONObject in = new JSONObject(text);
            for (String k : new String[] {"new_stories", "old_stories"}) {
                JSONArray a = in.optJSONArray(k);
                JSONObject first = count(a) == 0 ? null : a.optJSONObject(0);
                JSONObject args = first == null ? null : first.optJSONObject("args");
                out.add(k + " " + count(a) + (args == null ? "" : " " + args.names()));
            }
        } catch (JSONException e) {
            return "unreadable";
        }
        return out.toString();
    }
}
