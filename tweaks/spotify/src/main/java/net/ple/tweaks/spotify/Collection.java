package net.ple.tweaks.spotify;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * "Your Music" of this phone. The app sends changes as a list of items {1 type (0 track, 1 album, 2 artist), 2 gid,
 * 3 flag, 5 time added, 6 removed} and gets the whole list in the same form. One "type:gid TAB time" line per item.
 */
final class Collection {
    static final String TYPE = "vnd.spotify/collection-items";
    private final Lines file;
    private final Map<String, String> items = new LinkedHashMap<String, String>();

    Collection(File file) {
        this.file = new Lines(file);
        for (String l : this.file.read()) {
            int t = l.indexOf('\t');
            if (t > 0) {
                items.put(l.substring(0, t), l.substring(t + 1));
            }
        }
    }

    synchronized void change(byte[] body) {
        for (byte[] b : Proto.parse(body).all(1)) {
            Proto.Msg i = Proto.parse(b);
            String key = i.num(1, 0) + ":" + Bytes.hex(i.bytes(2));
            items.remove(key);
            if (i.num(6, 0) == 0) {
                items.put(key, String.valueOf(i.num(5, System.currentTimeMillis() / 1000)));
            }
        }
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, String> e : items.entrySet()) {
            s.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        file.write(s.toString());
    }

    synchronized byte[] all() {
        Proto p = new Proto();
        for (Map.Entry<String, String> e : items.entrySet()) {
            int c = e.getKey().indexOf(':');
            p.msg(1, new Proto().num(1, Integer.parseInt(e.getKey().substring(0, c)))
                    .bytes(2, Bytes.unhex(e.getKey().substring(c + 1))).num(5, Long.parseLong(e.getValue())).num(6, 0));
        }
        return p.build();
    }

    /** Changes with the contents, so the app can tell whether its copy is current. */
    synchronized String etag() {
        return Bytes.hex(Ids.sha1(items.toString())).substring(0, 16);
    }
}
