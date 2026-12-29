package net.ple.tweaks.spotify;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers what stands behind the ids that cannot hold a whole YouTube id (playlists, covers, names).
 * One "key TAB value" line per entry, appended as it comes and rewritten when it grows too long.
 */
final class Store {
    private static final int MAX = 6000;
    private final File file;
    private final LinkedHashMap<String, String> map = new LinkedHashMap<String, String>();

    Store(File file) {
        this.file = file;
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                for (String l = r.readLine(); l != null; l = r.readLine()) {
                    int t = l.indexOf('\t');
                    if (t > 0) {
                        put(l.substring(0, t), l.substring(t + 1), false);
                    }
                }
            } finally {
                r.close();
            }
        } catch (IOException e) {
            map.clear(); // first run, or unreadable: everything in it can be asked for again
        }
    }

    synchronized String get(String key) {
        String v = map.get(key);
        return v == null ? "" : v;
    }

    synchronized void put(String key, String value) {
        if (value.length() == 0 || value.equals(map.get(key))) {
            return;
        }
        String clean = value.replace('\n', ' ').replace('\r', ' ');
        put(key, clean, true);
    }

    private void put(String key, String value, boolean write) {
        map.remove(key);
        map.put(key, value);
        boolean trimmed = map.size() > MAX;
        if (trimmed) {
            java.util.Iterator<String> it = map.keySet().iterator();
            while (map.size() > MAX * 3 / 4) {
                it.next();
                it.remove();
            }
        }
        if (!write) {
            return;
        }
        try {
            FileOutputStream o = new FileOutputStream(file, !trimmed);
            try {
                if (trimmed) {
                    StringBuilder all = new StringBuilder();
                    for (Map.Entry<String, String> e : map.entrySet()) {
                        all.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
                    }
                    o.write(Bytes.utf8(all.toString()));
                } else {
                    o.write(Bytes.utf8(key + "\t" + value + "\n"));
                }
            } finally {
                o.close();
            }
        } catch (IOException e) {
            // no space: the entry still works until the restart
        }
    }
}
