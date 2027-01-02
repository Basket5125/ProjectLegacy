package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Answers the requests ("hm://…") the app sends through the access point. */
final class Backend {
    private static final String JSON = "application/json";
    /** How long an answer waits for the queue once everything else is there. */
    private static final int QUEUE_MS = 250;
    private static final int MIX_MS = 8000;
    final Catalog catalog;
    final Files files;
    final Covers covers;
    final Browse browse;
    private final Metadata metadata;
    private final Collection collection;
    private final Playlists playlists;
    private final Radio radio;
    final Screens screens;
    /** True once the app asks for what comes after a song instead of playing the search results. */
    volatile boolean ownQueue;
    private final Log log;
    private final AtomicInteger searches = new AtomicInteger();
    /** Requests of the app, and the parts of one request; separate, so that a request never waits for itself. */
    final ExecutorService requests = pool("spotify-request", 6);
    /** Covers do not wait for the album pages of a whole queue. */
    final ExecutorService pictures = pool("spotify-picture", 3);
    private final ExecutorService parts = pool("spotify-youtube", 10);

    /** {@code dir} keeps what the user saves: music, playlists, stations. */
    Backend(Catalog catalog, Audio audio, Covers covers, File dir, Log log) {
        this.catalog = catalog;
        this.covers = covers;
        this.files = new Files(audio, covers, log);
        this.metadata = new Metadata(catalog);
        this.log = log;
        browse = new Browse(catalog);
        collection = new Collection(new File(dir, "collection.txt"));
        playlists = new Playlists(catalog, new File(dir, "playlists"), log);
        radio = new Radio(catalog, browse, new File(dir, "stations.txt"), log);
        screens = new Screens(catalog, browse, radio);
    }

    private static ExecutorService pool(final String name, int size) {
        return Executors.newFixedThreadPool(size, new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name);
                t.setDaemon(true);
                return t;
            }
        });
    }

    /** Called at login: the first search should not have to fetch the visitor id and open a connection first. */
    void warmUp() {
        parts.submit(new Runnable() {
            public void run() {
                catalog.tube.visitor(false);
            }
        });
    }

    Mercury.Reply answer(Mercury m) {
        try {
            String uri = m.uri;
            if (uri.startsWith("hm://searchview/android/v1/search") || uri.startsWith("hm://searchview/android/v2/search")) {
                return search(uri.substring("hm://searchview/android/v1/".length()), uri.contains("/v2/"));
            }
            if (uri.startsWith("hm://metadata/3/")) {
                return metadata(uri.substring("hm://metadata/3/".length()), m);
            }
            if (uri.startsWith("hm://artist/v1/")) {
                String id = uri.substring("hm://artist/v1/".length());
                JSONObject o = new ArtistPage(catalog, parts).json(Ids.unbase62(id.substring(0, id.indexOf('/'))));
                return o == null ? Mercury.Reply.notFound() : json(o);
            }
            if (uri.startsWith("hm://collection/collection/")) {
                if (!"GET".equals(m.method)) {
                    for (byte[] part : m.parts) {
                        collection.change(part);
                    }
                    return new Mercury.Reply(200, null).field("MC-ETag", collection.etag());
                }
                return Mercury.Reply.ok(Collection.TYPE, collection.all()).field("MC-ETag", collection.etag());
            }
            if (uri.startsWith("hm://playlist/")) {
                return playlists.answer(uri.substring("hm://playlist/".length()), m);
            }
            if (uri.startsWith("hm://remote/user/")) {
                return new Mercury.Reply(200, null); // news for the user's other devices: there are none
            }
            if (uri.startsWith("hm://radio/")) {
                return radio.answer(uri.substring("hm://radio/".length()), m);
            }
            if (uri.startsWith(AppQueue.URL + "spotify:track:")) {
                return next(uri.substring(AppQueue.URL.length() + "spotify:track:".length()), false);
            }
            if (uri.startsWith(AppQueue.URL_3 + "spotify:track:")) {
                return next(uri.substring(AppQueue.URL_3.length() + "spotify:track:".length()), true);
            }
            if (uri.startsWith("hm://radio-apollo/v3/")) {
                JSONObject o = radio.apollo(uri.substring("hm://radio-apollo/v3/".length()), m);
                return o == null ? Mercury.Reply.notFound() : json(o);
            }
            if (uri.startsWith("hm://radio-apollo/")) {
                return json(radio.all());
            }
            String screen = uri.startsWith("hm://") ? screens.answer(uri.substring(5)) : null;
            if (screen != null) {
                return Mercury.Reply.ok(JSON, Bytes.utf8(screen));
            }
        } catch (IOException e) {
            log.info(m.uri + ": " + e);
            return new Mercury.Reply(503, null);
        } catch (JSONException e) {
            log.info(m.uri + ": " + e);
            return new Mercury.Reply(500, null);
        } catch (RuntimeException e) {
            log.info(m.uri + ": " + e);
            return new Mercury.Reply(500, null);
        }
        return Mercury.Reply.notFound();
    }

    /**
     * What YouTube Music plays after a song. The player takes only a plain list of uris here ({@code tracks} with
     * more in them, and the song itself in front, from Spotify 3 on), and never asks for a second page. It starts the
     * song only after this answer, so without a mix the answer is a list without more songs.
     */
    private Mercury.Reply next(String song, boolean objects) throws JSONException {
        final String video = Ids.videoId(Ids.unbase62(song));
        JSONArray tracks = new JSONArray();
        List<Song> mix = new ArrayList<Song>();
        try {
            mix = parts.submit(new Callable<List<Song>>() {
                public List<Song> call() throws IOException {
                    return catalog.mix(video);
                }
            }).get(MIX_MS, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.info("nothing to play after the song: " + e);
        }
        List<Song> after = new ArrayList<Song>();
        Song first = catalog.known(video);
        for (Song s : mix) {
            // the song itself may be there under another id
            if (!s.videoId.equals(video) && !(first != null && s.title.equalsIgnoreCase(first.title)
                    && s.artist.equalsIgnoreCase(first.artist))) {
                after.add(s);
                tracks.put("spotify:track:" + Ids.base62(Ids.track(s.videoId)));
            }
        }
        log.debug("queue after " + song + ": " + tracks.length() + " songs");
        if (objects) {
            after.add(0, first != null ? first : new Song(video, "", ""));
            return json(new JSONObject().put("tracks", screens.tracks(after, 51)));
        }
        return json(new JSONObject().put("tracks", tracks));
    }

    // ------------------------------------------------------------------ metadata

    private Mercury.Reply metadata(String path, Mercury m) throws IOException {
        int slash = path.indexOf('/');
        if (slash > 0) {
            String kind = path.substring(0, slash);
            int q = path.indexOf('?');
            byte[] b = metadata.entity(kind, Bytes.unhex(path.substring(slash + 1, q < 0 ? path.length() : q)));
            return b == null ? Mercury.Reply.notFound()
                    : Mercury.Reply.ok("vnd.spotify/metadata-" + kind, b).field("MC-TTL", "86400");
        }
        // "tracks", "albums" or "artists": a list of single requests in one body
        List<Callable<Proto>> jobs = new ArrayList<Callable<Proto>>();
        for (byte[] part : m.parts) {
            for (byte[] r : Proto.parse(part).all(1)) {
                final Mercury one = new Mercury();
                one.uri = Proto.parse(r).str(1);
                jobs.add(new Callable<Proto>() {
                    public Proto call() {
                        Mercury.Reply a = one.uri.startsWith("hm://metadata/3/") && one.uri.indexOf('/', 16) > 0
                                ? answer(one) : Mercury.Reply.notFound();
                        Proto p = new Proto().snum(1, a.status).num(3, 3).snum(4, 86400);
                        if (a.contentType != null) {
                            p.str(6, a.contentType).bytes(7, a.parts.get(0));
                        }
                        return p;
                    }
                });
            }
        }
        Proto all = new Proto();
        for (Proto p : together(jobs)) {
            all.msg(1, p);
        }
        return Mercury.Reply.ok("vnd.spotify/mercury-mget-reply", all.build());
    }

    private <T> List<T> together(List<Callable<T>> jobs) throws IOException {
        List<Future<T>> running = new ArrayList<Future<T>>();
        for (Callable<T> c : jobs) {
            running.add(parts.submit(c));
        }
        List<T> r = new ArrayList<T>();
        for (Future<T> f : running) {
            try {
                r.add(f.get());
            } catch (InterruptedException e) {
                throw new IOException("interrupted");
            } catch (ExecutionException e) {
                throw new IOException(String.valueOf(e.getCause()));
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ search

    /** {@code search/<text>?…} for the first look, {@code search-tracks/<text>?…} and so on for one kind. */
    private Mercury.Reply search(String path, boolean more) throws IOException, JSONException {
        int slash = path.indexOf('/');
        int q = path.indexOf('?');
        String kind = path.substring(0, slash);
        final String text = URLDecoder.decode(path.substring(slash + 1, q < 0 ? path.length() : q), "UTF-8").trim();
        int limit = Integer.parseInt(param(path, "limit", "4"));
        JSONObject out = new JSONObject();
        if (!"search".equals(kind)) {
            out.put(kind.substring("search-".length()), list(kind, text, Math.max(limit, 50)));
            return json(out);
        }
        final int turn = searches.incrementAndGet();
        final int max = limit;
        final AtomicReference<Future<List<Song>>> mix = new AtomicReference<Future<List<Song>>>();
        List<Callable<JSONObject>> jobs = new ArrayList<Callable<JSONObject>>();
        // Songs have a request of their own because only there they come with album and length.
        jobs.add(new Callable<JSONObject>() {
            public JSONObject call() throws Exception {
                current(turn);
                JSONObject songs = list("search-tracks", text, 20);
                if (!ownQueue && songs.getJSONArray("hits").length() > 0) {
                    current(turn);
                    mix.set(mix(songs.getJSONArray("hits").getJSONObject(0).getString("uri")));
                }
                return songs;
            }
        });
        jobs.add(new Callable<JSONObject>() {
            public JSONObject call() throws Exception {
                current(turn);
                Page all = text.length() == 0 ? new Page() : catalog.search(text, YouTube.ALL);
                return new JSONObject().put("artists", hits(artistsOnly(Catalog.items(all, Item.ARTIST)), Math.min(3, max)))
                        .put("albums", hits(Catalog.items(all, Item.ALBUM), Math.min(3, max)))
                        .put("playlists", hits(Catalog.items(all, Item.PLAYLIST), Math.min(3, max)));
            }
        });
        List<JSONObject> lists = together(jobs);
        out.put("tracks", lists.get(0));
        for (String k : new String[] {"artists", "albums", "playlists"}) {
            out.put(k, lists.get(1).getJSONObject(k));
        }
        JSONArray songs = lists.get(0).getJSONArray("hits");
        JSONArray names = out.getJSONObject("artists").getJSONArray("hits");
        boolean artist = names.length() > 0
                && names.getJSONObject(0).getString("name").equalsIgnoreCase(text) || songs.length() == 0;
        if (mix.get() != null) {
            queue(songs, mix.get());
        }
        // the long list of songs comes last, or nobody would find what is under it
        out.put("topHit", !artist ? "tracks" : names.length() > 0 ? "artists" : "none");
        out.put("sortedCategory", new JSONArray().put("tophit").put("artists").put("albums").put("playlists")
                .put("tracks"));
        if (more) {
            // Spotify 3 asks for the long list of a kind at the address given here
            for (String k : new String[] {"artists", "albums", "playlists", "tracks"}) {
                out.getJSONObject(k).put("seeAll", true).put("loadMoreURI", "hm://searchview/android/v1/search-" + k
                        + "/" + URLEncoder.encode(text, "UTF-8").replace("+", "%20") + "?limit=50");
            }
        }
        for (String none : new String[] {"profiles", "genres", "suggestions"}) {
            out.put(none, new JSONObject().put("hits", new JSONArray()).put("total", 0));
        }
        return json(out);
    }

    /** Asks for what YouTube Music would play after a song, while the rest of the answer is still on its way. */
    private Future<List<Song>> mix(String uri) {
        final String video = Ids.videoId(Ids.unbase62(uri.substring(uri.lastIndexOf(':') + 1)));
        return parts.submit(new Callable<List<Song>>() {
            public List<Song> call() throws IOException {
                return catalog.mix(video);
            }
        });
    }

    /** Without {@link AppQueue} the app plays through the songs of the answer, so the mix goes behind the ones that were found. */
    private void queue(JSONArray hits, Future<List<Song>> mix) throws JSONException {
        List<Song> more;
        try {
            more = mix.get(QUEUE_MS, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.debug("no mix behind the results: " + e);
            return; // the songs that were found are a queue too
        }
        Set<String> there = new HashSet<String>();
        for (int i = 0; i < hits.length(); i++) {
            there.add(hits.getJSONObject(i).getString("uri"));
        }
        for (Song s : more) {
            JSONObject o = hit(Item.ofSong(s));
            if (there.add(o.getString("uri"))) {
                hits.put(o);
            }
        }
    }

    private JSONObject list(String kind, String text, int limit) throws IOException, JSONException {
        int type;
        String filter;
        if ("search-tracks".equals(kind)) {
            type = Item.SONG;
            filter = YouTube.SONGS;
        } else if ("search-albums".equals(kind)) {
            type = Item.ALBUM;
            filter = YouTube.ALBUMS;
        } else if ("search-artists".equals(kind)) {
            type = Item.ARTIST;
            filter = YouTube.ARTISTS;
        } else if ("search-playlists".equals(kind)) {
            type = Item.PLAYLIST;
            filter = YouTube.PLAYLISTS;
        } else {
            return hits(new ArrayList<Item>(), 0);
        }
        return hits(text.length() == 0 ? new ArrayList<Item>()
                : Catalog.items(catalog.search(text, filter), type), limit);
    }

    private JSONObject hits(List<Item> found, int limit) throws JSONException {
        JSONArray hits = new JSONArray();
        for (Item i : found) {
            JSONObject o = hits.length() < limit ? hit(i) : null;
            if (o != null) {
                hits.put(o);
            }
        }
        return new JSONObject().put("hits", hits).put("total", found.size());
    }

    /** Without the "Profile" rows: ordinary users of YouTube. */
    private static List<Item> artistsOnly(List<Item> found) {
        List<Item> r = new ArrayList<Item>();
        for (Item i : found) {
            if (!i.subtitle.startsWith("Profile")) {
                r.add(i);
            }
        }
        return r;
    }

    /** The app no longer waits for a search once the next one came. */
    private void current(int turn) throws IOException {
        if (turn != searches.get()) {
            throw new IOException("typed on");
        }
    }

    private JSONObject hit(Item i) throws JSONException {
        if (i.song != null) {
            Song s = i.song;
            return new JSONObject().put("name", s.title).put("uri", "spotify:track:" + Ids.base62(Ids.track(s.videoId)))
                    .put("artists", artists(catalog.artistGid(s), s.artist))
                    .put("album", new JSONObject().put("name", s.album.length() > 0 ? s.album : s.title)
                            .put("uri", "spotify:album:" + Ids.base62(Ids.album(s)))
                            .put("image", Browse.picture(catalog.cover(s))));
        }
        if (i.type == Item.ALBUM && Ids.isAlbum(i.browseId)) {
            byte[] gid = Ids.album(i.browseId);
            String artist = subtitlePart(i.subtitle);
            return new JSONObject().put("name", i.title).put("uri", "spotify:album:" + Ids.base62(gid))
                    .put("artists", artists(Ids.artist("", artist, catalog.store), artist))
                    .put("image", Browse.picture(catalog.cover('a', gid, i.thumb)));
        }
        if (i.type == Item.ARTIST && Ids.isChannel(i.browseId)) {
            byte[] gid = Ids.artist(i.browseId, i.title, catalog.store);
            return new JSONObject().put("name", i.title).put("uri", "spotify:artist:" + Ids.base62(gid))
                    .put("verified", false).put("image", Browse.picture(catalog.cover('r', gid, i.thumb)));
        }
        if (i.type == Item.PLAYLIST) {
            String id = i.playlistId.length() > 0 ? i.playlistId
                    : i.browseId.startsWith("VL") ? i.browseId.substring(2) : "";
            if (id.length() == 0) {
                return null;
            }
            byte[] gid = Ids.playlist(id, catalog.store);
            return new JSONObject().put("name", i.title).put("author", subtitlePart(i.subtitle))
                    .put("uri", "spotify:user:" + Catalog.OWNER + ":playlist:" + Ids.base62(gid))
                    .put("image", Browse.picture(catalog.cover('p', gid, i.thumb))).put("followersCount", 0);
        }
        return null;
    }

    /** The name in "Album • Daft Punk • 2001" or "Daft Punk • 2001". */
    static String subtitlePart(String subtitle) {
        String[] p = subtitle.split(" • ");
        return p.length > 2 ? p[1] : p[0];
    }

    private static JSONArray artists(byte[] gid, String name) throws JSONException {
        return new JSONArray().put(new JSONObject().put("name", name).put("image", "")
                .put("uri", "spotify:artist:" + Ids.base62(gid)).put("verified", false));
    }

    static String image(byte[] cover) {
        return cover == null ? "" : "spotify:image:" + Bytes.hex(cover);
    }

    private static Mercury.Reply json(JSONObject o) {
        return Mercury.Reply.ok(JSON, Bytes.utf8(o.toString()));
    }

    static String param(String uri, String name, String def) {
        int q = uri.indexOf('?');
        if (q >= 0) {
            for (String p : uri.substring(q + 1).split("&")) {
                if (p.startsWith(name + "=")) {
                    return p.substring(name.length() + 1);
                }
            }
        }
        return def;
    }
}
