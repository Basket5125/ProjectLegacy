package net.ple.tweaks.pinterest;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The v3 {@code batch/} call: form field {@code requests} = JSON array of {@code {method, uri, params}}; the answer's
 * {@code data} maps {@code METHOD:uri} to each call's envelope. The 2014 app looks results up as
 * {@code GET:v3/users/ID/} (no leading slash) while today's server writes {@code GET:/v3/users/ID/}; the tweak's
 * answer carries both spellings.
 */
final class Batch {
    static final class Item {
        final String method;
        final String uri;
        final List<String[]> params;

        Item(String method, String uri, List<String[]> params) {
            this.method = method;
            this.uri = uri;
            this.params = params;
        }
    }

    private Batch() {
    }

    static List<Item> parse(String requests) {
        List<Item> out = new ArrayList<Item>();
        if (requests == null) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(requests);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = arr.optJSONObject(i);
                if (r == null || r.optString("uri", "").length() == 0) {
                    continue;
                }
                List<String[]> params = new ArrayList<String[]>();
                JSONObject p = r.optJSONObject("params");
                if (p != null) {
                    for (Iterator<?> it = p.keys(); it.hasNext();) {
                        String k = String.valueOf(it.next());
                        params.add(new String[] {k, p.optString(k, "")});
                    }
                }
                out.add(new Item(r.optString("method", "GET").toUpperCase(java.util.Locale.US), r.getString("uri"),
                        params));
            }
        } catch (JSONException e) {
            // malformed batch: answer with no items
        }
        return out;
    }

    /** @param answers envelope JSON per item, or null when that call failed */
    static String answer(List<Item> items, String[] answers) {
        JSONObject data = new JSONObject();
        try {
            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                Object env;
                try {
                    env = answers[i] != null ? new JSONObject(answers[i]) : null;
                } catch (JSONException e) {
                    env = null;
                }
                if (env == null) {
                    env = new JSONObject(ApiJson.failure(1, "Network error", "The request could not be completed."));
                }
                String bare = it.uri.startsWith("/") ? it.uri.substring(1) : it.uri;
                data.put(it.method + ":" + bare, env);
                data.put(it.method + ":/" + bare, env);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return ApiJson.success(data);
    }
}
