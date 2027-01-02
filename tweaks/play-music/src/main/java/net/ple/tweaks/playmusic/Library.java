package net.ple.tweaks.playmusic;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the user keeps: songs, playlists, their entries and radio stations, as the app's sync sends and reads them.
 * shortcut: one library for the phone, split it by account when somebody uses two accounts in the app.
 */
final class Library {
    static final String TRACKS = "tracks";
    static final String PLAYLISTS = "playlists";
    static final String ENTRIES = "entries";
    static final String STATIONS = "stations";
    private static final String[] KINDS = {TRACKS, PLAYLISTS, ENTRIES, STATIONS};
    private static final String CHANGED = "lastModifiedTimestamp";
    private static final String DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz";

    /** Completes what the app sent, which may ask YouTube. */
    interface Filler {
        void fill(String kind, JSONObject item) throws IOException, JSONException;
    }

    private final File file;
    private final Map<String, Map<String, JSONObject>> all = new LinkedHashMap<String, Map<String, JSONObject>>();
    private long clock;
    private long ids;

    Library(File file, Log log) {
        this.file = file;
        for (String k : KINDS) {
            all.put(k, new LinkedHashMap<String, JSONObject>());
        }
        if (!file.exists()) {
            return;
        }
        try {
            read(new JSONObject(text(new FileInputStream(file))));
        } catch (Exception e) {
            // Kept, so that a later version can still read it.
            File bad = new File(file.getPath() + ".bad");
            log.info("the library cannot be read, kept as " + bad.getName() + ": " + e);
            file.renameTo(bad);
            for (String k : KINDS) {
                all.get(k).clear();
            }
        }
    }

    private void read(JSONObject o) throws JSONException {
        clock = o.getLong("clock");
        ids = o.getLong("ids");
        for (String k : KINDS) {
            JSONArray a = o.getJSONArray(k);
            for (int i = 0; i < a.length(); i++) {
                all.get(k).put(a.getJSONObject(i).getString("id"), a.getJSONObject(i));
            }
        }
    }

    static String text(InputStream in) throws IOException {
        try {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                o.write(b, 0, n);
            }
            return o.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private void save() throws IOException, JSONException {
        JSONObject o = new JSONObject().put("clock", clock).put("ids", ids);
        for (String k : KINDS) {
            o.put(k, new JSONArray(all.get(k).values()));
        }
        File next = new File(file.getPath() + ".new");
        FileOutputStream out = new FileOutputStream(next);
        try {
            out.write(o.toString().getBytes("UTF-8"));
            out.getFD().sync();
        } finally {
            out.close();
        }
        if (!next.renameTo(file)) {
            throw new IOException("cannot save the library");
        }
    }

    /** Microseconds, different for every change even when the phone's clock goes back. */
    private long now() {
        clock = Math.max(clock + 1, System.currentTimeMillis() * 1000);
        return clock;
    }

    synchronized JSONObject get(String kind, String id) {
        JSONObject o = all.get(kind).get(id);
        return o == null || o.optBoolean("deleted") ? null : o;
    }

    synchronized List<JSONObject> list(String kind) {
        List<JSONObject> r = new ArrayList<JSONObject>();
        for (JSONObject o : all.get(kind).values()) {
            if (!o.optBoolean("deleted")) {
                r.add(o);
            }
        }
        return r;
    }

    /** One page of everything changed after {@code since}; deleted things only when the app may still have them. */
    synchronized JSONObject feed(String kind, long since, int start, int max) throws JSONException {
        JSONArray items = new JSONArray();
        int n = 0;
        boolean more = false;
        for (JSONObject o : all.get(kind).values()) {
            if (o.optLong(CHANGED) <= since || since == 0 && o.optBoolean("deleted")) {
                continue;
            }
            if (n >= start && items.length() < max) {
                items.put(o);
            } else if (n >= start) {
                more = true;
                break;
            }
            n++;
        }
        JSONObject r = new JSONObject().put("data", new JSONObject().put("items", items));
        return more ? r.put("nextPageToken", String.valueOf(start + max)) : r;
    }

    /** Carries out {"mutations": [{create | update | delete}]}, answered one by one in the same order. */
    JSONArray change(String kind, JSONArray mutations, Filler filler) throws IOException, JSONException {
        // Before the lock: this may take a while and the app reads the library meanwhile.
        for (int i = 0; i < mutations.length(); i++) {
            JSONObject created = mutations.getJSONObject(i).optJSONObject("create");
            if (created != null) {
                filler.fill(kind, created);
            }
        }
        JSONArray r = new JSONArray();
        synchronized (this) {
            for (int i = 0; i < mutations.length(); i++) {
                r.put(change(kind, mutations.getJSONObject(i)));
            }
            save();
        }
        return r;
    }

    private JSONObject change(String kind, JSONObject m) throws JSONException {
        Map<String, JSONObject> items = all.get(kind);
        JSONObject sent = m.optJSONObject("create");
        JSONObject o;
        if (sent != null) {
            o = same(items, sent);
            if (o == null) {
                o = new JSONObject().put("id", sent.optString("id").length() > 0 ? sent.getString("id") : "ple" + ++ids)
                        .put("creationTimestamp", String.valueOf(now()));
            }
            items.remove(o.getString("id")); // to the end: pages of a feed stay in the order of the changes
            copy(sent, o);
            o.put("deleted", false);
        } else if (m.optJSONObject("update") != null) {
            sent = m.getJSONObject("update");
            o = items.remove(sent.optString("id"));
            if (o == null || o.optBoolean("deleted")) {
                if (o != null) {
                    items.put(o.getString("id"), o);
                }
                return answer(sent.optString("id"), sent, "INVALID_REQUEST");
            }
            copy(sent, o);
        } else {
            String id = m.optString("delete");
            sent = new JSONObject();
            if (items.remove(id) == null) {
                return answer(id, sent, "OK"); // gone already
            }
            o = new JSONObject().put("id", id).put("deleted", true);
            if (PLAYLISTS.equals(kind)) {
                for (JSONObject e : new ArrayList<JSONObject>(all.get(ENTRIES).values())) {
                    if (id.equals(e.optString("playlistId"))) {
                        change(ENTRIES, new JSONObject().put("delete", e.getString("id")));
                    }
                }
            }
        }
        if (ENTRIES.equals(kind) && !o.optBoolean("deleted")
                && (!o.has("absolutePosition") || sent.has("precedingEntryId") || sent.has("followingEntryId"))) {
            o.put("absolutePosition", place(o, sent));
        }
        o.put(CHANGED, String.valueOf(now()));
        items.put(o.getString("id"), o);
        return answer(o.getString("id"), sent, "OK");
    }

    private static JSONObject answer(String id, JSONObject sent, String code) throws JSONException {
        return new JSONObject().put("id", id).put("client_id", sent.optString("clientId")).put("response_code", code);
    }

    /** What the app already sent once, when it did not get the answer and asks again. */
    private static JSONObject same(Map<String, JSONObject> items, JSONObject sent) {
        JSONObject o = items.get(sent.optString("id"));
        String client = sent.optString("clientId");
        if (o == null && client.length() > 0) {
            for (JSONObject i : items.values()) {
                if (!i.optBoolean("deleted") && client.equals(i.optString("clientId"))) {
                    return i;
                }
            }
        }
        return o;
    }

    private static void copy(JSONObject from, JSONObject to) throws JSONException {
        for (Iterator<String> i = from.keys(); i.hasNext();) {
            String k = i.next();
            if (!"id".equals(k) && !CHANGED.equals(k) && !"creationTimestamp".equals(k)
                    && !"absolutePosition".equals(k)) {
                to.put(k, from.get(k));
            }
        }
    }

    /** The place of an entry between its neighbours, which the app names by either of their ids. */
    private String place(JSONObject entry, JSONObject sent) {
        String before = "";
        String after = "";
        String last = "";
        String preceding = sent.optString("precedingEntryId");
        String following = sent.optString("followingEntryId");
        List<String> places = new ArrayList<String>();
        for (JSONObject e : all.get(ENTRIES).values()) {
            if (e == entry || e.optBoolean("deleted") || !e.optString("playlistId").equals(entry.optString("playlistId"))) {
                continue;
            }
            String p = e.optString("absolutePosition");
            places.add(p);
            last = p.compareTo(last) > 0 ? p : last;
            if (preceding.length() > 0 && (preceding.equals(e.optString("clientId")) || preceding.equals(e.optString("id")))) {
                before = p;
            }
            if (following.length() > 0 && (following.equals(e.optString("clientId")) || following.equals(e.optString("id")))) {
                after = p;
            }
        }
        if (before.length() == 0 && after.length() == 0) {
            return between(last, "");
        }
        if (after.compareTo(before) <= 0) {
            after = "";
        }
        // whatever is between the two belongs on one side: next to the one the app named
        boolean fromBefore = before.length() > 0;
        for (String p : places) {
            if (fromBefore && p.compareTo(before) > 0 && (after.length() == 0 || p.compareTo(after) < 0)) {
                after = p;
            } else if (!fromBefore && p.compareTo(after) < 0 && p.compareTo(before) > 0) {
                before = p;
            }
        }
        return between(before, after);
    }

    /** A text that sorts after {@code a} and before {@code b}; an empty one stands for the start or the end. */
    static String between(String a, String b) {
        if (b.length() == 0) {
            return a.length() == 0 ? "100000" : Long.toString(Long.parseLong((a + "00000").substring(0, 6), 36) + 36, 36);
        }
        StringBuilder r = new StringBuilder();
        boolean open = false;
        for (int i = 0;; i++) {
            int low = i < a.length() ? DIGITS.indexOf(a.charAt(i)) : 0;
            int high = open || i >= b.length() ? DIGITS.length() : DIGITS.indexOf(b.charAt(i));
            if (high - low > 1) {
                return r.append(DIGITS.charAt((low + high) / 2)).toString();
            }
            r.append(DIGITS.charAt(low));
            open |= low < high;
        }
    }
}
