package net.ple.tweaks.instagram;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The posts and reels shared in messages. A message only carries a picture and a link, and the app does not ask for
 * more on a tap, so reels would not play. All posts of an opened chat are asked for in one call and kept for an hour.
 */
final class Posts {
    /** Marks a post made from a message's preview; the app ignores it. */
    static final String PREVIEW = "ple_preview";
    private static final long KEEP = 60 * Cache.MINUTE;
    private static final int MOST = 80;

    private static final class Known {
        /** Null for a post Instagram did not give (deleted or private). */
        final String post;
        final long time;

        Known(String post, long time) {
            this.post = post;
            this.time = time;
        }
    }

    private final Map<String, Known> known = new LinkedHashMap<String, Known>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Known> eldest) {
            return size() > MOST;
        }
    };

    static String number(String id) {
        return id.indexOf('_') < 0 ? id : id.substring(0, id.indexOf('_'));
    }

    /** Puts the full posts that are known in place of previews; returns the numbers of those not asked for yet. */
    synchronized List<String> fill(JSONObject thread, long now) throws JSONException {
        List<String> missing = new ArrayList<String>();
        JSONArray items = thread.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject m = items.getJSONObject(i);
            JSONObject post = m.optJSONObject("media_share");
            if (post == null || !post.optBoolean(PREVIEW)) {
                continue;
            }
            String id = number(post.getString("id"));
            Known k = known.get(id);
            if (k == null || now - k.time > KEEP || now < k.time) {
                if (!missing.contains(id)) {
                    missing.add(id);
                }
            } else if (k.post != null) {
                m.put("media_share", new JSONObject(k.post));
            }
        }
        return missing;
    }

    /** Keeps the answer of {@code media/infos/}; returns how many of the asked posts were in it. */
    synchronized int learn(List<String> asked, String text, long now, boolean videosAsPhotos) throws JSONException {
        for (String id : asked) {
            known.put(id, new Known(null, now));
        }
        int n = 0;
        JSONArray items = new JSONObject(text).optJSONArray("items");
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject post = Translate.media(items.optJSONObject(i), videosAsPhotos);
            if (post == null || post.isNull("id") || post.optJSONObject("user") == null) {
                continue;
            }
            Translate.user(post.getJSONObject("user"));
            String id = number(post.optString("id"));
            if (asked.contains(id)) {
                known.put(id, new Known(post.toString(), now));
                n++;
            }
        }
        return n;
    }

    static String target(List<String> ids) {
        StringBuilder b = new StringBuilder();
        for (String id : ids) {
            b.append(b.length() == 0 ? "" : ",").append(id);
        }
        return "media/infos/?" + new Form().add("media_ids", b.toString()).encode();
    }
}
