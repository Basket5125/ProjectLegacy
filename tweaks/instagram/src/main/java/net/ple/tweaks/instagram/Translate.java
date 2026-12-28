package net.ple.tweaks.instagram;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Turns today's answers into the shapes Instagram 6.11.1 parses. That app already reads {@code image_versions2}
 * and {@code video_versions}, so a media item mostly passes as it is; what it cannot take is a {@code media_type}
 * other than 1 (photo) or 2 (video): its enum lookup returns null and the feed crashes. Carousels become their first
 * item, ads and other non-media units are dropped, and feeds arrive as a plain {@code items} list.
 */
final class Translate {
    /** Shown when a call fails in a way the old app has no screen for. */
    static final String SAFE_EMPTY = "{\"status\":\"ok\",\"items\":[],\"num_results\":0,\"more_available\":false,"
            + "\"users\":[],\"comments\":[],\"comment_count\":0,\"results\":[],\"stories\":[],"
            + "\"shares\":[],\"new_stories\":[],\"old_stories\":[],\"recipients\":[]}";

    private Translate() {
    }

    /** A media item the old app can show, or null to leave it out. */
    static JSONObject media(JSONObject m, boolean videosAsPhotos) throws JSONException {
        if (m == null || m.has("ad_id") || m.has("dr_ad_type") || m.optBoolean("is_paid_partnership_ad", false)) {
            return null;
        }
        int type = m.optInt("media_type", 0);
        if (type == 8) {
            JSONArray children = m.optJSONArray("carousel_media");
            JSONObject first = children != null && children.length() > 0 ? children.optJSONObject(0) : null;
            if (first == null) {
                return null;
            }
            type = first.optInt("media_type", 1);
            m.put("media_type", type);
            copy(first, m, "image_versions2");
            copy(first, m, "video_versions");
            copy(first, m, "original_width");
            copy(first, m, "original_height");
            m.remove("carousel_media");
            m.remove("carousel_media_count");
        }
        if (type == 2 && (videosAsPhotos || m.optJSONArray("video_versions") == null)) {
            m.remove("video_versions");
            m.put("media_type", 1);
            type = 1;
        }
        if (type != 1 && type != 2) {
            return null;
        }
        JSONObject iv = m.optJSONObject("image_versions2");
        if (iv == null || iv.optJSONArray("candidates") == null || iv.optJSONArray("candidates").length() == 0) {
            return null;
        }
        if (m.optJSONArray("comments") == null) {
            JSONArray preview = m.optJSONArray("preview_comments");
            m.put("comments", preview != null ? preview : new JSONArray());
        }
        m.remove("preview_comments");
        // 7.x crashes when one of these is missing: hidden like counts, posts made from a message's preview.
        for (String k : new String[] {"like_count", "comment_count", "taken_at"}) {
            if (m.isNull(k)) {
                m.put(k, 0);
            }
        }
        for (String k : new String[] {"has_liked", "photo_of_you", "caption_is_edited"}) {
            if (m.isNull(k)) {
                m.put(k, false);
            }
        }
        if (!m.has("has_more_comments")) {
            m.put("has_more_comments", m.optInt("comment_count", 0) > m.getJSONArray("comments").length());
        }
        if (m.isNull("caption")) {
            m.remove("caption");
        }
        return Slim.post(m);
    }

    /**
     * A feed answer (timeline, user, tag, liked, location): {@code items} or {@code feed_items[].media_or_ad};
     * entries wrapped as {@code {"media":{...}}} are unwrapped. Paging fields pass through.
     */
    static String feed(String text, boolean videosAsPhotos) throws JSONException {
        return items(text, videosAsPhotos).toString();
    }

    static JSONObject items(String text, boolean videosAsPhotos) throws JSONException {
        return items(text, videosAsPhotos, true);
    }

    /** With {@code suggested} off, posts from accounts the user does not follow ({@code explore_story}) are left out. */
    private static JSONObject items(String text, boolean videosAsPhotos, boolean suggested) throws JSONException {
        JSONObject in = new JSONObject(text);
        JSONArray out = new JSONArray();
        JSONArray src = in.optJSONArray("items");
        if (src == null) {
            src = in.optJSONArray("feed_items");
        }
        Set<String> seen = new HashSet<String>();
        if (src != null) {
            for (int i = 0; i < src.length(); i++) {
                JSONObject e = src.optJSONObject(i);
                if (e == null) {
                    continue;
                }
                JSONObject story = e.optJSONObject("explore_story");
                if (story != null) {
                    if (!suggested || story.has("ad_id")) {
                        continue;
                    }
                    e = story;
                }
                if (e.has("media_or_ad")) {
                    e = e.optJSONObject("media_or_ad");
                } else if (!e.has("image_versions2") && !e.has("carousel_media") && e.has("media")) {
                    e = e.optJSONObject("media");
                }
                add(out, seen, e, videosAsPhotos);
            }
        }
        return page(in, out);
    }

    /** Kinds of entries in a home feed page, for the log. */
    static String entries(String text) {
        StringBuilder b = new StringBuilder();
        try {
            JSONArray a = new JSONObject(text).optJSONArray("feed_items");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject e = a.optJSONObject(i);
                JSONObject story = e == null ? null : e.optJSONObject("explore_story");
                e = story == null ? e : story;
                JSONObject m = e == null ? null : e.optJSONObject("media_or_ad");
                m = m == null && story != null ? story.optJSONObject("media") : m;
                b.append(i == 0 ? "" : ",").append(story == null ? "" : "suggested ").append(m != null ? m.has("ad_id") || m.has("dr_ad_type") ? "ad"
                        : "post" + m.optInt("media_type") : e == null || e.names() == null ? "?" : e.names().optString(0));
            }
        } catch (JSONException e) {
            return "?";
        }
        return "[" + b + "]";
    }

    /** The home feed, with the switch that makes 7.x show the Direct of 2015 instead of the older one. */
    static JSONObject timeline(String text, boolean videosAsPhotos, boolean suggested) throws JSONException {
        return items(text, videosAsPhotos, suggested).put("is_direct_v2_enabled", true);
    }

    /**
     * Sectioned answers (explore, tag sections): every {@code media} object anywhere in the tree, in order.
     * {@code pageKey} names a second paging field the server wants back (e.g. {@code next_page}); it travels
     * inside {@code next_max_id} as {@code <max_id>~<page>} because the old app only returns max_id.
     */
    static JSONObject collect(String text, boolean videosAsPhotos, String pageKey) throws JSONException {
        JSONObject in = new JSONObject(text);
        JSONArray out = new JSONArray();
        walk(in, out, new HashSet<String>(), videosAsPhotos, 0);
        JSONObject res = page(in, out);
        if (pageKey != null && in.has(pageKey) && res.has("next_max_id")) {
            res.put("next_max_id", res.getString("next_max_id") + "~" + in.get(pageKey));
        }
        return res;
    }

    /** Splits {@code <max_id>~<page>}; returns {max_id, page or null}. */
    static String[] splitMaxId(String maxId) {
        if (maxId == null) {
            return new String[] {null, null};
        }
        int t = maxId.lastIndexOf('~');
        return t < 0 ? new String[] {maxId, null} : new String[] {maxId.substring(0, t), maxId.substring(t + 1)};
    }

    /** {@code media/{id}/info/}: {@code items} list, unknown types dropped. */
    static String mediaInfo(String text, boolean videosAsPhotos) throws JSONException {
        return feed(text, videosAsPhotos);
    }

    /**
     * A login answer: success keeps only {@code logged_in_user}; failures get a message the old app shows as it is.
     * {@code checkpoint_url} is dropped: the old app would open it in a web view that today's challenge pages do
     * not work in.
     */
    static String login(String text, int status) {
        JSONObject in;
        try {
            in = new JSONObject(text);
        } catch (JSONException e) {
            return fail("Instagram answered the sign-in with an unexpected page (HTTP " + status + "). Try again later.");
        }
        try {
            if ("ok".equals(in.optString("status")) && in.optJSONObject("logged_in_user") != null) {
                JSONObject out = new JSONObject();
                out.put("status", "ok");
                out.put("logged_in_user", user(in.getJSONObject("logged_in_user")));
                return out.toString();
            }
        } catch (JSONException e) {
            return fail("Unreadable sign-in answer.");
        }
        String type = in.optString("error_type", "");
        String msg = in.optString("message", "");
        if (type.equals("needs_upgrade")) {
            // Since 2025 accounts/login/ answers this for every app version: today's app signs in through a
            // Bloks screen flow instead. The session cookie is the way in.
            return fail("Instagram no longer accepts password sign-in from this old app. In PLE, open the "
                    + "Instagram Revival tweak settings and paste your session cookie (session_cookie), then sign in "
                    + "here with your user name and any password.");
        }
        if (in.optBoolean("two_factor_required", false) || type.startsWith("two_factor")) {
            return fail("This account uses two-factor authentication, which this old app cannot do. "
                    + "Paste your session cookie in the PLE tweak settings (session_cookie) and sign in again.");
        }
        if (type.contains("checkpoint") || type.contains("challenge") || msg.contains("challenge_required")
                || msg.contains("checkpoint_required") || in.has("challenge")) {
            return fail("Instagram wants to confirm it's you (challenge). Open instagram.com in a browser or "
                    + "today's app, approve the sign-in, then try again - or paste your session cookie in the PLE "
                    + "tweak settings (session_cookie).");
        }
        if (msg.length() == 0) {
            msg = "Sign-in failed (" + (type.length() > 0 ? type : "HTTP " + status) + ").";
        }
        return fail(msg);
    }

    /** User objects: the old parser needs {@code pk} and {@code username}; today's fields are ignored by it. */
    static JSONObject user(JSONObject u) throws JSONException {
        if (!u.has("pk") && u.has("pk_id")) {
            u.put("pk", u.get("pk_id"));
        }
        if (!u.has("id") && u.has("pk")) {
            u.put("id", String.valueOf(u.get("pk")));
        }
        return u;
    }

    static String fail(String message) {
        JSONObject o = new JSONObject();
        try {
            o.put("status", "fail");
            o.put("message", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o.toString();
    }

    /** True for answers the old app can parse (a JSON object). */
    static boolean isJsonObject(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim();
        // Only the ends: reading it all here would double the work, and every reader copes with a broken answer.
        return t.startsWith("{") && t.endsWith("}");
    }

    private static JSONObject page(JSONObject in, JSONArray items) throws JSONException {
        JSONObject res = new JSONObject();
        res.put("status", "ok");
        res.put("items", items);
        res.put("num_results", items.length());
        boolean more = in.optBoolean("more_available", false);
        Object next = in.opt("next_max_id");
        if (next != null && next != JSONObject.NULL && String.valueOf(next).length() > 0) {
            res.put("next_max_id", String.valueOf(next));
            more = more || !in.has("more_available");
        } else {
            more = false;
        }
        res.put("more_available", more);
        res.put("auto_load_more_enabled", true);
        return res;
    }

    private static void walk(Object node, JSONArray out, Set<String> seen, boolean vap, int depth)
            throws JSONException {
        if (depth > 12 || node == null) {
            return;
        }
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                walk(a.opt(i), out, seen, vap, depth + 1);
            }
            return;
        }
        if (!(node instanceof JSONObject)) {
            return;
        }
        JSONObject o = (JSONObject) node;
        Iterator<?> keys = o.keys();
        while (keys.hasNext()) {
            String k = (String) keys.next();
            Object v = o.opt(k);
            if (k.equals("media") && v instanceof JSONObject && ((JSONObject) v).has("media_type")) {
                add(out, seen, (JSONObject) v, vap);
            } else if (v instanceof JSONObject || v instanceof JSONArray) {
                walk(v, out, seen, vap, depth + 1);
            }
        }
    }

    private static void add(JSONArray out, Set<String> seen, JSONObject e, boolean vap) throws JSONException {
        JSONObject m = media(e, vap);
        if (m == null) {
            return;
        }
        String id = m.optString("id", m.optString("pk", ""));
        if (id.length() > 0 && !seen.add(id)) {
            return;
        }
        JSONObject u = m.optJSONObject("user");
        if (u != null) {
            user(u);
        }
        out.put(m);
    }

    private static void copy(JSONObject from, JSONObject to, String key) throws JSONException {
        if (from.has(key)) {
            to.put(key, from.get(key));
        } else {
            to.remove(key);
        }
    }
}
