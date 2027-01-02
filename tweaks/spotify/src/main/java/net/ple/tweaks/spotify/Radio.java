package net.ple.tweaks.spotify;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** "hm://radio/": stations of the user (kept on this phone), genres, and songs, which are YouTube Music's own mixes. */
final class Radio {
    private static final String TYPE = "application/x-protobuf";
    private static final int MAX_STATIONS = 30;
    private final Catalog catalog;
    private final Browse browse;
    private final Lines file;
    private final Log log;
    /** Seed uri to station, latest first. */
    private final LinkedHashMap<String, JSONObject> stations = new LinkedHashMap<String, JSONObject>();

    Radio(Catalog catalog, Browse browse, File file, Log log) {
        this.catalog = catalog;
        this.browse = browse;
        this.file = new Lines(file);
        this.log = log;
        for (String l : this.file.read()) {
            try {
                JSONObject o = new JSONObject(l);
                stations.put(o.getString("id"), o);
            } catch (JSONException e) {
                log.info("a saved station is unreadable");
            }
        }
    }

    /** {@code path} is what follows "hm://radio/". */
    Mercury.Reply answer(String path, Mercury m) throws IOException, JSONException {
        byte[] body = m.parts.isEmpty() ? new byte[0] : m.parts.get(0);
        if (path.startsWith("stations/") && path.indexOf("/feedback") > 0) {
            return Mercury.Reply.ok(TYPE, new byte[0]);
        }
        if ("stations/".equals(path) || "stations".equals(path)) {
            return Mercury.Reply.ok(TYPE, "GET".equals(m.method) ? list() : create(Proto.parse(body)));
        }
        if (path.startsWith("stations/")) {
            return station(path.substring(9), m.method);
        }
        if (path.startsWith("genres")) {
            Proto p = new Proto();
            for (Item g : browse.genres()) {
                p.msg(1, new Proto().str(1, Browse.genreId(g.title)).str(2, g.title).num(4, 1));
            }
            return Mercury.Reply.ok(TYPE, p.build());
        }
        if (path.startsWith("liked-playlist") || path.startsWith("personalized-stations")) {
            return Mercury.Reply.notFound();
        }
        return Mercury.Reply.ok(TYPE, songs(Proto.parse(body)));
    }

    private synchronized byte[] list() throws JSONException {
        Proto p = new Proto();
        for (JSONObject o : stations.values()) {
            p.msg(1, proto(o));
        }
        return p.build();
    }

    private synchronized Mercury.Reply station(String id, String method) throws JSONException {
        JSONObject o = stations.get(id);
        if (o == null) {
            return Mercury.Reply.notFound();
        }
        stations.remove(id);
        if (!"DELETE".equals(method)) {
            first(id, o);
        }
        save();
        return Mercury.Reply.ok(TYPE, new Proto().msg(1, proto(o)).build());
    }

    private void first(String id, JSONObject o) {
        LinkedHashMap<String, JSONObject> rest = new LinkedHashMap<String, JSONObject>(stations);
        stations.clear();
        stations.put(id, o);
        for (Map.Entry<String, JSONObject> e : rest.entrySet()) {
            if (stations.size() < MAX_STATIONS && !e.getKey().equals(id)) {
                stations.put(e.getKey(), e.getValue());
            }
        }
    }

    private void save() {
        StringBuilder s = new StringBuilder();
        for (JSONObject o : stations.values()) {
            s.append(o).append('\n');
        }
        file.write(s.toString());
    }

    /** Station {1 id, 2 title, 3 title uri, 4 subtitle, 5 subtitle uri, 6 image uri, 7 last listened, 8 seeds}. */
    private static Proto proto(JSONObject o) throws JSONException {
        Proto p = new Proto();
        String[] names = {"id", "title", "titleUri", "subtitle", "subtitleUri", "imageUri"};
        for (int i = 0; i < names.length; i++) {
            p.str(i + 1, o.optString(names[i]));
        }
        JSONArray seeds = o.getJSONArray("seeds");
        for (int i = 0; i < seeds.length(); i++) {
            p.str(8, seeds.getString(i));
        }
        return p;
    }

    private byte[] create(Proto.Msg wanted) throws IOException, JSONException {
        List<String> seeds = strings(wanted, 8);
        if (seeds.isEmpty() && wanted.str(3).length() > 0) {
            seeds.add(wanted.str(3));
        }
        if (seeds.isEmpty()) {
            throw new IOException("a station without a seed");
        }
        JSONObject o = describe(seeds.get(0));
        String id = Bytes.hex(Ids.sha1("station " + seeds)).substring(0, 32);
        o.put("id", id).put("seeds", new JSONArray(seeds));
        if (o.optString("title").length() == 0) {
            o.put("title", wanted.str(2)).put("subtitle", wanted.str(4)).put("imageUri", wanted.str(6));
        }
        synchronized (this) {
            first(id, o);
            save();
            return new Proto().msg(1, proto(o)).build();
        }
    }

    private static List<String> strings(Proto.Msg m, int field) {
        List<String> r = new ArrayList<String>();
        for (byte[] b : m.all(field)) {
            r.add(Bytes.utf8(b));
        }
        return r;
    }

    /** Names and picture of what a station grows from. */
    JSONObject describe(String seed) throws IOException, JSONException {
        JSONObject o = new JSONObject().put("titleUri", seed);
        String[] p = seed.split(":");
        String last = p[p.length - 1];
        if (seed.startsWith("spotify:track:")) {
            byte[] track = Ids.unbase62(last);
            Song s = spotify(seed) ? catalog.spotify.song(track) : catalog.song(Ids.videoId(track));
            if (s != null) {
                o.put("title", s.title).put("subtitle", s.artist)
                        .put("subtitleUri", "spotify:artist:" + Ids.base62(catalog.artistGid(s)))
                        .put("imageUri", Backend.image(catalog.cover(s)));
            }
        } else if (seed.startsWith("spotify:artist:")) {
            byte[] gid = Ids.unbase62(last);
            Page mine = spotify(seed) ? catalog.spotify.artist(gid) : null;
            if (mine != null) {
                return o.put("title", mine.title).put("imageUri", Backend.image(catalog.cover('r', gid, mine.thumb)));
            }
            String channel = channel(gid);
            if (channel.length() > 0) {
                Page a = catalog.artist(channel);
                o.put("title", a.title).put("imageUri", Backend.image(catalog.cover('r', gid, a.thumb)));
            }
        } else if (seed.startsWith("spotify:album:")) {
            byte[] gid = Ids.unbase62(last);
            Page a = spotify(seed) ? catalog.spotify.album(gid)
                    : Ids.albumId(gid).length() > 0 ? catalog.album(Ids.albumId(gid)) : null;
            if (a != null) {
                o.put("title", a.title).put("subtitle", a.artist)
                        .put("imageUri", Backend.image(catalog.cover('a', gid, a.thumb)));
            }
        } else if (seed.startsWith("spotify:genre:")) {
            Item g = browse.genre(last);
            o.put("title", g == null ? last : g.title);
        } else if (seed.contains(":playlist:")) {
            o.put("title", catalog.store.get("pn:" + last));
            if (spotify(seed)) {
                Page a = catalog.spotify.playlist(last);
                o.put("title", a.title).put("imageUri", Backend.image(catalog.cover('p', Ids.unbase62(last), a.thumb)));
            }
        }
        return o;
    }

    private String channel(byte[] gid) throws IOException {
        String c = Ids.channelId(gid);
        return c.length() > 0 ? c : catalog.findArtist(gid);
    }

    /** RadioRequest {1 seeds, 2 salt, 4 length, 5 station, 6 latest songs} to Tracks {1 ids in base62, 2 source, 3 identity}. */
    private byte[] songs(Proto.Msg r) throws IOException, JSONException {
        List<String> seeds = strings(r, 1);
        if (seeds.isEmpty()) {
            synchronized (this) {
                JSONObject o = stations.get(r.str(5));
                for (int i = 0; o != null && i < o.getJSONArray("seeds").length(); i++) {
                    seeds.add(o.getJSONArray("seeds").getString(i));
                }
            }
        }
        List<String> heard = new ArrayList<String>();
        for (String t : strings(r, 6)) {
            heard.add(video(t));
        }
        int length = (int) Math.max(10, Math.min(50, r.num(4, 25)));
        Proto p = new Proto();
        int n = 0;
        for (Song s : mix(seeds, heard, length, r.num(2, 0))) {
            p.str(1, Ids.base62(Ids.track(s)));
            n++;
        }
        log.debug("radio " + seeds + ": " + n + " songs");
        return p.build();
    }

    private boolean spotify(String uri) {
        return catalog.spotify != null && Spotify.mine(uri);
    }

    /** The video behind a track uri, base62 or hex id. */
    private static String video(String track) {
        String id = track.substring(track.lastIndexOf(':') + 1);
        return Ids.videoId(id.length() == 32 ? Bytes.unhex(id) : id.length() == 22 ? Ids.unbase62(id) : new byte[16]);
    }

    /** Songs that go with the seeds and were not heard lately; past the end of a mix the latest song starts another. */
    List<Song> mix(List<String> seeds, List<String> heard, int length, long salt) throws IOException {
        if (!seeds.isEmpty() && spotify(seeds.get(0))) {
            try {
                List<Song> songs = catalog.spotify.radio(seeds.get(0), salt);
                return songs.size() > length ? new ArrayList<Song>(songs.subList(0, length)) : songs;
            } catch (JSONException e) {
                throw new IOException("the station: " + e.getMessage());
            }
        }
        Set<String> used = new LinkedHashSet<String>(heard);
        List<Song> r = new ArrayList<Song>();
        for (String seed : seeds) {
            String start = start(seed, salt);
            if (start.length() > 0) {
                add(r, used, catalog.mix(start), length);
            }
        }
        for (int i = heard.size() - 1; i >= 0 && i >= heard.size() - 3 && r.size() < length; i--) {
            if (heard.get(i).length() > 0) {
                add(r, used, catalog.mix(heard.get(i)), length);
            }
        }
        for (int i = 0; i < 3 && r.size() < length && !r.isEmpty(); i++) {
            add(r, used, catalog.mix(r.get(r.size() - 1).videoId), length);
        }
        return r;
    }

    private static void add(List<Song> to, Set<String> used, List<Song> songs, int length) {
        for (Song s : songs) {
            if (to.size() < length && used.add(s.videoId)) {
                to.add(s);
            }
        }
    }

    /** The song whose mix stands for a seed; for seeds with many songs {@code salt} picks one of them. */
    private String start(String seed, long salt) throws IOException {
        String[] p = seed.split(":");
        String last = p[p.length - 1];
        if (seed.startsWith("spotify:track:")) {
            return video(seed);
        }
        if (seed.startsWith("spotify:album:") && Ids.albumVideo(Ids.unbase62(last)).length() > 0) {
            return Ids.albumVideo(Ids.unbase62(last));
        }
        List<Song> from = songsOf(seed, salt);
        return from.isEmpty() ? "" : from.get(new Random(salt).nextInt(from.size())).videoId;
    }

    List<Song> songsOf(String uri) throws IOException {
        return songsOf(uri, 0);
    }

    /** The songs of an album, artist, playlist, genre, station or song. */
    private List<Song> songsOf(String seed, long salt) throws IOException {
        String[] p = seed.split(":");
        String last = p[p.length - 1];
        List<Song> from = Collections.emptyList();
        if (spotify(seed)) {
            try {
                return catalog.spotify.songsOf(seed);
            } catch (JSONException e) {
                throw new IOException(seed + ": " + e.getMessage());
            }
        }
        if (seed.startsWith("spotify:station:")) {
            return mix(Collections.singletonList(seed(seed)), new ArrayList<String>(), 50, salt);
        }
        if (seed.startsWith("spotify:track:")) {
            Song s = catalog.song(video(seed));
            return s == null ? from : Collections.singletonList(s);
        } else if (seed.startsWith("spotify:artist:")) {
            String c = channel(Ids.unbase62(last));
            from = c.length() == 0 ? from : catalog.artist(c).songs();
        } else if (seed.startsWith("spotify:album:")) {
            byte[] gid = Ids.unbase62(last);
            if (Ids.albumVideo(gid).length() > 0) {
                Song s = catalog.song(Ids.albumVideo(gid));
                return s == null ? from : Collections.singletonList(s);
            }
            from = Ids.albumId(gid).length() == 0 ? from : catalog.album(Ids.albumId(gid)).songs();
        } else if (seed.contains(":playlist:")) {
            String list = catalog.store.get("p:" + Bytes.hex(Ids.unbase62(last)));
            from = list.length() == 0 ? from : catalog.playlist(list).songs();
        } else if (seed.startsWith("spotify:genre:")) {
            List<Item> lists = browse.genreLists(last);
            Random random = new Random(salt);
            from = lists.isEmpty() ? from
                    : catalog.playlist(Browse.playlistId(lists.get(random.nextInt(lists.size())))).songs();
        }
        return from;
    }

    // ------------------------------------------------------------------ "hm://radio-apollo/v3/", Spotify 3

    /** "spotify:station:artist:x" grows from "spotify:artist:x". */
    static String seed(String station) {
        return station.startsWith("spotify:station:") ? "spotify:" + station.substring(16) : station;
    }

    JSONObject apollo(String path, Mercury m) throws IOException, JSONException {
        int q = path.indexOf('?');
        String p = q < 0 ? path : path.substring(0, q);
        String body = m.parts.isEmpty() ? "" : Bytes.utf8(m.parts.get(0));
        if (p.equals("all")) {
            JSONObject o = all();
            for (String list : new String[] {"genres", "user_stations"}) {
                for (int i = 0; i < o.getJSONArray(list).length(); i++) {
                    JSONObject station = o.getJSONArray(list).getJSONObject(i);
                    String uri = station.getString("titleUri");
                    if (uri.startsWith("spotify:genre:")) {
                        station.put("imageUri", "http://o.scdn.co/genre/" + uri.substring(uri.lastIndexOf(':') + 1));
                    }
                }
            }
            return o.put("saved_stations", o.getJSONArray("user_stations")).put("genre_stations", o.remove("genres"));
        }
        if (p.equals("saved-station")) {
            String seed = seed(new JSONObject(body).getString("seedUri"));
            if ("DELETE".equals(m.method)) {
                forget(seed);
            } else {
                save(seed, new JSONObject());
            }
            return new JSONObject();
        }
        if (p.equals("stations")) {
            JSONObject wanted = new JSONObject(body);
            String seed = seed(wanted.getJSONArray("seeds").getString(0));
            JSONObject o = save(seed, wanted);
            JSONArray tracks = tracks(seed, "", 0);
            return new JSONObject().put("station", with(o, tracks, seed)).put("tracks", tracks)
                    .put("next_tracks_uri", more(seed));
        }
        if (p.startsWith("stations/")) {
            String[] part = p.split("/");
            String seed = seed(URLDecoder.decode(part[1], "UTF-8"));
            if (part.length > 2) {
                return new JSONObject(); // a thumb up or down: YouTube is not told
            }
            if ("DELETE".equals(m.method)) {
                forget(seed);
                return new JSONObject();
            }
            return with(describe(seed).put("seeds", new JSONArray().put(seed)), tracks(seed, "", 0), seed);
        }
        if (p.startsWith("tracks/")) {
            String seed = seed(URLDecoder.decode(p.substring(7), "UTF-8"));
            String heard = URLDecoder.decode(Backend.param(path, "prev_tracks", ""), "UTF-8");
            return new JSONObject().put("tracks", tracks(seed, heard, System.currentTimeMillis()))
                    .put("next_page_url", more(seed));
        }
        return null;
    }

    private static String more(String seed) throws IOException {
        return "hm://radio-apollo/v3/tracks/" + URLEncoder.encode("spotify:station:" + seed.substring(8), "UTF-8");
    }

    private JSONObject with(JSONObject station, JSONArray tracks, String seed) throws IOException, JSONException {
        return new JSONObject(station.toString()).put("uri", "spotify:station:" + seed.substring(8))
                .put("tracks", tracks).put("next_page_url", more(seed)).put("related_artists", new JSONArray());
    }

    private JSONArray tracks(String seed, String heard, long salt) throws IOException, JSONException {
        List<String> before = new ArrayList<String>();
        for (String t : heard.split(",")) {
            if (t.length() > 0) {
                before.add(video(t));
            }
        }
        return Screens.tracks(catalog, mix(Collections.singletonList(seed), before, 25, salt), 25);
    }

    private JSONObject save(String seed, JSONObject wanted) throws IOException, JSONException {
        JSONObject o = describe(seed);
        List<String> seeds = Collections.singletonList(seed);
        String id = Bytes.hex(Ids.sha1("station " + seeds)).substring(0, 32);
        o.put("id", id).put("seeds", new JSONArray(seeds));
        if (o.optString("title").length() == 0) {
            o.put("title", wanted.optString("title")).put("imageUri", wanted.optString("imageUri"));
        }
        synchronized (this) {
            first(id, o);
            save();
        }
        return o;
    }

    private synchronized void forget(String seed) throws JSONException {
        for (String id : new ArrayList<String>(stations.keySet())) {
            if (seed.equals(stations.get(id).getJSONArray("seeds").optString(0))) {
                stations.remove(id);
            }
        }
        save();
    }

    /** "hm://radio-apollo/v1/all": the same as JSON for the newer radio screen. */
    synchronized JSONObject all() throws IOException, JSONException {
        JSONArray own = new JSONArray();
        for (JSONObject o : stations.values()) {
            own.put(new JSONObject(o.toString()));
        }
        JSONArray genres = new JSONArray();
        for (Item g : browse.genres()) {
            String uri = "spotify:genre:" + Browse.genreId(g.title);
            genres.put(new JSONObject().put("id", uri).put("title", g.title).put("titleUri", uri).put("subtitle", "")
                    .put("subtitleUri", "").put("imageUri", "").put("seeds", new JSONArray().put(uri)));
        }
        JSONArray recommended = new JSONArray();
        if (catalog.spotify != null && catalog.spotify.ready()) {
            try {
                recommended = catalog.spotify.stations(catalog);
            } catch (IOException e) {
                log.info("stations: " + e.getMessage());
            }
        }
        for (Item a : browse.artists()) {
            if (recommended.length() < 12 && Ids.isChannel(a.browseId)) {
                byte[] gid = Ids.artist(a.browseId, a.title, catalog.store);
                String uri = "spotify:artist:" + Ids.base62(gid);
                recommended.put(new JSONObject().put("id", uri).put("title", a.title).put("titleUri", uri)
                        .put("subtitle", "").put("subtitleUri", "")
                        .put("imageUri", Backend.image(catalog.cover('r', gid, a.thumb)))
                        .put("seeds", new JSONArray().put(uri)));
            }
        }
        return new JSONObject().put("user_stations", own).put("recommended_stations", recommended)
                .put("genres", genres);
    }
}
