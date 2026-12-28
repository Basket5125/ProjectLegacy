package net.ple.tweaks.instagram;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recent answers in memory. The old app asks for the same profile, comments and lists again on every visit to a
 * screen; answering those here keeps the number of calls on the user's account down.
 */
final class Cache {
    static final long MINUTE = 60 * 1000L;
    /** How old an answer may be when Instagram cannot be asked. */
    static final long STALE = 24 * 60 * MINUTE;
    private static final Pattern NUMBER = Pattern.compile("[0-9]{5,}");

    private static final class Entry {
        final byte[] body;
        final long time;

        Entry(byte[] body, long time) {
            this.body = body;
            this.time = time;
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<String, Entry>(32, 0.75f, true);
    private final int maxBytes;
    private int bytes;

    Cache(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    /** True for calls that only read. The old app sends one of them, show_many, as POST. */
    static boolean isRead(String method, String path) {
        return path.startsWith("friendships/show_many") || "GET".equals(method)
                && !path.startsWith("accounts/") && !path.startsWith("fb/") && !path.startsWith("address_book/")
                && !path.startsWith("users/check_username") && !path.startsWith("users/lookup");
    }

    /** How long an answer is good for. {@code more} = a later page of a list, which its cursor pins down. */
    static long maxAge(String path, boolean more) {
        if (path.startsWith("feed/timeline")) {
            return more ? 30 * MINUTE : 2 * MINUTE;
        }
        if (path.startsWith("direct_v2/")) {
            return more ? 30 * MINUTE : MINUTE / 2;
        }
        if (path.endsWith("/comments/")) {
            return 3 * MINUTE;
        }
        if (path.startsWith("friendships/pending") || path.startsWith("news/")) {
            return 2 * MINUTE;
        }
        if (path.equals("feed/popular/") || path.equals("discover/popular/")) {
            return more ? 30 * MINUTE : 5 * MINUTE;
        }
        if (path.contains("/search/") || path.startsWith("fbsearch/") || path.startsWith("discover/hashtags")
                || path.startsWith("tags/")) {
            return 60 * MINUTE;
        }
        if (path.startsWith("users/") || path.startsWith("friendships/") || path.startsWith("maps/") || more) {
            return 30 * MINUTE;
        }
        return 10 * MINUTE;
    }

    synchronized byte[] get(String key, long now, long maxAgeMs) {
        Entry e = entries.get(key);
        // A clock that was set back would keep an entry forever.
        return e == null || now - e.time > maxAgeMs || now < e.time ? null : e.body;
    }

    synchronized void put(String key, byte[] body, long now) {
        Entry old = entries.remove(key);
        bytes -= old == null ? 0 : old.body.length;
        if (body.length > maxBytes / 2) {
            return;
        }
        entries.put(key, new Entry(body, now));
        bytes += body.length;
        Iterator<Entry> i = entries.values().iterator();
        while (bytes > maxBytes && i.hasNext()) {
            bytes -= i.next().body.length;
            i.remove();
        }
    }

    /**
     * Forgets what a change (like, comment, follow, edit) made out of date: every answer that mentions the changed
     * post, or that is about the changed user. A change that names neither forgets everything.
     */
    synchronized void changed(String path) {
        Matcher m = NUMBER.matcher(path);
        String id = m.find() ? m.group() : null;
        boolean post = path.startsWith("media/");
        Iterator<Map.Entry<String, Entry>> i = entries.entrySet().iterator();
        while (i.hasNext()) {
            Map.Entry<String, Entry> e = i.next();
            String about = e.getKey().substring(e.getKey().indexOf(' ') + 1);
            if (path.startsWith("direct_v2/") && !about.contains("direct_v2/")) {
                continue;
            }
            boolean drop = id == null || about.contains(id) || post && mentions(e.getValue().body, id)
                    || post && about.contains("feed/liked")
                    || path.startsWith("friendships/") && about.contains("friendships/");
            if (drop) {
                bytes -= e.getValue().body.length;
                i.remove();
            }
        }
    }

    private static boolean mentions(byte[] body, String id) {
        int n = id.length();
        for (int i = 0; i + n <= body.length; i++) {
            int k = 0;
            while (k < n && body[i + k] == id.charAt(k)) {
                k++;
            }
            if (k == n) {
                return true;
            }
        }
        return false;
    }
}
