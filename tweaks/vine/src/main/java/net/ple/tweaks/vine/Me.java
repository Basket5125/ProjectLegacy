package net.ple.tweaks.vine;

import java.util.ArrayList;
import java.util.List;
import net.ple.sdk.KeyValueStore;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The account of the app. Vine's accounts are gone and diVine's need a key of their own, so this one lives on the
 * phone: its name, whom it follows, and the posts it liked and revined. Nothing of it is sent anywhere.
 */
final class Me {
    static final long ID = 900000000000000001L;
    private static final int MOST = 300;

    private final KeyValueStore store;

    Me(KeyValueStore store) {
        this.store = store;
    }

    String get(String field, String otherwise) {
        String v = store.get("me." + field);
        return v == null || v.length() == 0 ? otherwise : v;
    }

    void set(String field, String value) {
        store.put("me." + field, value);
    }

    String name() {
        return get("username", "Viner");
    }

    synchronized List<String> follows() {
        List<String> out = new ArrayList<String>();
        JSONArray a = list("follows");
        for (int i = 0; i < a.length(); i++) {
            out.add(a.optString(i));
        }
        return out;
    }

    synchronized void follow(String person, boolean on) {
        JSONArray out = new JSONArray();
        if (on) {
            out.put(person);
        }
        for (String p : follows()) {
            if (!p.equals(person) && out.length() < 200) {
                out.put(p);
            }
        }
        store.put("follows", out.toString());
    }

    /** The posts kept under {@code "likes"} or {@code "revines"}, newest first. */
    synchronized List<JSONObject> posts(String kind) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        JSONArray a = list(kind);
        for (int i = 0; i < a.length(); i++) {
            out.add(a.optJSONObject(i));
        }
        return out;
    }

    synchronized boolean has(String kind, String video) {
        for (JSONObject v : posts(kind)) {
            if (v.optString("id").equals(video)) {
                return true;
            }
        }
        return false;
    }

    /** Keeps what a post is shown with, so that these lists need no connection. */
    synchronized void keep(String kind, String id, JSONObject video) {
        JSONArray out = new JSONArray();
        if (video != null) {
            JSONObject small = new JSONObject();
            try {
                for (String k : new String[] {"id", "pubkey", "d_tag", "title", "video_url", "thumbnail", "author_name",
                        "author_avatar", "published_at", "loops", "embedded_likes", "embedded_comments",
                        "embedded_reposts", "reactions", "comments", "reposts", "tags"}) {
                    small.putOpt(k, video.opt(k));
                }
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            out.put(small);
        }
        for (JSONObject v : posts(kind)) {
            if (!v.optString("id").equals(id) && out.length() < MOST) {
                out.put(v);
            }
        }
        store.put(kind, out.toString());
    }

    private JSONArray list(String key) {
        String v = store.get(key);
        try {
            return v == null ? new JSONArray() : new JSONArray(v);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }
}
