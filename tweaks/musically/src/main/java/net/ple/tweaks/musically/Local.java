package net.ple.tweaks.musically;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.KeyValueStore;
import net.ple.sdk.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the tweak remembers. On disk: the local account name, follows and likes, and the names behind recently seen
 * user numbers. In memory only: recently listed videos (their links expire anyway).
 */
final class Local {
    private static final int MAX_LIKES = 100;
    private static final int MAX_NAMES = 1500;
    private static final int MAX_SEEN = 400;

    private final KeyValueStore store;
    private final Logger log;
    private final Map<Long, String> names = lru(MAX_NAMES);
    private final Map<String, JSONObject> seen = lru(MAX_SEEN);
    private final Map<String, String> playUrls = lru(MAX_SEEN);
    private final Map<String, JSONObject> people = lru(MAX_SEEN);
    private boolean namesChanged;

    Local(KeyValueStore store, Logger log) {
        this.store = store;
        this.log = log;
        for (String n : lines("names")) {
            names.put(Translate.userId(n), n);
        }
    }

    private static <K, V> Map<K, V> lru(final int max) {
        return new LinkedHashMap<K, V>(64, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > max;
            }
        };
    }

    // ---- account ----

    synchronized String me() {
        String h = store.get("me");
        return h == null ? "me" : h;
    }

    synchronized void setMe(String handle, String nick) {
        store.put("me", handle);
        if (nick != null && nick.length() > 0) {
            store.put("nick", nick);
        }
    }

    synchronized String nick() {
        String n = store.get("nick");
        return n == null ? me() : n;
    }

    /** A made-up device number that stays the same, as a browser's does. */
    synchronized String device() {
        String d = store.get("device");
        if (d == null) {
            d = String.valueOf(7000000000000000000L + (long) (Math.random() * 999999999999999L));
            store.put("device", d);
        }
        return d;
    }

    // ---- users ----

    synchronized void sawUser(String handle) {
        if (handle.length() > 0 && names.put(Translate.userId(handle), handle) == null) {
            namesChanged = true;
        }
    }

    /** Remembers a full user object, so the list of followed users has names and pictures. */
    synchronized void sawPerson(JSONObject user) {
        sawUser(user.optString("handle"));
        people.put(user.optString("handle"), user);
    }

    /** What the app's follow lists show about a user. */
    synchronized JSONObject relation(String handle) throws JSONException {
        JSONObject p = people.get(handle);
        String saved = store.get("person." + handle);
        if (p == null && saved != null) {
            p = new JSONObject(saved);
        }
        return new JSONObject().put("userId", Translate.userId(handle)).put("handle", handle)
                .put("nickName", p == null ? handle : p.optString("nickName", handle))
                .put("icon", p == null ? "" : p.optString("icon")).put("followed", follows(handle))
                .put("following", false).put("mutual", false);
    }

    /** Writes new names, once per request instead of once per user. */
    synchronized void flush() {
        if (namesChanged) {
            namesChanged = false;
            store.put("names", join(names.values()));
        }
    }

    /** The user name behind a number or a name from the app; null for an unknown number. */
    synchronized String handle(String idOrName) {
        try {
            long id = Long.parseLong(idOrName);
            if (id == Translate.userId(me())) {
                return me();
            }
            String known = names.get(id);
            // Digits can also be a real user name.
            return known != null ? known : idOrName.length() < 12 ? idOrName : null;
        } catch (NumberFormatException e) {
            return idOrName;
        }
    }

    synchronized boolean follows(String handle) {
        return lines("follows").contains(handle);
    }

    synchronized List<String> follows() {
        return lines("follows");
    }

    synchronized void follow(String handle, boolean on) throws JSONException {
        List<String> l = lines("follows");
        l.remove(handle);
        if (on) {
            l.add(0, handle);
        }
        store.put("follows", join(l));
        if (on) {
            store.put("person." + handle, relation(handle).toString());
        } else {
            store.remove("person." + handle);
        }
    }

    // ---- videos ----

    synchronized void saw(JSONObject musical, String playUrl) {
        String id = musical.optString("bid");
        // A list without counters must not replace a full entry.
        JSONObject old = seen.get(id);
        if (old == null || musical.optLong("likedNum") > 0) {
            seen.put(id, musical);
        }
        if (playUrl != null) {
            playUrls.put(id, playUrl);
        }
    }

    synchronized JSONObject video(String id) {
        return seen.get(id);
    }

    synchronized void keepPlayUrl(String id, String url) {
        playUrls.put(id, url);
    }

    synchronized String playUrl(String id) {
        return playUrls.get(id);
    }

    synchronized void forgetPlayUrl(String id) {
        playUrls.remove(id);
    }

    synchronized List<JSONObject> withTrack(long trackId) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject m : seen.values()) {
            JSONObject t = m.optJSONObject("track");
            if (t != null && t.optLong("trackId") == trackId) {
                out.add(m);
            }
        }
        return out;
    }

    synchronized boolean likes(String id) {
        return likedIndex(liked(), id) >= 0;
    }

    /** Liked videos, newest first. */
    synchronized JSONArray liked() {
        String s = store.get("likes");
        try {
            return s == null ? new JSONArray() : new JSONArray(s);
        } catch (JSONException e) {
            log.warn("the list of likes is damaged; starting a new one", e);
            return new JSONArray();
        }
    }

    synchronized void like(String id, boolean on) throws JSONException {
        JSONArray old = liked();
        JSONArray out = new JSONArray();
        JSONObject m = seen.get(id);
        if (on && m != null) {
            out.put(new JSONObject(m.toString()).put("liked", true));
        }
        for (int i = 0; i < old.length() && out.length() < MAX_LIKES; i++) {
            JSONObject o = old.optJSONObject(i);
            if (o != null && !id.equals(o.optString("bid"))) {
                out.put(o);
            }
        }
        store.put("likes", out.toString());
        if (m != null) {
            m.put("liked", on);
        }
    }

    private static int likedIndex(JSONArray a, String id) {
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("bid"))) {
                return i;
            }
        }
        return -1;
    }

    private List<String> lines(String key) {
        List<String> out = new ArrayList<String>();
        String s = store.get(key);
        if (s != null) {
            for (String l : s.split("\n")) {
                if (l.length() > 0) {
                    out.add(l);
                }
            }
        }
        return out;
    }

    private static String join(Iterable<String> all) {
        StringBuilder b = new StringBuilder();
        for (String s : all) {
            b.append(b.length() == 0 ? "" : "\n").append(s);
        }
        return b.toString();
    }
}
