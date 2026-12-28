package net.ple.tweaks.instagram;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Direct messages for app versions with {@code direct_v2} (7.5 of 2015 and later): today's inbox and threads in the
 * shape of 2015. The old app crashes on kinds of messages it does not know, so shared posts and reels become its own
 * kind of shared post, and the rest a short text. Texts, hearts, posts and profiles can be sent. The other side does
 * not see that a message was read.
 */
final class Direct {
    static final String CANNOT = "PLE cannot do this here. Texts, hearts, posts and profiles can be sent.";
    private static final String BROADCAST = "direct_v2/threads/broadcast/";
    private static final Pattern POST = Pattern.compile("instagram\\.com/(?:[^/?#]+/)?(?:p|reel|reels|tv)/([A-Za-z0-9_-]{5,})");
    private static final Pattern POST_ID = Pattern.compile("[?&]id=([0-9]+)(?:_([0-9]+))?");
    private static final Pattern USER_NAME = Pattern.compile("[A-Za-z0-9._]{1,30}");
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

    private Direct() {
    }

    /** Today's address for {@code direct_v2/inbox/}, {@code direct_v2/pending_inbox/} or one thread. */
    static String target(String path, String maxId) {
        Form q = new Form();
        if (maxId != null && maxId.length() > 0) {
            q.add("cursor", maxId).add("direction", "older");
        }
        q.add("limit", "20");
        if (path.endsWith("inbox/")) {
            q.add("thread_message_limit", "5");
        }
        return path + "?" + q.encode();
    }

    /** True for changes that only concern the unread marks; they are answered here and not passed on. */
    static boolean isMark(String path) {
        return path.endsWith("/seen/") || path.endsWith("/clear_count/");
    }

    static JSONObject answer(String text, String self) throws JSONException {
        JSONObject in = new JSONObject(text);
        JSONObject viewer = in.optJSONObject("viewer");
        JSONObject out = new JSONObject().put("status", "ok");
        if (in.optJSONObject("thread") != null) {
            return out.put("thread", thread(in.getJSONObject("thread"), viewer, self));
        }
        JSONObject inbox = in.optJSONObject("inbox");
        JSONArray threads = new JSONArray();
        JSONArray from = inbox == null ? null : inbox.optJSONArray("threads");
        for (int i = 0; from != null && i < from.length(); i++) {
            JSONObject t = from.optJSONObject(i);
            JSONArray users = t == null ? null : t.optJSONArray("users");
            // The list draws the first user's picture, so a chat with nobody left in it cannot be shown.
            if (users != null && users.length() > 0) {
                threads.put(thread(t, viewer, self));
            }
        }
        JSONObject box = new JSONObject().put("threads", threads)
                .put("unseen_count", inbox == null ? 0 : inbox.optInt("unseen_count"))
                .put("more_available", inbox != null && inbox.optBoolean("has_older"));
        if (inbox != null && !inbox.isNull("oldest_cursor")) {
            box.put("next_max_id", inbox.optString("oldest_cursor"));
        }
        return out.put("inbox", box).put("pending_requests_total", in.optInt("pending_requests_total"))
                .put("pending_requests_users", new JSONArray());
    }

    private static JSONObject thread(JSONObject t, JSONObject viewer, String self) throws JSONException {
        JSONObject out = new JSONObject();
        Map<String, JSONObject> people = new HashMap<String, JSONObject>();
        for (String k : new String[] {"users", "left_users"}) {
            JSONArray users = new JSONArray();
            JSONArray from = t.optJSONArray(k);
            for (int i = 0; from != null && i < from.length(); i++) {
                JSONObject u = from.optJSONObject(i);
                if (u != null && Translate.user(u).has("pk") && !u.isNull("username")) {
                    users.put(u);
                    people.put(u.optString("pk"), u);
                }
            }
            out.put(k, users);
        }
        if (viewer != null && Translate.user(viewer).has("pk")) {
            people.put(viewer.optString("pk"), viewer);
        }
        String title = t.isNull("thread_title") ? "" : t.optString("thread_title");
        out.put("thread_id", t.optString("thread_id")).put("thread_title", title)
                .put("named", t.optBoolean("named")).put("muted", t.optBoolean("muted"))
                .put("canonical", t.optBoolean("canonical", !t.optBoolean("is_group")))
                .put("last_activity_at", t.optLong("last_activity_at"))
                .put("more_available_max", t.optBoolean("has_older")).put("more_available_min", false);
        if (!t.isNull("oldest_cursor")) {
            out.put("next_max_id", t.optString("oldest_cursor"));
        }
        if (t.optJSONObject("inviter") != null && Translate.user(t.getJSONObject("inviter")).has("pk")) {
            out.put("inviter", t.getJSONObject("inviter"));
        }
        out.put("last_seen_at", seen(t.optJSONObject("last_seen_at")));
        JSONArray items = new JSONArray();
        JSONArray from = t.optJSONArray("items");
        for (int i = 0; from != null && i < from.length(); i++) {
            JSONObject m = from.optJSONObject(i);
            if (m != null && !m.optBoolean("hide_in_thread") && m.optInt("hide_in_thread") != 1
                    && !m.isNull("item_id") && m.optLong("timestamp") > 0) {
                items.put(message(m, people, self));
            }
        }
        return out.put("items", items);
    }

    private static JSONObject seen(JSONObject in) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray names = in == null ? null : in.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            JSONObject s = in.optJSONObject(names.getString(i));
            if (s != null && s.optLong("timestamp") > 0 && !s.isNull("item_id")) {
                out.put(names.getString(i), new JSONObject().put("timestamp", s.optString("timestamp"))
                        .put("item_id", s.optString("item_id")));
            }
        }
        return out;
    }

    private static JSONObject message(JSONObject m, Map<String, JSONObject> people, String self) throws JSONException {
        String id = m.isNull("user_id") ? self : m.optString("user_id");
        JSONObject sender = people.get(id);
        if (sender == null) {
            sender = new JSONObject().put("pk", id).put("username", id.equals(self) ? "me" : "instagram_user");
        }
        JSONObject out = new JSONObject().put("item_id", m.optString("item_id")).put("user_id", id)
                .put("timestamp", m.optString("timestamp")).put("user", sender);
        if (!m.isNull("client_context")) {
            out.put("client_context", m.optString("client_context"));
        }
        String type = m.optString("item_type");
        if (type.equals("like")) {
            return out.put("item_type", "like").put("like", new JSONObject());
        }
        if (type.equals("action_log") && m.optJSONObject("action_log") != null) {
            String d = m.getJSONObject("action_log").optString("description");
            return out.put("item_type", "action_log").put("action_log", new JSONObject().put("description", d)
                    .put("bold", new JSONArray()));
        }
        if (type.equals("media") || type.equals("media_share")) {
            JSONObject media = m.optJSONObject(type);
            JSONObject shown = media == null ? null : Translate.media(media, false);
            if (shown != null && !shown.isNull("id")) {
                if (shown.optJSONObject("user") == null) {
                    shown.put("user", sender);
                } else {
                    Translate.user(shown.getJSONObject("user"));
                }
                return out.put("item_type", type).put(type, shown);
            }
        }
        JSONObject post = post(m, type);
        if (post != null) {
            return out.put("item_type", "media_share").put("media_share", post);
        }
        return out.put("item_type", "text").put("text", words(m, type));
    }

    /**
     * A shared post or reel as the app's own kind of shared post, or null. Today only a preview comes with the message:
     * a picture, the author's name and a link. That is enough to draw it; {@link Posts} gets the rest.
     */
    private static JSONObject post(JSONObject m, String type) throws JSONException {
        JSONArray list = m.optJSONArray(type);
        JSONObject x = list == null ? m.optJSONObject(type) : list.optJSONObject(0);
        if (x == null) {
            return null;
        }
        for (String k : new String[] {"clip", "media", "video"}) {
            // clip, felix_share and the like carry the whole post.
            JSONObject whole = x.optJSONObject(k);
            JSONObject shown = whole == null ? null : Translate.media(whole, false);
            if (shown != null && !shown.isNull("id") && shown.optJSONObject("user") != null) {
                Translate.user(shown.getJSONObject("user"));
                return shown;
            }
        }
        String link = x.isNull("target_url") ? "" : x.optString("target_url");
        Matcher code = POST.matcher(link);
        String picture = x.isNull("preview_url") ? "" : x.optString("preview_url");
        if (picture.length() == 0 && x.optJSONObject("preview_url_info") != null) {
            picture = x.getJSONObject("preview_url_info").optString("url");
        }
        if (!code.find() || !picture.startsWith("http")) {
            return null;
        }
        Matcher id = POST_ID.matcher(link);
        boolean full = id.find() && id.group(2) != null;
        String media = full ? id.group(1) : mediaId(code.group(1));
        String name = x.isNull("header_title_text") ? "" : x.optString("header_title_text");
        JSONObject user = new JSONObject().put("pk", full ? id.group(2) : "0")
                .put("username", USER_NAME.matcher(name).matches() ? name : "instagram")
                .put("profile_pic_url", x.isNull("header_icon_url") ? picture : x.optString("header_icon_url"));
        int w = Math.max(0, x.optInt("preview_width"));
        int h = Math.max(0, x.optInt("preview_height"));
        w = w == 0 || h == 0 ? 640 : w;
        h = x.optInt("preview_width") <= 0 || h == 0 ? 640 : h;
        return Translate.media(new JSONObject().put("id", full ? media + "_" + id.group(2) : media).put("media_type", 1)
                .put(Posts.PREVIEW, true).put("original_width", w).put("original_height", h).put("user", user)
                .put("taken_at", m.optLong("timestamp") / 1000000).put("comments", new JSONArray())
                .put("image_versions2", new JSONObject().put("candidates", new JSONArray().put(new JSONObject()
                        .put("url", picture).put("width", w).put("height", h)))), false);
    }

    /** The number behind the short code in a post's address (codes of private posts are longer; the start counts). */
    static String mediaId(String code) {
        long id = 0;
        for (int i = 0; i < Math.min(11, code.length()); i++) {
            id = id * 64 + ALPHABET.indexOf(code.charAt(i));
        }
        return String.valueOf(id);
    }

    /** True for the kinds of messages that can be sent; photos and videos go another way today. */
    static boolean canSend(String path) {
        return path.equals(BROADCAST + "text/") || path.equals(BROADCAST + "like/")
                || path.equals(BROADCAST + "media_share/") || path.equals(BROADCAST + "profile/");
    }

    /** The number today's app gives a message. The same for the same message, so a second try is not a second message. */
    static String token(String context) {
        long h = 1125899906842597L;
        for (int i = 0; i < context.length(); i++) {
            h = 31 * h + context.charAt(i);
        }
        return String.valueOf(1000000000000000000L + (h & Long.MAX_VALUE) % 8000000000000000000L);
    }

    /** Today's fields for a message, from the ones of the old app. */
    static Form sending(Form old, String context, String uuid, String device) {
        JSONObject signed = old.signedJson();
        Form f = new Form().add("action", "send_item");
        for (String k : new String[] {"recipient_users", "thread_ids", "text", "media_id", "profile_user_id"}) {
            String v = signed != null ? signed.optString(k) : old.get(k);
            if (v != null && v.length() > 0) {
                f.add(k, v);
            }
        }
        String t = token(context);
        return f.add("client_context", t).add("mutation_token", t).add("offline_threading_id", t)
                .add("is_shh_mode", "0").add("_uuid", uuid).add("device_id", device);
    }

    /** The thread a message went to, from Instagram's receipt; empty when it was not taken. */
    static String sentTo(JSONObject receipt) {
        JSONObject p = receipt == null || !"ok".equals(receipt.optString("status")) ? null : receipt.optJSONObject("payload");
        JSONArray threads = receipt == null ? null : receipt.optJSONArray("threads");
        if (p == null && threads != null) {
            p = threads.optJSONObject(0);
        }
        String id = p == null || p.isNull("thread_id") ? "" : p.optString("thread_id");
        return id.matches("[0-9]+") ? id : "";
    }

    /** What the old app wants after sending: the thread, with the new message under the app's own mark. */
    static JSONObject sent(String threadText, String self, String context) throws JSONException {
        JSONObject thread = answer(threadText, self).getJSONObject("thread");
        JSONArray items = thread.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            if (token(context).equals(items.getJSONObject(i).optString("client_context"))) {
                items.getJSONObject(i).put("client_context", context);
            }
        }
        return new JSONObject().put("status", "ok").put("threads", new JSONArray().put(thread));
    }

    /** What a message says, as text: its own words, or what kind of thing was sent and where to open it. */
    private static String words(JSONObject m, String type) throws JSONException {
        if (type.equals("text")) {
            return m.isNull("text") ? "" : m.optString("text");
        }
        JSONObject about = m.optJSONObject(type);
        JSONArray list = m.optJSONArray(type);
        if (about == null && list != null) {
            about = list.optJSONObject(0);
        }
        if (type.equals("link") && about != null && about.optString("text").length() > 0) {
            return about.optString("text");
        }
        String kind = type.startsWith("xma") ? "shared post" : type.contains("voice") ? "voice message"
                : type.contains("raven") ? "disappearing photo or video" : type.contains("animated") ? "GIF or sticker"
                : type.contains("clip") ? "reel" : type.contains("story") || type.contains("reel") ? "story"
                : type.contains("video_call") ? "call" : type.replace('_', ' ');
        StringBuilder out = new StringBuilder("[").append(kind.length() == 0 ? "message" : kind).append(']');
        if (about != null) {
            for (String k : new String[] {"title", "header_title_text", "title_text", "message", "text", "target_url"}) {
                String v = about.isNull(k) || about.opt(k) instanceof JSONObject ? "" : about.optString(k).trim();
                if (v.length() > 0 && out.indexOf(v) < 0) {
                    out.append(' ').append(v);
                }
            }
        }
        String own = m.isNull("text") ? "" : m.optString("text");
        return own.length() == 0 || out.indexOf(own) >= 0 ? out.toString() : out.append(' ').append(own).toString();
    }

    /** Kinds of messages in an answer, for the log: no texts or names. */
    static String shape(String text) {
        Map<String, Integer> kinds = new HashMap<String, Integer>();
        Matcher m = Pattern.compile("\"item_type\"\\s*:\\s*\"([a-z_]{1,40})\"").matcher(text);
        while (m.find()) {
            Integer n = kinds.get(m.group(1));
            kinds.put(m.group(1), n == null ? 1 : n + 1);
        }
        return kinds.toString();
    }
}
