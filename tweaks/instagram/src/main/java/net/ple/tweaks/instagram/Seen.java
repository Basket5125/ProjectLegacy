package net.ple.tweaks.instagram;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.KeyValueStore;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Posts already shown in the home feed or in explore, so a refresh starts with something new. A page counts as seen
 * once the app asks for the page after it, and a first page also when it was shown twice. No calls are made for this.
 */
final class Seen {
    /** A page never gets shorter than this: a short one makes the app ask for the next page at once. */
    static final int LEAST = 4;
    private static final int MOST = 800;

    private final KeyValueStore store;
    private final String key;
    private final Set<String> seen = new LinkedHashSet<String>();
    private final Set<String> once = new LinkedHashSet<String>();
    private final Map<String, List<String>> pages = new LinkedHashMap<String, List<String>>() {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
            return size() > 20;
        }
    };

    Seen(KeyValueStore store, String key) {
        this.store = store;
        this.key = key;
        String kept = store.get(key);
        for (String id : kept == null ? new String[0] : kept.split(",")) {
            if (id.length() > 0) {
                seen.add(id);
            }
        }
    }

    /** The app goes on to the page {@code cursor}, so it showed the page that named it. */
    synchronized void passed(String cursor) {
        List<String> ids = pages.remove(cursor);
        if (ids != null) {
            add(ids);
        }
    }

    /** Leaves out what was shown before; only when little is new, some of it fills the page up. */
    synchronized JSONObject fresh(JSONObject page, boolean first) throws JSONException {
        JSONArray items = page.getJSONArray("items");
        JSONArray out = new JSONArray();
        List<JSONObject> old = new ArrayList<JSONObject>();
        for (int i = 0; i < items.length(); i++) {
            if (seen.contains(id(items.getJSONObject(i)))) {
                old.add(items.getJSONObject(i));
            } else {
                out.put(items.getJSONObject(i));
            }
        }
        for (int i = 0; i < old.size() && out.length() < LEAST; i++) {
            out.put(old.get(i));
        }
        List<String> ids = new ArrayList<String>();
        List<String> twice = new ArrayList<String>();
        for (int i = 0; i < out.length(); i++) {
            String id = id(out.getJSONObject(i));
            ids.add(id);
            if (first && !once.add(id)) {
                twice.add(id);
            }
        }
        if (once.size() > MOST) {
            once.clear();
        }
        add(twice);
        if (page.has("next_max_id")) {
            pages.put(page.getString("next_max_id"), ids);
        }
        return page.put("items", out).put("num_results", out.length());
    }

    /** The newest posts seen, for the server's own choice. */
    synchronized String newest(int most) {
        List<String> all = new ArrayList<String>(seen);
        return join(all.subList(Math.max(0, all.size() - most), all.size()));
    }

    private static String id(JSONObject post) {
        return Posts.number(post.optString("id", post.optString("pk")));
    }

    private void add(List<String> ids) {
        if (ids.isEmpty()) {
            return;
        }
        for (String id : ids) {
            seen.remove(id);
            seen.add(id);
        }
        while (seen.size() > MOST) {
            seen.remove(seen.iterator().next());
        }
        store.put(key, join(seen));
    }

    private static String join(Iterable<String> ids) {
        StringBuilder b = new StringBuilder();
        for (String id : ids) {
            b.append(b.length() == 0 ? "" : ",").append(id);
        }
        return b.toString();
    }
}
