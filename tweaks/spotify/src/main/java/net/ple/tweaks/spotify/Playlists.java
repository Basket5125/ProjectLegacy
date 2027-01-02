package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The "playlist4" service: YouTube's playlists to look at, and the user's own ones (with the list of lists,
 * "rootlist") kept on this phone, one file each: the name, then one item uri per line.
 */
final class Playlists {
    static final String TYPE = "vnd.spotify/playlist4";
    private static final java.util.regex.Pattern LIST =
            java.util.regex.Pattern.compile("^hm://playlist/user/([^/]+)/playlist/([0-9A-Za-z]{22})");
    private static final String ROOT = "rootlist";
    static final int ADD = 2;
    private static final int REMOVE = 3;
    static final int MOVE = 4;
    private static final int UPDATE_LIST = 6;

    private static final class Own {
        String name = "";
        byte[] picture;
        final List<String> uris = new ArrayList<String>();
    }

    private final Catalog catalog;
    private final File dir;
    private final Log log;

    Playlists(Catalog catalog, File dir, Log log) {
        this.catalog = catalog;
        this.dir = dir;
        this.log = log;
        dir.mkdirs();
    }

    private Mercury.Reply give(String id, Own o, Mercury m) throws IOException {
        int at = m.uri.indexOf("revision=");
        if (!"DIFF".equals(m.method) || at < 0) {
            return content(id, o, ROOT.equals(id));
        }
        String from = java.net.URLDecoder.decode(m.uri.substring(at + 9), "UTF-8");
        int end = from.indexOf('&');
        return diff(end < 0 ? from : from.substring(0, end), o);
    }

    /** True for YouTube's lists and those made on this phone. */
    boolean local(String uri) {
        java.util.regex.Matcher m = LIST.matcher(uri);
        return m.find() && (Catalog.OWNER.equals(m.group(1)) || file(m.group(2)).exists());
    }

    /** {@code path} is what follows "hm://playlist/": user/NAME/rootlist, user/NAME/playlist/ID[/changes], … */
    Mercury.Reply answer(String path, Mercury m) throws IOException {
        int q = path.indexOf('?');
        String[] p = (q < 0 ? path : path.substring(0, q)).split("/");
        if (p.length < 2 || !"user".equals(p[0])) {
            return Mercury.Reply.notFound();
        }
        boolean read = "GET".equals(m.method) || "HEAD".equals(m.method) || "DIFF".equals(m.method);
        if (p.length > 2 && ROOT.equals(p[2])) {
            return read ? give(ROOT, load(ROOT), m) : change(ROOT, m);
        }
        if (p.length > 3 && "playlist".equals(p[2])) {
            String id = p[3];
            if (!id.matches("[0-9A-Za-z]{22}")) {
                return Mercury.Reply.notFound();
            }
            if (!read) {
                // the app gives new lists their ids itself; only YouTube's own ones cannot be changed
                return Catalog.OWNER.equals(p[1]) ? new Mercury.Reply(403, null) : change(id, m);
            }
            if (file(id).exists()) {
                return give(id, load(id), m);
            }
            String youtube = catalog.store.get("p:" + Bytes.hex(Ids.unbase62(id)));
            return youtube.length() == 0 ? Mercury.Reply.notFound() : give(id, youtube(id, youtube), m);
        }
        if (p.length > 2 && p[2].endsWith("rootlist")) {
            return give("empty", new Own(), m);
        }
        return read ? Mercury.Reply.notFound() : create(p[1], m);
    }

    private Own youtube(String id, String playlist) throws IOException {
        Page p = catalog.playlist(playlist);
        Own o = new Own();
        o.name = p.title;
        o.picture = catalog.cover('p', Ids.unbase62(id), p.thumb);
        for (Song s : p.songs()) {
            o.uris.add("spotify:track:" + Ids.base62(Ids.track(s)));
        }
        return o;
    }

    /** {1 revision, 2 length, 3 {1 name, 3 picture}, 5 {1 position, 2 truncated, 3 {1 uri, 2 {}}, 4 {1 revision, 2 {1 name}, …}}}. */
    private Mercury.Reply content(String id, Own o, boolean decorate) throws IOException {
        Proto items = new Proto().num(1, 0).num(2, 0);
        for (String uri : o.uris) {
            items.msg(3, new Proto().str(1, uri).msg(2, new Proto()));
        }
        if (decorate) {
            for (String uri : o.uris) {
                String item = uri.substring(uri.lastIndexOf(':') + 1);
                Proto meta = new Proto();
                if (item.matches("[0-9A-Za-z]{22}")) {
                    Own list = null;
                    if (file(item).exists()) {
                        list = load(item);
                    }
                    if (list != null) {
                        meta.bytes(1, revision(list)).msg(2, new Proto().str(1, list.name)).num(3, list.uris.size());
                    } else {
                        String name = catalog.store.get("pn:" + item);
                        if (name.length() > 0) {
                            meta.msg(2, new Proto().str(1, name));
                        }
                    }
                }
                items.msg(4, meta);
            }
        }
        if (o.name.length() > 0) {
            catalog.store.put("pn:" + id, o.name);
        }
        Proto about = new Proto().str(1, o.name);
        if (o.picture != null) {
            about.bytes(3, o.picture);
        }
        return Mercury.Reply.ok(TYPE, new Proto().bytes(1, revision(o)).num(2, o.uris.size()).msg(3, about)
                .msg(5, items).build());
    }

    /** {u32 number, 20-byte hash}; the hash alone tells versions apart. */
    private static byte[] revision(Own o) {
        return Bytes.concat(Bytes.be32(1 + o.uris.size()), Ids.sha1(o.name + "\n" + o.uris));
    }

    /** A new list: the body holds its first changes; the answer is {1 uri, 2 revision}. */
    private Mercury.Reply create(String user, Mercury m) {
        byte[] gid = new byte[16];
        new java.security.SecureRandom().nextBytes(gid);
        gid[0] &= 0x7f; // 22 digits are enough for every 128-bit number, but keep clear of the edge
        String id = Ids.base62(gid);
        Own o = new Own();
        for (byte[] body : m.parts) {
            apply(o, body);
        }
        if (!save(id, o)) {
            return new Mercury.Reply(503, null);
        }
        return Mercury.Reply.ok(TYPE, new Proto().str(1, "spotify:user:" + user + ":playlist:" + id)
                .bytes(2, revision(o)).build());
    }

    private synchronized Mercury.Reply change(String id, Mercury m) throws IOException {
        Own o = load(id);
        for (byte[] body : m.parts) {
            byte[] base = Proto.parse(body).bytes(1);
            if (base != null && base.length > 3 && base[3] == 0 && base[2] == 0 && base[1] == 0 && base[0] == 0) {
                o = new Own(); // revision 0 is a list the app has just made, maybe sent a second time
            }
            apply(o, body);
        }
        if (!save(id, o)) {
            return new Mercury.Reply(503, null);
        }
        // {1 revision, 7 what the app does not have yet, 8 the revision after each delta}
        byte[] now = revision(o);
        Proto done = new Proto().bytes(1, now).msg(7, new Proto().bytes(1, now).bytes(3, now));
        for (byte[] body : m.parts) {
            for (int i = Proto.parse(body).all(2).size(); i > 0; i--) {
                done.bytes(8, now);
            }
        }
        return Mercury.Reply.ok(TYPE, done.build());
    }

    /**
     * From the revision the app has to the present one: {1 revision, 6 {1 from, 2 changes, 3 to}, 10 up to date}. A
     * revision holds the length of the list, which is enough to replace everything.
     */
    private static Mercury.Reply diff(String from, Own o) {
        byte[] now = revision(o);
        Proto p = new Proto().bytes(1, now).num(2, o.uris.size());
        int comma = from.indexOf(',');
        if (comma < 0) {
            return Mercury.Reply.notFound();
        }
        long number = Long.parseLong(from.substring(0, comma));
        byte[] old = Bytes.concat(Bytes.be32((int) number), Bytes.unhex(from.substring(comma + 1)));
        if (java.util.Arrays.equals(now, old)) {
            return Mercury.Reply.ok(TYPE, p.num(10, 1).build());
        }
        Proto diff = new Proto().bytes(1, old);
        if (number > 1) {
            diff.msg(2, new Proto().num(1, REMOVE).msg(3, new Proto().num(1, 0).num(2, number - 1)));
        }
        if (o.name.length() > 0) {
            diff.msg(2, new Proto().num(1, UPDATE_LIST)
                    .msg(6, new Proto().msg(1, new Proto().msg(1, new Proto().str(1, o.name)))));
        }
        if (!o.uris.isEmpty()) {
            Proto add = new Proto().num(1, 0);
            for (String uri : o.uris) {
                add.msg(2, new Proto().str(1, uri).msg(2, new Proto()));
            }
            diff.msg(2, new Proto().num(1, ADD).msg(2, add));
        }
        return Mercury.Reply.ok(TYPE, p.msg(6, diff.bytes(3, now)).build());
    }

    /** ListChanges {2 Delta {2 Op}}, or the ops alone {1 Op} when a list is created. */
    private void apply(Own o, byte[] body) {
        Proto.Msg changes = Proto.parse(body);
        for (byte[] delta : changes.all(2)) {
            for (byte[] op : Proto.parse(delta).all(2)) {
                op(o, Proto.parse(op));
            }
        }
        if (changes.all(2).isEmpty()) {
            for (byte[] op : changes.all(1)) {
                op(o, Proto.parse(op));
            }
        }
    }

    private void op(Own o, Proto.Msg op) {
        int kind = (int) op.num(1, 0);
        int size = o.uris.size();
        if (kind == ADD) {
            Proto.Msg a = op.msg(2);
            int at = a.num(4, 0) != 0 ? size : a.num(5, 0) != 0 ? 0 : within((int) a.num(1, size), size);
            for (byte[] item : a.all(2)) {
                o.uris.add(at++, Proto.parse(item).str(1));
            }
        } else if (kind == REMOVE) {
            Proto.Msg r = op.msg(3);
            if (r.num(7, 0) != 0) { // by key
                for (byte[] item : r.all(3)) {
                    o.uris.remove(Proto.parse(item).str(1));
                }
            } else {
                int from = within((int) r.num(1, 0), size);
                o.uris.subList(from, within(from + (int) r.num(2, 0), size)).clear();
            }
        } else if (kind == MOVE) {
            Proto.Msg v = op.msg(4);
            int from = within((int) v.num(1, 0), size);
            int end = within(from + (int) v.num(2, 0), size);
            int to = within((int) v.num(3, 0), size);
            List<String> moved = new ArrayList<String>(o.uris.subList(from, end));
            if (to < from || to >= end) {
                o.uris.subList(from, end).clear();
                o.uris.addAll(to >= end ? to - moved.size() : to, moved);
            }
        } else if (kind == UPDATE_LIST) {
            String name = op.msg(6).msg(1).msg(1).str(1);
            if (name.length() > 0) {
                o.name = name;
            }
        } else {
            log.debug("playlist change of kind " + kind + " left out");
        }
    }

    private static int within(int i, int size) {
        return Math.max(0, Math.min(size, i));
    }

    private File file(String id) {
        return new File(dir, id + ".txt");
    }

    private synchronized Own load(String id) {
        Own o = new Own();
        List<String> lines = new Lines(file(id)).read();
        if (!lines.isEmpty()) {
            o.name = lines.remove(0);
            o.uris.addAll(lines);
        }
        return o;
    }

    private synchronized boolean save(String id, Own o) {
        StringBuilder s = new StringBuilder(o.name.replace('\n', ' ')).append('\n');
        for (String uri : o.uris) {
            s.append(uri.replace('\n', ' ')).append('\n');
        }
        return new Lines(file(id)).write(s.toString());
    }
}
