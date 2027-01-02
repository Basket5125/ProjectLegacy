package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The user's Spotify account as the source of everything but the sound. What Spotify answers is turned into the same
 * songs, items and pages the rest of the tweak is made for; the sound of a song comes from {@link Match}. Only
 * the songs of the user's own playlists can be changed.
 */
final class Spotify {
    /** Tells the user something that leads to a page. */
    interface Notice {
        void show(String title, String text, String url);
    }

    private static final String PARTNER = "https://api-partner.spotify.com/pathfinder/v2/query";
    /** The web player's questions are known to Spotify by these numbers. */
    private static final String SEARCH = "eef7cc54888d91bdd6802623477873caa3948ae173a0c34fd86827b267e94c03";
    private static final String ARTIST_PAGE = "9f8134ef565e78621f1e1793555bd6633c5ac144ae0f89604ed3ae3f80b3c8e6";
    private static final String META = "/extended-metadata/v0/extended-metadata";
    private static final String LISTS = "/playlist/v2/playlist/";
    private static final String PROTO = "application/x-protobuf";
    private static final String JSON = "application/json";
    static final int ARTIST = 8;
    static final int ALBUM = 9;
    static final int TRACK = 10;
    private static final int BATCH = 150;
    private static final int MAX_RELEASES = 60;
    private static final long PAUSE_MS = 20000L;
    private static final long HOME_MS = 30 * 60 * 1000L;
    /** An older copy of the start page is not worth showing. */
    private static final long OLD_MS = 7 * 24 * 3600 * 1000L;
    /** Questions about metadata on their way at the same time; what comes meanwhile goes into one question. */
    private static final int ASKING = 2;
    final Account account;
    private final Store store;
    private final String country;
    private final Notice notice;
    private final Log log;
    private final Map<String, Proto.Msg> known = memory(4000);
    private final Map<String, String> names = memory(200);
    private final Map<String, Page> pages = memory(30);
    /** Songs of search answers: enough to find their sound, before Spotify tells everything about them. */
    private final Map<String, Song> seen = memory(300);
    private final LinkedHashMap<String, Flight> waiting = new LinkedHashMap<String, Flight>();
    private final Map<String, Flight> flying = new HashMap<String, Flight>();
    private int questions;
    private final Lines homeFile;
    private final Object homeLock = new Object();
    private List<Page.Section> shelves;
    private long shelvesAt;
    private boolean refreshing;
    private final Object linking = new Object();
    private Link link;
    private boolean closed;
    private long failed;
    private boolean asking;

    Spotify(Account account, Store store, String country, File home, Notice notice, Log log) {
        this.account = account;
        this.store = store;
        this.country = country;
        this.homeFile = new Lines(home);
        this.notice = notice;
        this.log = log;
    }

    private static <V> Map<String, V> memory(final int max) {
        return Collections.synchronizedMap(new LinkedHashMap<String, V>(16, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        });
    }

    // ------------------------------------------------------------------ account

    boolean ready() {
        return account.signedIn();
    }

    /** Shows a code to allow PLE on Spotify's page, unless that was done or is going on. */
    synchronized void signIn() {
        if (asking || account.signedIn()) {
            return;
        }
        asking = true;
        Thread t = new Thread("spotify-sign-in") {
            @Override
            public void run() {
                try {
                    Account.Code c = account.askForCode();
                    notice.show("Spotify code: " + c.code, "Type it on spotify.com/pair, on any device where you are "
                            + "signed in to Spotify.", c.address);
                    boolean done = account.await(c);
                    if (done) {
                        forgetHome();
                    }
                    notice.show(done ? "Your Spotify account is connected" : "The Spotify code ran out",
                            done ? "Close Spotify and open it again." : "Open Spotify to get a new one.", c.address);
                } catch (IOException e) {
                    log.info("sign-in to Spotify: " + e.getMessage());
                } catch (InterruptedException e) {
                    log.debug("sign-in to Spotify stopped");
                } finally {
                    synchronized (Spotify.this) {
                        asking = false;
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    /** The tweak is being turned off or replaced. */
    void close() {
        synchronized (linking) {
            closed = true;
            if (link != null) {
                link.close();
            }
        }
    }

    private Link link() throws IOException {
        synchronized (linking) {
            if (closed) {
                throw new IOException("the tweak is off");
            }
            if (link == null || !link.isOpen()) {
                if (System.currentTimeMillis() - failed < PAUSE_MS) {
                    throw new IOException("no connection to Spotify");
                }
                for (int attempt = 1;; attempt++) {
                    try {
                        link = Link.open(account, log);
                        break;
                    } catch (IOException e) {
                        // one of Spotify's many servers hangs up now and then; the next one answers
                        if (attempt == 3) {
                            failed = System.currentTimeMillis();
                            throw e;
                        }
                    }
                }
                account.user(link.user);
            }
            return link;
        }
    }

    /** Passes a question of the app on as it is. */
    Mercury.Reply relay(String method, String uri) throws IOException {
        Mercury.Reply r;
        Link l = link();
        try {
            r = l.request(method, uri, null);
        } catch (IOException e) {
            l.close(); // the phone changed its network, or Spotify hung up
            r = link().request(method, uri, null);
        }
        int list = uri.indexOf("/playlist/", "hm://playlist/user/".length());
        if (r.status == 200 || list < 0 || !uri.substring(list + 10).matches("[0-9A-Za-z]{22}(\\?.*)?")) {
            return r;
        }
        // lists Spotify makes for somebody, like "Your All-Time Top Songs", are only at the new address
        Web.Answer a = account.call("GET", LISTS + uri.substring(list + 10, list + 32), PROTO, null, null);
        return a.status == 200 ? Mercury.Reply.ok(Playlists.TYPE, a.body) : r;
    }

    /**
     * Songs added to, taken out of or moved in a playlist of the account. Everything else, and songs Spotify does not
     * know, stays out.
     */
    Mercury.Reply change(String id, List<byte[]> bodies) throws IOException {
        Mercury.Reply last = new Mercury.Reply(403, null);
        for (byte[] body : bodies) {
            if (!songsOnly(body)) {
                return new Mercury.Reply(403, null);
            }
            Web.Answer a = account.call("POST", LISTS + id + "/changes", PROTO, PROTO, body);
            log.debug("change of a playlist: " + a.status);
            last = a.status == 200 ? Mercury.Reply.ok(Playlists.TYPE, a.body) : new Mercury.Reply(a.status, null);
            if (a.status != 200) {
                break;
            }
        }
        return last;
    }

    /** ListChanges {1 revision, 2 Delta {2 Op {1 kind, 2 Add {2 Item {1 uri}}, …}}} that change nothing but the songs of a list. */
    static boolean songsOnly(byte[] body) {
        Proto.Msg changes = Proto.parse(body);
        int ops = 0;
        for (byte[] delta : changes.all(2)) {
            for (byte[] b : Proto.parse(delta).all(2)) {
                Proto.Msg op = Proto.parse(b);
                long kind = op.num(1, 0);
                ops++;
                if (kind < Playlists.ADD || kind > Playlists.MOVE) {
                    return false;
                }
                for (byte[] item : kind == Playlists.ADD ? op.msg(2).all(2) : new ArrayList<byte[]>()) {
                    String uri = Proto.parse(item).str(1);
                    if (!uri.startsWith("spotify:track:") || !mine(uri)) {
                        return false;
                    }
                }
            }
        }
        return ops > 0 && changes.bytes(1) != null;
    }

    /** What the app keeps of an artist, without asking for the albums. */
    Proto artistEntry(byte[] gid) throws IOException {
        Proto.Msg a = one(ARTIST, gid);
        if (a == null) {
            return null;
        }
        Proto p = new Proto().bytes(1, gid).str(2, a.str(2));
        Proto top = new Proto().str(1, "SE");
        for (byte[] t : a.msg(4).all(2)) {
            top.bytes(2, t);
        }
        p.msg(4, top);
        for (int field = 5; field <= 8; field++) {
            for (byte[] group : a.all(field)) {
                p.bytes(field, group);
            }
        }
        for (byte[] image : a.msg(17).all(1)) {
            p.bytes(11, image);
        }
        return a.bytes(17) == null ? p : p.bytes(17, a.bytes(17));
    }

    /** The name people see instead of the user's name for signing in. */
    String displayName(String user) throws IOException {
        String name = names.get(user);
        if (name == null) {
            Web.Answer a = account.call("GET", "/user-profile-view/v3/profile/"
                    + java.net.URLEncoder.encode(user, "UTF-8") + "?playlist_limit=0&artist_limit=0", JSON, null, null);
            try {
                name = a.status == 200 ? text(new JSONObject(Bytes.utf8(a.body)), "name") : "";
            } catch (JSONException e) {
                name = "";
            }
            names.put(user, name);
        }
        return name;
    }

    /** The name of the account; the first time it needs the connection. */
    String user() {
        if (account.user().length() == 0) {
            try {
                link();
            } catch (IOException e) {
                log.info("Spotify: " + e.getMessage());
            }
        }
        return account.user();
    }

    private JSONObject get(String uri) throws IOException, JSONException {
        Mercury.Reply r = relay("GET", uri);
        if (r.status != 200 || r.parts.isEmpty()) {
            throw new IOException("Spotify answered " + r.status + " to " + uri);
        }
        return new JSONObject(Bytes.utf8(r.parts.get(0)));
    }

    /** Nearly half of a search answer; an old phone needs long to take it apart. */
    private static final String[] UNUSED = {"podcasts", "episodes", "users", "genres", "topResultsV2"};

    /** JSON text without what is in the objects of these names. */
    static byte[] without(byte[] json, String... names) {
        byte[][] starts = new byte[names.length][];
        for (int n = 0; n < names.length; n++) {
            starts[n] = Bytes.utf8("\"" + names[n] + "\":{");
        }
        byte[] out = new byte[json.length];
        int size = 0;
        int from = 0;
        for (int i = 0; i < json.length; i++) {
            if (json[i] != '"') {
                continue;
            }
            for (byte[] start : starts) {
                if (!startsWith(json, i, start)) {
                    continue;
                }
                int end = objectEnd(json, i + start.length - 1);
                if (end < 0) {
                    return json; // not whole
                }
                int length = i + start.length - from;
                System.arraycopy(json, from, out, size, length);
                size += length;
                from = end;
                i = end;
                break;
            }
        }
        System.arraycopy(json, from, out, size, json.length - from);
        return Bytes.slice(out, 0, size + json.length - from);
    }

    private static boolean startsWith(byte[] b, int at, byte[] start) {
        if (at + start.length > b.length) {
            return false;
        }
        for (int i = 1; i < start.length; i++) {
            if (b[at + i] != start[i]) {
                return false;
            }
        }
        return true;
    }

    /** Where the object that begins at {@code at} has its closing bracket, or -1. */
    private static int objectEnd(byte[] b, int at) {
        int depth = 0;
        boolean text = false;
        for (int i = at; i < b.length; i++) {
            byte c = b[i];
            if (text) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    text = false;
                }
            } else if (c == '"') {
                text = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private JSONObject ask(String name, String hash, JSONObject variables) throws IOException, JSONException {
        JSONObject q = new JSONObject().put("operationName", name).put("variables", variables).put("extensions",
                new JSONObject().put("persistedQuery", new JSONObject().put("version", 1).put("sha256Hash", hash)));
        Web.Answer a = account.call("POST", PARTNER, JSON, JSON, Bytes.utf8(q.toString()));
        JSONObject data = a.status == 200 ? new JSONObject(Bytes.utf8(without(a.body, UNUSED))).optJSONObject("data")
                : null;
        if (data == null) {
            throw new IOException("Spotify answered " + a.status + " to " + name);
        }
        return data;
    }

    // ------------------------------------------------------------------ metadata

    private static String uri(int kind, byte[] gid) {
        return (kind == TRACK ? "spotify:track:" : kind == ALBUM ? "spotify:album:" : "spotify:artist:")
                + Ids.base62(gid);
    }

    /** Asks for everything of the list that is not known yet, many at once. */
    void load(int kind, List<byte[]> gids) throws IOException {
        List<Flight> mine = new ArrayList<Flight>();
        synchronized (waiting) {
            for (byte[] g : gids) {
                String u = uri(kind, g);
                if (known.containsKey(u)) {
                    continue;
                }
                Flight f = flying.containsKey(u) ? flying.get(u) : waiting.get(u);
                if (f == null) {
                    f = new Flight(u, kind);
                    waiting.put(u, f);
                }
                mine.add(f);
            }
        }
        for (Flight f : mine) {
            while (true) {
                List<Flight> batch = new ArrayList<Flight>();
                synchronized (waiting) {
                    while (!f.done && (questions >= ASKING || !waiting.containsKey(f.uri))) {
                        try {
                            waiting.wait();
                        } catch (InterruptedException e) {
                            throw new IOException("interrupted");
                        }
                    }
                    if (f.done) {
                        break;
                    }
                    // this thread asks, also for what the others wait for
                    waiting.remove(f.uri);
                    batch.add(f);
                    for (Flight other : new ArrayList<Flight>(waiting.values())) {
                        if (batch.size() < BATCH) {
                            waiting.remove(other.uri);
                            batch.add(other);
                        }
                    }
                    for (Flight b : batch) {
                        flying.put(b.uri, b);
                    }
                    questions++;
                }
                fly(batch);
            }
            if (f.failed != null) {
                throw new IOException(f.failed);
            }
        }
    }

    /** Something Spotify is or will be asked about. */
    private static final class Flight {
        final String uri;
        final int kind;
        boolean done;
        String failed;

        Flight(String uri, int kind) {
            this.uri = uri;
            this.kind = kind;
        }
    }

    private void fly(List<Flight> batch) {
        String failed = "the question about metadata broke off";
        try {
            metadata(batch);
            failed = null;
        } catch (IOException e) {
            failed = String.valueOf(e.getMessage());
        } finally {
            synchronized (waiting) {
                questions--;
                for (Flight f : batch) {
                    f.done = true;
                    f.failed = failed;
                    flying.remove(f.uri);
                }
                waiting.notifyAll();
            }
        }
    }

    private void metadata(List<Flight> batch) throws IOException {
        Proto q = new Proto().msg(1, new Proto().str(1, country).str(2, "premium"));
        for (Flight f : batch) {
            q.msg(2, new Proto().str(1, f.uri).msg(2, new Proto().num(1, f.kind)));
        }
        Web.Answer a = account.call("POST", META, PROTO, PROTO, q.build());
        if (a.status != 200) {
            throw new IOException("Spotify answered " + a.status + " about metadata");
        }
        for (byte[] list : Proto.parse(a.body).all(2)) {
            for (byte[] one : Proto.parse(list).all(3)) {
                Proto.Msg e = Proto.parse(one);
                byte[] value = e.msg(3).bytes(2);
                if (value != null) {
                    known.put(e.str(2), Proto.parse(value));
                }
            }
        }
    }

    private Proto.Msg one(int kind, byte[] gid) throws IOException {
        load(kind, Collections.singletonList(gid));
        return known.get(uri(kind, gid));
    }

    private static String picture(Proto.Msg group) {
        String best = "";
        for (byte[] b : group.all(1)) {
            Proto.Msg i = Proto.parse(b);
            if (i.bytes(1) != null && (best.length() == 0 || i.num(2, 0) == 0)) {
                best = "https://i.scdn.co/image/" + Bytes.hex(i.bytes(1));
            }
        }
        return best;
    }

    private static String names(List<byte[]> artists) {
        StringBuilder s = new StringBuilder();
        for (byte[] a : artists) {
            s.append(s.length() > 0 ? ", " : "").append(Proto.parse(a).str(2));
        }
        return s.toString();
    }

    /** The app keeps the name of an artist by the id, so each one goes to it alone. */
    private static List<byte[]> heads(List<byte[]> artists) {
        List<byte[]> r = new ArrayList<byte[]>();
        for (byte[] b : artists) {
            Proto.Msg a = Proto.parse(b);
            if (a.bytes(1) != null) {
                r.add(new Proto().bytes(1, a.bytes(1)).str(2, a.str(2)).build());
            }
        }
        return r;
    }

    private static long signed(Proto.Msg m, int field) {
        long v = m.num(field, 0);
        return v >>> 1 ^ -(v & 1);
    }

    private static Song song(Proto.Msg t) {
        Song s = new Song("", t.str(2), names(t.all(4)));
        Proto.Msg album = t.msg(3);
        s.gid = t.bytes(1);
        s.albumGid = album.bytes(1);
        s.artists = heads(t.all(4));
        s.albumArtists = heads(album.all(3));
        s.artistGid = t.msg(4).bytes(1);
        s.album = album.str(2);
        s.durationSec = (int) ((signed(t, 7) + 500) / 1000);
        s.thumb = picture(album.msg(17));
        return s.gid == null || s.albumGid == null || s.artistGid == null ? null : s;
    }

    /** A song, or null when Spotify does not have it. */
    Song song(byte[] gid) throws IOException {
        Proto.Msg t = one(TRACK, gid);
        return t == null ? null : song(t);
    }

    /** Title, artist and length, from the last searches when it was there; for more see {@link #song(byte[])}. */
    Song outline(byte[] gid) throws IOException {
        Song s = known.containsKey(uri(TRACK, gid)) ? null : seen.get(uri(TRACK, gid));
        return s != null ? s : song(gid);
    }

    List<Song> songs(List<byte[]> gids) throws IOException {
        load(TRACK, gids);
        List<Song> r = new ArrayList<Song>();
        for (byte[] g : gids) {
            Proto.Msg t = known.get(uri(TRACK, g));
            Song s = t == null ? null : song(t);
            if (s != null) {
                r.add(s);
            }
        }
        return r;
    }

    private static List<byte[]> tracksOf(Proto.Msg album) {
        List<byte[]> r = new ArrayList<byte[]>();
        for (byte[] disc : album.all(11)) {
            for (byte[] t : Proto.parse(disc).all(3)) {
                if (Proto.parse(t).bytes(1) != null) {
                    r.add(Proto.parse(t).bytes(1));
                }
            }
        }
        return r;
    }

    /** An album with its songs, or null. */
    Page album(byte[] gid) throws IOException {
        Page p = cover(gid);
        if (p != null) {
            list(p, songs(tracks(gid)));
        }
        return p;
    }

    /** The ids of the songs of an album. */
    List<byte[]> tracks(byte[] album) throws IOException {
        Proto.Msg a = one(ALBUM, album);
        return a == null ? new ArrayList<byte[]>() : tracksOf(a);
    }

    /** An album without its songs, or null. */
    Page cover(byte[] gid) throws IOException {
        Proto.Msg a = one(ALBUM, gid);
        if (a == null) {
            return null;
        }
        Page p = new Page();
        p.title = a.str(2);
        p.artist = names(a.all(3));
        p.artists = heads(a.all(3));
        p.artistGid = a.msg(3).bytes(1);
        p.thumb = picture(a.msg(17));
        p.subtitle = String.valueOf(signed(a.msg(6), 1));
        return p;
    }

    private static void list(Page p, List<Song> songs) {
        Page.Section s = new Page.Section();
        for (Song x : songs) {
            s.items.add(Item.ofSong(x));
        }
        p.sections.add(s);
    }

    private static Item release(byte[] gid, Proto.Msg a) {
        Item i = new Item();
        i.type = Item.ALBUM;
        i.gid = gid;
        i.title = a.str(2);
        i.thumb = picture(a.msg(17));
        i.subtitle = "Album • " + names(a.all(3)) + " • " + signed(a.msg(6), 1);
        i.count = tracksOf(a).size();
        return i;
    }

    /** Sections of an artist's page, by these titles. */
    static final String[] GROUPS = {"Albums", "Singles", "Compilations", "Appears on"};

    /** Name, picture, popular songs and releases; text, related artists and play counts when Spotify tells them. */
    Page artist(byte[] gid) throws IOException {
        String key = uri(ARTIST, gid);
        Page p = pages.get(key);
        if (p != null) {
            return p;
        }
        Proto.Msg a = one(ARTIST, gid);
        if (a == null) {
            return null;
        }
        p = new Page();
        p.title = a.str(2);
        p.thumb = picture(a.msg(17));
        List<byte[]> top = new ArrayList<byte[]>();
        for (byte[] t : a.msg(4).all(2)) {
            if (top.size() < 10) {
                top.add(Proto.parse(t).bytes(1));
            }
        }
        list(p, songs(top));
        List<List<byte[]>> groups = new ArrayList<List<byte[]>>();
        List<byte[]> all = new ArrayList<byte[]>();
        for (int field = 5; field <= 8; field++) {
            List<byte[]> group = new ArrayList<byte[]>();
            for (byte[] g : a.all(field)) {
                byte[] album = Proto.parse(g).msg(1).bytes(1); // the first of several editions
                if (album != null && group.size() < MAX_RELEASES) {
                    group.add(album);
                }
            }
            groups.add(group);
            all.addAll(group);
        }
        load(ALBUM, all);
        for (int n = 0; n < GROUPS.length; n++) {
            Page.Section s = new Page.Section();
            s.title = GROUPS[n];
            s.style = Page.Section.CAROUSEL;
            for (byte[] g : groups.get(n)) {
                Proto.Msg album = known.get(uri(ALBUM, g));
                if (album != null) {
                    s.items.add(release(g, album));
                }
            }
            p.sections.add(s);
        }
        try {
            more(p, key);
            pages.put(key, p);
        } catch (IOException e) {
            log.info("artist page: " + e.getMessage());
        } catch (JSONException e) {
            log.info("artist page: " + e.getMessage());
        }
        return p;
    }

    private void more(Page p, String uri) throws IOException, JSONException {
        JSONObject o = ask("queryArtistOverview", ARTIST_PAGE, new JSONObject().put("uri", uri).put("locale", "")
                .put("preReleaseV2", false)).optJSONObject("artistUnion");
        if (o == null) {
            return;
        }
        p.description = text(at(o, "profile", "biography"), "text").replaceAll("<[^>]*>", "")
                .replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"");
        for (JSONObject t : items(at(o, "discography", "topTracks"))) {
            JSONObject track = at(t, "track");
            p.plays.put(text(track, "uri"), (long) track.optDouble("playcount", 0));
        }
        Page.Section related = new Page.Section();
        related.style = Page.Section.CAROUSEL;
        for (JSONObject a : items(at(o, "relatedContent", "relatedArtists"))) {
            add(related.items, artistItem(a));
        }
        p.sections.add(related);
    }

    // ------------------------------------------------------------------ lists

    private static byte[] gid(String uri) {
        String id = uri.substring(uri.lastIndexOf(':') + 1);
        return id.matches("[0-9A-Za-z]{22}") ? Ids.unbase62(id) : null;
    }

    /** True for what belongs to Spotify, not to YouTube. Artists of both look alike; those are tried here first. */
    static boolean mine(String uri) {
        if (!uri.matches("spotify:(track|album|artist|playlist|user:[^:]+:playlist):[0-9A-Za-z]{22}")
                || uri.startsWith("spotify:user:" + Catalog.OWNER + ":")) {
            return false;
        }
        return !Ids.own(gid(uri));
    }

    /** The songs of an album, artist, playlist or song. */
    List<Song> songsOf(String uri) throws IOException, JSONException {
        byte[] g = gid(uri);
        List<Song> none = new ArrayList<Song>();
        if (uri.startsWith("spotify:track:")) {
            return songs(Collections.singletonList(g));
        }
        if (uri.startsWith("spotify:album:")) {
            Page p = album(g);
            return p == null ? none : p.songs();
        }
        if (uri.startsWith("spotify:artist:")) {
            Page p = artist(g);
            return p == null ? none : p.songs();
        }
        return playlist(Ids.base62(g)).songs();
    }

    /** A playlist with its first 500 songs. */
    Page playlist(String id) throws IOException, JSONException {
        JSONObject o = get("hm://context-resolve/v1/spotify:playlist:" + id);
        JSONObject about = o.optJSONObject("metadata");
        Page p = new Page();
        p.title = text(about, "context_description");
        p.thumb = text(about, "image_url");
        List<byte[]> gids = new ArrayList<byte[]>();
        JSONArray parts = o.optJSONArray("pages");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            JSONArray tracks = parts.getJSONObject(i).optJSONArray("tracks");
            for (int n = 0; tracks != null && n < tracks.length() && gids.size() < 500; n++) {
                String uri = tracks.getJSONObject(n).optString("uri");
                if (uri.startsWith("spotify:track:") && gid(uri) != null) {
                    gids.add(gid(uri));
                }
            }
        }
        list(p, songs(gids));
        return p;
    }

    /** What Spotify plays after a song, or the radio of an album, artist or playlist. */
    List<Song> radio(String seed, long salt) throws IOException, JSONException {
        String key = "radio " + seed + " " + salt + " " + System.currentTimeMillis() / HOME_MS;
        Page before = pages.get(key);
        if (before != null) {
            return before.songs();
        }
        String[] p = seed.split(":");
        JSONObject o = get("hm://radio-apollo/v3/tracks/spotify:station:" + p[p.length - 2] + ":" + p[p.length - 1]
                + "?autoplay=true&count=50&salt=" + salt % 1000000);
        List<Song> songs = stationSongs(o.optJSONArray("tracks"));
        Page page = new Page();
        list(page, songs);
        if (salt == 0) {
            pages.put(key, page);
        }
        return songs;
    }

    /** The songs as the station itself tells them: all a queue needs, without asking about each one. */
    static List<Song> stationSongs(JSONArray tracks) throws JSONException {
        List<Song> r = new ArrayList<Song>();
        for (int i = 0; tracks != null && i < tracks.length(); i++) {
            JSONObject t = tracks.getJSONObject(i);
            JSONObject about = at(t, "metadata");
            if (!text(t, "uri").startsWith("spotify:track:")) {
                continue;
            }
            Song s = new Song("", text(about, "title"), text(about, "artist_name"));
            s.gid = gid(text(t, "uri"));
            s.albumGid = gid(text(t, "album_uri"));
            s.artistGid = gid(text(t, "artist_uri"));
            s.album = text(about, "album_title");
            s.thumb = address(text(about, "image_url"));
            if (s.gid != null && s.albumGid != null && s.artistGid != null) {
                r.add(s);
            }
        }
        return r;
    }

    /** Asks about the songs of a queue and their albums at once; the app does it one by one. */
    void loadAll(List<Song> songs) throws IOException {
        List<byte[]> tracks = new ArrayList<byte[]>();
        List<byte[]> albums = new ArrayList<byte[]>();
        for (Song s : songs) {
            if (s.gid != null) {
                tracks.add(s.gid);
                albums.add(s.albumGid);
            }
        }
        load(TRACK, tracks);
        load(ALBUM, albums);
    }

    /** Stations Spotify recommends, as {@link Radio#all} lists them. */
    JSONArray stations(Catalog catalog) throws IOException, JSONException {
        JSONArray r = new JSONArray();
        JSONArray all = get("hm://radio-apollo/v3/all?language=en").optJSONArray("recommended_stations");
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject s = all.getJSONObject(i);
            String uri = owned(text(s, "titleUri"));
            if (mine(uri)) {
                r.put(new JSONObject().put("id", uri).put("title", text(s, "title")).put("titleUri", uri)
                        .put("subtitle", "").put("subtitleUri", "")
                        .put("imageUri", Backend.image(catalog.cover('r', gid(uri), text(s, "imageUri"))))
                        .put("seeds", new JSONArray().put(uri)));
            }
        }
        return r;
    }

    /** Songs, albums, artists and playlists for a text, in this order in the page. */
    Page search(String text, int limit) throws IOException, JSONException {
        String key = "search " + limit + " " + text;
        Page p = pages.get(key);
        if (p != null) {
            return p;
        }
        JSONObject o = at(ask("searchDesktop", SEARCH, new JSONObject().put("searchTerm", text).put("offset", 0)
                .put("limit", limit).put("numberOfTopResults", 1).put("includeAudiobooks", false)
                .put("includeArtistHasConcertsField", false).put("includePreReleases", false)
                .put("includeAuthors", false)), "searchV2");
        if (o.length() == 0) {
            throw new IOException("Spotify's search has changed");
        }
        p = new Page();
        Page.Section s = new Page.Section();
        for (JSONObject t : items(at(o, "tracksV2"))) {
            Item i = trackItem(at(t, "item", "data"));
            add(s.items, i);
            if (i != null) {
                seen.put(uri(TRACK, i.song.gid), i.song);
            }
        }
        for (JSONObject a : items(at(o, "albumsV2"))) {
            add(s.items, albumItem(at(a, "data")));
        }
        for (JSONObject a : items(at(o, "artists"))) {
            add(s.items, artistItem(at(a, "data")));
        }
        for (JSONObject a : items(at(o, "playlists"))) {
            add(s.items, playlistItem(at(a, "data")));
        }
        p.sections.add(s);
        pages.put(key, p);
        return p;
    }

    private static void add(List<Item> to, Item i) {
        if (i != null) {
            to.add(i);
        }
    }

    private static String artists(JSONObject o) throws JSONException {
        StringBuilder s = new StringBuilder();
        for (JSONObject a : items(at(o, "artists"))) {
            s.append(s.length() > 0 ? ", " : "").append(text(at(a, "profile"), "name"));
        }
        return s.toString();
    }

    private static Item trackItem(JSONObject t) throws JSONException {
        JSONObject album = at(t, "albumOfTrack");
        List<JSONObject> artists = items(at(t, "artists"));
        Song s = new Song("", text(t, "name"), artists(t));
        s.gid = gid(text(t, "uri"));
        s.albumGid = gid(text(album, "uri"));
        s.artistGid = artists.isEmpty() ? null : gid(text(artists.get(0), "uri"));
        List<byte[]> each = new ArrayList<byte[]>();
        for (JSONObject a : artists) {
            byte[] id = gid(text(a, "uri"));
            if (id != null) {
                each.add(new Proto().bytes(1, id).str(2, text(at(a, "profile"), "name")).build());
            }
        }
        s.artists = each;
        s.album = text(album, "name");
        s.durationSec = (at(t, "duration").optInt("totalMilliseconds") + 500) / 1000;
        s.thumb = source(at(album, "coverArt"));
        return s.gid == null || s.albumGid == null || s.artistGid == null ? null : Item.ofSong(s);
    }

    private static Item albumItem(JSONObject a) throws JSONException {
        Item i = item(Item.ALBUM, a);
        if (i != null) {
            i.thumb = source(at(a, "coverArt"));
            List<JSONObject> artists = items(at(a, "artists"));
            i.artistGid = artists.isEmpty() ? null : gid(text(artists.get(0), "uri"));
            i.artistName = artists.isEmpty() ? "" : text(at(artists.get(0), "profile"), "name");
            i.subtitle = "Album • " + artists(a) + " • " + at(a, "date").optInt("year");
        }
        return i;
    }

    private static Item artistItem(JSONObject a) throws JSONException {
        Item i = item(Item.ARTIST, a);
        if (i != null) {
            i.title = text(at(a, "profile"), "name");
            i.thumb = source(at(a, "visuals", "avatarImage"));
        }
        return i;
    }

    private static Item playlistItem(JSONObject a) throws JSONException {
        Item i = item(Item.PLAYLIST, a);
        if (i != null) {
            JSONObject owner = at(a, "ownerV2", "data");
            List<JSONObject> images = items(at(a, "images"));
            i.owner = text(owner, "username").length() > 0 ? text(owner, "username") : "spotify";
            i.subtitle = text(owner, "name");
            i.thumb = images.isEmpty() ? "" : source(images.get(0));
        }
        return i;
    }

    private static Item item(int type, JSONObject o) {
        Item i = new Item();
        i.type = type;
        i.gid = gid(text(o, "uri"));
        i.title = text(o, "name");
        return i.gid == null ? null : i;
    }

    /** The address of the picture that is nearest to 300 pixels. */
    private static String source(JSONObject image) throws JSONException {
        JSONArray a = image.optJSONArray("sources");
        String best = "";
        int off = Integer.MAX_VALUE;
        for (int i = 0; a != null && i < a.length(); i++) {
            int d = Math.abs(a.getJSONObject(i).optInt("width", 300) - 300);
            if (d < off) {
                off = d;
                best = text(a.getJSONObject(i), "url");
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ home and charts

    /** The shelves of the account's start page: playlists, albums and artists. */
    List<Page.Section> home() throws IOException, JSONException {
        synchronized (homeLock) {
            if (shelves == null) {
                readHome();
            }
            long age = System.currentTimeMillis() - shelvesAt;
            if (shelves != null && age < OLD_MS) {
                if (age > HOME_MS) {
                    refreshHome();
                }
                return shelves;
            }
        }
        return askHome();
    }

    private void refreshHome() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        Thread t = new Thread("spotify-home") {
            @Override
            public void run() {
                try {
                    askHome();
                } catch (IOException e) {
                    log.debug("start page: " + e.getMessage());
                } catch (JSONException e) {
                    log.debug("start page: " + e.getMessage());
                } finally {
                    synchronized (homeLock) {
                        refreshing = false;
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private void readHome() {
        List<String> lines = homeFile.read();
        try {
            if (lines.size() > 1) {
                shelves = saved(new JSONArray(lines.get(1)));
                shelvesAt = Long.parseLong(lines.get(0));
            }
        } catch (JSONException e) {
            log.debug("the kept start page is unreadable");
        } catch (NumberFormatException e) {
            shelves = null;
        }
    }

    /** Another account has another start page. */
    void forgetHome() {
        synchronized (homeLock) {
            shelves = null;
            shelvesAt = 0;
            homeFile.write("");
        }
    }

    static JSONArray save(List<Page.Section> shelves) throws JSONException {
        JSONArray r = new JSONArray();
        for (Page.Section s : shelves) {
            JSONArray items = new JSONArray();
            for (Item i : s.items) {
                items.put(new JSONArray().put(i.type).put(Bytes.hex(i.gid)).put(i.title).put(i.subtitle).put(i.thumb)
                        .put(i.owner));
            }
            r.put(new JSONArray().put(s.title).put(items));
        }
        return r;
    }

    static List<Page.Section> saved(JSONArray shelves) throws JSONException {
        List<Page.Section> r = new ArrayList<Page.Section>();
        for (int n = 0; n < shelves.length(); n++) {
            Page.Section s = new Page.Section();
            s.title = shelves.getJSONArray(n).getString(0);
            JSONArray items = shelves.getJSONArray(n).getJSONArray(1);
            for (int k = 0; k < items.length(); k++) {
                JSONArray o = items.getJSONArray(k);
                Item i = new Item();
                i.type = o.getInt(0);
                i.gid = Bytes.unhex(o.getString(1));
                i.title = o.getString(2);
                i.subtitle = o.getString(3);
                i.thumb = o.getString(4);
                i.owner = o.getString(5);
                s.items.add(i);
            }
            r.add(s);
        }
        return r;
    }

    /** Opens the connection and looks for a newer start page while the app is still starting. */
    void warmUp() {
        if (!ready()) {
            return;
        }
        try {
            link();
            home();
            // the search is on another server; this opens the connection to it, the answer does not matter
            account.call("GET", "https://api-partner.spotify.com/", null, null, null);
        } catch (IOException e) {
            log.debug("Spotify: " + e.getMessage());
        } catch (JSONException e) {
            log.debug("start page: " + e.getMessage());
        }
    }

    private List<Page.Section> askHome() throws IOException, JSONException {
        Web.Answer a = account.call("GET", "/homeview/v1/home", JSON, null, null);
        if (a.status != 200) {
            throw new IOException("Spotify answered " + a.status + " about the start page");
        }
        List<Page.Section> r = shelves(new JSONObject(Bytes.utf8(a.body)));
        if (!r.isEmpty()) {
            synchronized (homeLock) {
                shelves = r;
                shelvesAt = System.currentTimeMillis();
                homeFile.write(shelvesAt + "\n" + save(r) + "\n");
            }
        }
        return r;
    }

    static List<Page.Section> shelves(JSONObject home) throws JSONException {
        List<Page.Section> r = new ArrayList<Page.Section>();
        Page.Section s = null;
        JSONArray body = home.optJSONArray("body");
        for (int i = 0; body != null && i < body.length(); i++) {
            JSONObject c = body.getJSONObject(i);
            if (text(at(c, "component"), "id").endsWith("sectionHeader")) {
                s = new Page.Section();
                s.title = text(at(c, "text"), "title");
                r.add(s);
                continue;
            }
            Item item = s == null ? null : card(c);
            if (item != null) {
                s.items.add(item);
            }
        }
        for (int i = r.size() - 1; i >= 0; i--) {
            if (r.get(i).items.isEmpty()) {
                r.remove(i);
            }
        }
        return r;
    }

    private static Item card(JSONObject c) throws JSONException {
        String uri = owned(text(at(c, "target"), "uri"));
        if (!mine(uri) || uri.startsWith("spotify:track:")) {
            return null;
        }
        Item i = new Item();
        i.type = uri.startsWith("spotify:album:") ? Item.ALBUM : uri.startsWith("spotify:artist:") ? Item.ARTIST
                : Item.PLAYLIST;
        i.gid = gid(uri);
        i.owner = i.type == Item.PLAYLIST ? uri.split(":")[2] : "";
        i.title = text(at(c, "text"), "title");
        i.subtitle = text(at(c, "text"), "subtitle");
        i.thumb = address(text(at(c, "images", "main"), "uri"));
        return i;
    }

    /** Playlists have no owner in their names any more; the old app needs one to ask for them. */
    static String owned(String uri) {
        return uri.startsWith("spotify:playlist:") ? "spotify:user:spotify:playlist:" + uri.substring(17) : uri;
    }

    private static String address(String picture) {
        return picture.startsWith("spotify:image:") ? "https://i.scdn.co/image/" + picture.substring(14)
                : picture.startsWith("spotify:mosaic:") ? "https://mosaic.scdn.co/300/"
                        + picture.substring(15).replace(":", "") : picture;
    }

    List<Item> charts() throws IOException, JSONException {
        List<Item> r = new ArrayList<Item>();
        JSONArray blocks = get("hm://chartview/v1/overview/android").optJSONArray("blocks");
        for (int b = 0; blocks != null && b < blocks.length(); b++) {
            JSONArray items = blocks.getJSONObject(b).optJSONArray("items");
            for (int n = 0; items != null && n < items.length(); n++) {
                JSONObject o = items.getJSONObject(n);
                String uri = owned(text(o, "uri"));
                if (mine(uri) && uri.contains(":playlist:")) {
                    Item i = new Item();
                    i.type = Item.PLAYLIST;
                    i.gid = gid(uri);
                    i.owner = uri.split(":")[2];
                    i.title = text(o, "title");
                    i.thumb = o.optJSONArray("image_urls") == null ? "" : o.getJSONArray("image_urls").optString(0);
                    r.add(i);
                }
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ JSON

    /** The object under these names, or an empty one. */
    private static JSONObject at(JSONObject o, String... names) {
        for (String n : names) {
            o = o == null ? null : o.optJSONObject(n);
        }
        return o == null ? new JSONObject() : o;
    }

    private static String text(JSONObject o, String name) {
        return o == null || o.isNull(name) ? "" : o.optString(name);
    }

    private static List<JSONObject> items(JSONObject o) throws JSONException {
        List<JSONObject> r = new ArrayList<JSONObject>();
        JSONArray a = o.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            if (a.optJSONObject(i) != null) {
                r.add(a.getJSONObject(i));
            }
        }
        return r;
    }
}
