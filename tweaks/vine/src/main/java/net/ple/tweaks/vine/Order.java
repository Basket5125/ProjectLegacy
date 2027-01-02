package net.ple.tweaks.vine;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Vine sorts its lists by the number of the post, the highest first, and keeps what it has loaded before. A Short has
 * no number that says when it was made, so in the lists with Shorts every video gets a number that says where it is in
 * the list. They are higher than all numbers of Vine, and a list loaded later goes above an earlier one.
 */
final class Order {
    private static final long FIRST = 2000000000000000000L;
    private static final long PLACES = 10000;
    private static final int KEEP = 3000;

    private final File file;
    private final Map<Long, String[]> known = new LinkedHashMap<Long, String[]>();
    private final Map<String, Long> numbers = new HashMap<String, Long>();
    private final Map<String, String> sources = new HashMap<String, String>();
    private final Map<String, Long> times = new HashMap<String, Long>();
    private int lines;

    Order(File file) {
        this.file = file;
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                for (String l = r.readLine(); l != null; l = r.readLine()) {
                    String[] p = l.split("\t");
                    if (p.length == 4 && p[0].matches("[0-9]{19}") && Ids.isHex(p[3])) {
                        remember(Long.parseLong(p[0]), p[1], p[2], p[3]);
                        lines++;
                    }
                }
            } finally {
                r.close();
            }
        } catch (IOException e) {
            // Nothing written down yet.
        }
    }

    /** Whether this list has ever been numbered here: then it has to go on like that, or it would stay below. */
    synchronized boolean has(String list) {
        return sources.containsKey(list);
    }

    /** The id of a number given out here, or null. */
    synchronized String hex(long number) {
        String[] p = known.get(number);
        return p == null ? null : p[2];
    }

    /**
     * Numbers a page of a list. {@code list} has neither tabs nor line breaks; {@code source} is where its videos come
     * from: after a change even the videos that were in the list before go to its top.
     */
    synchronized void number(String list, String source, int page, List<JSONObject> videos, List<String> ids, long seconds)
            throws JSONException {
        list = list.replaceAll("[\\t\\r\\n]", " ");
        source(list, source);
        Long time = times.get(list);
        if (page <= 1 || time == null) {
            time = time == null ? seconds : Math.max(seconds, time + 1);
            times.put(list, time);
        }
        StringBuilder fresh = new StringBuilder();
        for (int i = 0; i < videos.size(); i++) {
            String hex = ids.get(i);
            Long n = numbers.get(list + "\t" + hex);
            if (n == null) {
                n = FIRST + time * PLACES + PLACES - 1 - (page - 1) * 50L - i;
                while (known.containsKey(n)) {
                    n--;
                }
                remember(n, list, source, hex);
                fresh.append(n).append('\t').append(list).append('\t').append(source).append('\t').append(hex).append('\n');
                lines++;
            }
            JSONObject v = videos.get(i);
            v.put("postId", n).put("postIdStr", String.valueOf(n));
            if (v.optLong("myRepostId") != 0) {
                v.put("myRepostId", n);
            }
        }
        if (fresh.length() > 0) {
            write(fresh.toString());
        }
    }

    private void source(String list, String source) {
        if (source.equals(sources.put(list, source))) {
            return;
        }
        for (Iterator<String> i = numbers.keySet().iterator(); i.hasNext();) {
            if (i.next().startsWith(list + "\t")) {
                i.remove();
            }
        }
    }

    private void remember(long n, String list, String source, String hex) {
        source(list, source);
        known.put(n, new String[] {list, source, hex});
        numbers.put(list + "\t" + hex, n);
        long time = (n - FIRST) / PLACES;
        Long last = times.get(list);
        times.put(list, last == null ? time : Math.max(last, time));
        if (known.size() > KEEP) {
            Long oldest = known.keySet().iterator().next();
            String[] p = known.remove(oldest);
            if (oldest.equals(numbers.get(p[0] + "\t" + p[2]))) {
                numbers.remove(p[0] + "\t" + p[2]);
            }
        }
    }

    private void write(String fresh) {
        try {
            boolean all = lines > 2 * KEEP;
            Writer w = new OutputStreamWriter(new FileOutputStream(file, !all), "UTF-8");
            try {
                if (all) {
                    for (Map.Entry<Long, String[]> e : known.entrySet()) {
                        String[] p = e.getValue();
                        w.write(e.getKey() + "\t" + p[0] + "\t" + p[1] + "\t" + p[2] + "\n");
                    }
                    lines = known.size();
                } else {
                    w.write(fresh);
                }
            } finally {
                w.close();
            }
        } catch (IOException e) {
            // It is known until PLE stops.
        }
    }

    static List<String> ids(List<JSONObject> videos) {
        List<String> out = new ArrayList<String>();
        for (JSONObject v : videos) {
            out.add(v.optString("id"));
        }
        return out;
    }
}
