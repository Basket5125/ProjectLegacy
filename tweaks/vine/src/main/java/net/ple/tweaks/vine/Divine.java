package net.ple.tweaks.vine;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * diVine's public API (https://api.divine.video/llms.txt), which holds the videos that were saved from Vine. Answers
 * are kept for a few minutes: the app asks for the same lists again and again.
 */
class Divine {
    static final String API = "https://api.divine.video/api/";
    private static final String CLASSIC = "platform=vine&";
    /** People in one answer of the search. */
    private static final int SEARCH = 100;
    private static final long FRESH_MS = 5 * 60 * 1000L;

    private static final class Kept {
        final long at = System.currentTimeMillis();
        final Object value;

        Kept(Object value) {
            this.value = value;
        }
    }

    private final UpstreamClient upstream;
    private final Map<String, Kept> answers = lru(40);
    private final Map<String, JSONObject> people = lru(400);

    Divine(UpstreamClient upstream) {
        this.upstream = upstream;
    }

    private static <V> Map<String, V> lru(final int max) {
        return new LinkedHashMap<String, V>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        };
    }

    List<JSONObject> popular(int from, int size) throws IOException {
        return videos("v2/videos?" + CLASSIC + "sort=popular&period=week", from, size);
    }

    List<JSONObject> rising(int from, int size) throws IOException {
        return videos("v2/videos?" + CLASSIC + "sort=watching", from, size);
    }

    /** The videos that ran most often on Vine. */
    List<JSONObject> best(int from, int size) throws IOException {
        return videos("v2/videos?" + CLASSIC + "classic=true", from, size);
    }

    List<JSONObject> channel(String category, boolean recent, int from, int size) throws IOException {
        return videos("v2/videos?" + CLASSIC + "category=" + encode(category)
                + (recent ? "&sort=popular&period=month" : "&classic=true"), from, size);
    }

    /** Filtering the list of videos by tag takes diVine half a minute; its search is quick. */
    List<JSONObject> tagged(String tag, int from, int size) throws IOException {
        return videos("v2/search?type=video&q=" + encode("#" + tag), from, size);
    }

    List<JSONObject> by(String person, int from, int size) throws IOException {
        return videos("v2/users/" + person + "/videos?sort=recent", from, size);
    }

    List<JSONObject> by(Collection<String> people, int from, int size) throws IOException {
        StringBuilder all = new StringBuilder();
        for (String p : people) {
            all.append(all.length() == 0 ? "" : ",").append(p);
        }
        return videos("v2/videos/by-authors?sort=recent&authors=" + all, from, size);
    }

    /** An old post by its short id, or null. */
    JSONObject byShortId(String shortId) throws IOException {
        List<JSONObject> v = videos("v2/videos?d_tag=" + encode(shortId), 0, 1);
        return v.isEmpty() ? null : v.get(0);
    }

    JSONObject byId(String id) throws IOException {
        JSONObject o = object(get("videos/bulk", "{\"event_ids\":[\"" + id + "\"]}", true));
        JSONArray v = o.optJSONArray("videos");
        return v == null ? null : v.optJSONObject(0);
    }

    private List<JSONObject> videos(String path, int from, int size) throws IOException {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (JSONObject v : list(path + "&limit=" + Math.min(size, 50) + "&offset=" + from)) {
            if (v.optString("video_url").startsWith("https://")) {
                out.add(v);
            }
        }
        return out;
    }

    List<JSONObject> comments(String video, int from, int size) throws IOException {
        return list("v2/videos/" + video + "/comments?limit=" + size + "&offset=" + from);
    }

    List<String> likers(String video, int from, int size) throws IOException {
        List<String> out = new ArrayList<String>();
        for (JSONObject o : list("videos/" + video + "/likers?limit=" + size + "&offset=" + from)) {
            out.add(o.optString("pubkey"));
        }
        return out;
    }

    List<JSONObject> tags(String start, int from, int size) throws IOException {
        return list("hashtags?limit=" + size + "&offset=" + from
                + (start.length() == 0 ? "" : "&q=" + encode(start)));
    }

    List<JSONObject> searchPeople(String name, int from, int size) throws IOException {
        int block = from / SEARCH * SEARCH;
        List<JSONObject> found = new ArrayList<JSONObject>(
                list("v2/search/profiles?limit=" + SEARCH + "&offset=" + block + "&q=" + encode(name)));
        Collections.sort(found, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                long x = a.optLong("video_count");
                long y = b.optLong("video_count");
                return x == y ? 0 : x > y ? -1 : 1;
            }
        });
        found = found.subList(Math.min(from - block, found.size()), Math.min(from - block + size, found.size()));
        return from > 0 ? found : stars(name, found);
    }

    /**
     * diVine's search has no number of followers, so the real KingBach is lost among hundreds of others. The makers of the
     * videos with the most loops go first.
     */
    private List<JSONObject> stars(String name, List<JSONObject> others) throws IOException {
        Map<String, JSONObject> all = new LinkedHashMap<String, JSONObject>();
        String wanted = letters(name);
        for (int from = 0; from < 150 && wanted.length() > 0; from += 50) {
            for (JSONObject v : best(from, 50)) {
                if (letters(v.optString("author_name")).contains(wanted)) {
                    Map<String, Object> star = new HashMap<String, Object>();
                    star.put("pubkey", v.optString("pubkey"));
                    star.put("display_name", v.optString("author_name"));
                    star.put("picture", v.optString("author_avatar"));
                    star.put("video_count", 1);
                    all.put(v.optString("pubkey"), new JSONObject(star));
                }
            }
        }
        for (JSONObject o : others) {
            if (!all.containsKey(o.optString("pubkey"))) {
                all.put(o.optString("pubkey"), o);
            }
        }
        return new ArrayList<JSONObject>(all.values());
    }

    private static String letters(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    List<String> followers(String person, boolean following, int from, int size) throws IOException {
        Object data = object(get("v2/users/" + person + (following ? "/following" : "/followers") + "?limit=" + size
                + "&offset=" + from, null, true)).opt("data");
        List<String> out = new ArrayList<String>();
        for (int i = 0; data instanceof JSONArray && i < ((JSONArray) data).length(); i++) {
            out.add(((JSONArray) data).optString(i));
        }
        return out;
    }

    /** The full profile of a person. */
    JSONObject person(String person) throws IOException {
        return object(get("users/" + person, null, true));
    }

    /** Names and pictures of several people; those nobody knows are missing. */
    Map<String, JSONObject> people(Collection<String> wanted) throws IOException {
        Map<String, JSONObject> out = new LinkedHashMap<String, JSONObject>();
        JSONArray ask = new JSONArray();
        synchronized (people) {
            for (String p : wanted) {
                JSONObject o = people.get(p);
                if (o != null) {
                    out.put(p, o);
                } else if (Ids.isHex(p)) {
                    ask.put(p);
                }
            }
        }
        if (ask.length() > 0) {
            JSONArray users = object(get("users/bulk", "{\"pubkeys\":" + ask + "}", false)).optJSONArray("users");
            for (int i = 0; users != null && i < users.length(); i++) {
                JSONObject u = users.optJSONObject(i);
                synchronized (people) {
                    people.put(u.optString("pubkey"), u);
                }
                out.put(u.optString("pubkey"), u);
            }
        }
        return out;
    }

    private List<JSONObject> list(String path) throws IOException {
        Object a = get(path, null, true);
        JSONArray all = a instanceof JSONObject ? ((JSONObject) a).optJSONArray("data") : (JSONArray) a;
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; all != null && i < all.length(); i++) {
            if (all.optJSONObject(i) != null) {
                out.add(all.optJSONObject(i));
            }
        }
        return out;
    }

    private static JSONObject object(Object a) {
        return a instanceof JSONObject ? (JSONObject) a : new JSONObject();
    }

    private Object get(String path, String body, boolean keep) throws IOException {
        String key = body == null ? path : path + body;
        synchronized (answers) {
            Kept k = answers.get(key);
            if (k != null && System.currentTimeMillis() - k.at < FRESH_MS) {
                return k.value;
            }
        }
        UpstreamRequest q = body == null ? UpstreamRequest.get(API + path) : UpstreamRequest.postJson(API + path, body);
        UpstreamResponse r = upstream.execute(q.header("User-Agent", "PLE-Vine/0.1 (old Vine app; PROJECT:Legacy)"));
        try {
            if (r.statusCode() == 404) {
                return new JSONObject();
            }
            if (r.statusCode() != 200) {
                throw new IOException("diVine answers " + r.statusCode());
            }
            String text = r.bodyAsString();
            Object value = text.startsWith("[") ? (Object) new JSONArray(text) : new JSONObject(text);
            if (keep) {
                synchronized (answers) {
                    answers.put(key, new Kept(value));
                }
            }
            return value;
        } catch (JSONException e) {
            throw new IOException("diVine's answer is not JSON");
        } finally {
            r.close();
        }
    }

    static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
