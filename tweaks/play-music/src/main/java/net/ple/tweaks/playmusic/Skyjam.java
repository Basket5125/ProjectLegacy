package net.ple.tweaks.playmusic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The app's server ("skyjam", www.googleapis.com/sj/v1). Ids are YouTube's with a letter in front, because the app wants
 * songs to start with T, albums with B and artists with A; songs in the library have an L. A song without an album is an
 * album of its own ("BT" and its id). The app takes long numbers (times, sizes, lengths) only as texts.
 */
final class Skyjam implements Library.Filler {
    /** The request's parameters, or null for those it does not have. */
    interface Params {
        String get(String name);
    }

    private static final String[] TABS = {"RECOMMENDED", "TOP_CHARTS", "NEW_RELEASES", "GENRES"};
    private static final int MAX_MIXES = 5;
    private final Catalog catalog;
    private final Library library;
    private final ExecutorService parts;
    private final Log log;
    private final String country;

    Skyjam(Catalog catalog, Library library, ExecutorService parts, Log log, String country) {
        this.catalog = catalog;
        this.library = library;
        this.parts = parts;
        this.log = log;
        this.country = country;
    }

    /** The answer for {@code path} (after "/sj/v1/"), or null for something that does not exist. */
    JSONObject answer(String path, Params q, String body) throws IOException, JSONException {
        JSONObject sent = body.startsWith("{") ? new JSONObject(body) : new JSONObject();
        if ("config".equals(path)) {
            return config();
        } else if ("signup/offers".equals(path)) {
            return new JSONObject().put("accountStatus", 4).put("lockerAvail", true).put("couponStatus", 1)
                    .put("eTimeSecs", String.valueOf(System.currentTimeMillis() / 1000 + 365 * 24 * 3600L)).put("offers", new JSONArray());
        } else if ("query".equals(path)) {
            return search(text(q, "q"), number(q, "max-results", 50));
        } else if ("fetchtrack".equals(path)) {
            return fetchTrack(text(q, "nid"));
        } else if ("fetchalbum".equals(path)) {
            return fetchAlbum(text(q, "nid"));
        } else if ("fetchartist".equals(path)) {
            return fetchArtist(text(q, "nid"), number(q, "num-top-tracks", 20), number(q, "num-related-artists", 20));
        } else if ("explore/tabs".equals(path)) {
            return new JSONObject().put("tabs", new JSONArray().put(tab(number(q, "tabs", 0), text(q, "genre"),
                    number(q, "num-items", 25))));
        } else if ("explore/genres".equals(path)) {
            return new JSONObject().put("genres", text(q, "parent-genre").length() > 0 ? new JSONArray() : genres());
        } else if ("explore/newreleases".equals(path)) {
            return new JSONObject().put("groups", tab(2, "", number(q, "max-entities-per-group", 10)).get("groups"));
        } else if ("radio/stationfeed".equals(path)) {
            return stationFeed(sent);
        } else if ("radio/editstation".equals(path)) {
            return editStation(sent);
        } else if ("plentries/shared".equals(path)) {
            return shared(sent);
        } else if (path.startsWith("playlists/")) {
            return library.get(Library.PLAYLISTS, path.substring(10));
        } else if ("ephemeral/top".equals(path)) {
            return new JSONObject().put("data", new JSONObject().put("items", new JSONArray()));
        }
        String feed = "trackfeed".equals(path) ? Library.TRACKS : "playlistfeed".equals(path) ? Library.PLAYLISTS
                : "plentryfeed".equals(path) ? Library.ENTRIES : "radio/station".equals(path) ? Library.STATIONS : null;
        if (feed != null) {
            return library.feed(feed, longNumber(text(q, "updated-min")), (int) longNumber(sent.optString("start-token")),
                    Math.max(1, sent.optInt("max-results", 250)));
        }
        String batch = "trackbatch".equals(path) ? Library.TRACKS : "playlistbatch".equals(path) ? Library.PLAYLISTS
                : "plentriesbatch".equals(path) ? Library.ENTRIES : null;
        if (batch != null) {
            return new JSONObject().put("mutate_response", library.change(batch, mutations(sent), this));
        }
        if (!"trackstats".equals(path)) {
            log.info("no answer for " + path);
        }
        return new JSONObject();
    }

    private static JSONArray mutations(JSONObject sent) {
        JSONArray a = sent.optJSONArray("mutations");
        return a == null ? new JSONArray() : a;
    }

    private static String text(Params q, String name) {
        String s = q.get(name);
        return s == null ? "" : s;
    }

    private static int number(Params q, String name, int otherwise) {
        int n = (int) longNumber(text(q, name));
        return text(q, name).length() == 0 ? otherwise : n;
    }

    private static long longNumber(String s) {
        try {
            return s.length() == 0 ? 0 : Math.max(0, Long.parseLong(s));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private JSONObject config() throws JSONException {
        JSONArray a = new JSONArray();
        String[][] all = {{"isNautilusUser", "true"}, {"isNautilusAvailable", "true"}, {"isTrAvailable", "false"},
            {"nautilusExpirationTimeMs", String.valueOf(System.currentTimeMillis() + 365 * 24 * 3600 * 1000L)},
            {"defaultCountryCode", country}};
        for (String[] e : all) {
            a.put(new JSONObject().put("key", e[0]).put("value", e[1]));
        }
        return new JSONObject().put("data", new JSONObject().put("entries", a));
    }

    // ---- what the app shows ----

    private static JSONArray art(String url) throws JSONException {
        JSONArray a = new JSONArray();
        return url.length() == 0 ? a : a.put(new JSONObject().put("url", Art.address(url)));
    }

    private static JSONArray quarters(String url) throws JSONException {
        if (!url.contains("googleusercontent.com/") || !Art.sized(Art.quarter(url, 0), null).contains("fcrop64")) {
            return art(url);
        }
        JSONArray a = new JSONArray();
        for (int n = 0; n < 4; n++) {
            a.put(new JSONObject().put("url", Art.address(Art.quarter(url, n))));
        }
        return a;
    }

    private static JSONObject track(Song s, int number) throws JSONException {
        boolean album = s.albumId.startsWith("MPREb_");
        JSONObject o = new JSONObject().put("nid", "T" + s.videoId).put("storeId", "T" + s.videoId)
                .put("title", s.title).put("artist", s.artist).put("albumArtist", s.artist)
                .put("album", album ? s.album : s.title).put("albumId", "B" + (album ? s.albumId : "T" + s.videoId))
                .put("trackType", 7).put("durationMillis", String.valueOf(s.durationSec * 1000L))
                .put("estimatedSize", String.valueOf(s.durationSec * 16200L)).put("discNumber", 1).put("trackNumber", Math.max(1, number))
                .put("albumArtRef", art(Art.of(s)));
        if (s.artistId.startsWith("UC")) {
            o.put("artistId", new JSONArray().put("A" + s.artistId));
        }
        return o;
    }

    private static JSONArray tracks(List<Song> songs, int max) throws JSONException {
        JSONArray a = new JSONArray();
        for (Song s : songs) {
            if (a.length() < max) {
                a.put(track(s, a.length() + 1));
            }
        }
        return a;
    }

    /** The artist is in "Album • Name • 2014" or "Album • Name". */
    private static JSONObject album(Item i, String artist) throws JSONException {
        String by = artist;
        String[] said = i.subtitle.split("•");
        for (int n = said.length - 1; n >= 0 && by.length() == 0; n--) {
            by = said[n].trim().matches("(19|20)\\d\\d") || n == 0 && said.length > 1 ? "" : said[n].trim();
        }
        return new JSONObject().put("albumId", "B" + i.browseId).put("name", i.title).put("artist", by)
                .put("albumArtist", by).put("albumArtRef", i.thumb.length() == 0 ? "" : Art.address(i.thumb));
    }

    private static JSONObject artist(Item i) throws JSONException {
        return new JSONObject().put("artistId", "A" + i.browseId).put("name", i.title)
                .put("artistArtRef", i.thumb.length() == 0 ? "" : Art.address(i.thumb));
    }

    private static JSONObject playlist(Item i) throws JSONException {
        String id = Catalog.playlistId(i);
        return new JSONObject().put("id", id).put("shareToken", id).put("type", "SHARED").put("name", i.title)
                .put("description", i.subtitle).put("ownerName", "YouTube Music").put("albumArtRef", quarters(i.thumb));
    }

    private static boolean usable(Item i) {
        return i.type == Item.ALBUM ? i.browseId.startsWith("MPREb_") : i.type == Item.ARTIST ? i.browseId.startsWith("UC")
                : i.type == Item.PLAYLIST ? Catalog.playlistId(i).length() > 0 : i.song != null;
    }

    private static <T> T wait(Future<T> f) throws IOException {
        try {
            return f.get();
        } catch (InterruptedException e) {
            throw new IOException("stopped");
        } catch (ExecutionException e) {
            throw new IOException(String.valueOf(e.getCause()));
        }
    }

    private Future<Page> searchLater(final String query, final String filter) {
        return parts.submit(new Callable<Page>() {
            public Page call() throws IOException {
                return catalog.search(query, filter);
            }
        });
    }

    private JSONObject search(String query, int max) throws IOException, JSONException {
        JSONArray entries = new JSONArray();
        if (query.trim().length() > 0) {
            Future<Page> artists = searchLater(query, YouTube.ARTISTS);
            Future<Page> albums = searchLater(query, YouTube.ALBUMS);
            int n = 0;
            for (Song s : catalog.search(query, YouTube.SONGS).songs()) {
                if (n++ < max) {
                    entries.put(new JSONObject().put("type", "1").put("track", track(s, 1)));
                }
            }
            for (Item i : found(artists, Item.ARTIST, max)) {
                entries.put(new JSONObject().put("type", "2").put("artist", artist(i)));
            }
            for (Item i : found(albums, Item.ALBUM, max)) {
                entries.put(new JSONObject().put("type", "3").put("album", album(i, "")));
            }
        }
        return new JSONObject().put("num_results", entries.length()).put("entries", entries);
    }

    private List<Item> found(Future<Page> f, int type, int max) {
        List<Item> r = new ArrayList<Item>();
        try {
            for (Item i : Catalog.items(wait(f), type)) {
                if (usable(i) && r.size() < max) {
                    r.add(i);
                }
            }
        } catch (IOException e) {
            log.info("search without one of its parts: " + e.getMessage());
        }
        return r;
    }

    /** The first song of a search, which is played more often than any other. */
    String top(String query) throws IOException {
        List<Song> songs = catalog.search(query, YouTube.SONGS).songs();
        return songs.isEmpty() ? "" : songs.get(0).videoId;
    }

    static String video(String id) {
        String v = id.length() == 12 ? id.substring(1) : id;
        return Song.isVideoId(v) ? v : "";
    }

    private Song song(String id) throws IOException {
        String v = video(id);
        return v.length() == 0 ? null : catalog.song(v);
    }

    private JSONObject fetchTrack(String nid) throws IOException, JSONException {
        Song s = song(nid);
        return s == null ? null : track(s, 1);
    }

    private JSONObject fetchAlbum(String nid) throws IOException, JSONException {
        if (nid.startsWith("BT")) {
            Song s = song(nid.substring(1));
            return s == null ? null : new JSONObject().put("albumId", nid).put("name", s.title).put("artist", s.artist)
                    .put("albumArtist", s.artist).put("albumArtRef", Art.of(s).length() == 0 ? "" : Art.address(Art.of(s)))
                    .put("trackCount", 1).put("tracks", new JSONArray().put(track(s, 1)));
        }
        if (!nid.startsWith("BMPREb_")) {
            return null;
        }
        Page p = catalog.album(nid.substring(1));
        JSONArray tracks = tracks(p.songs(), Integer.MAX_VALUE);
        int year = Catalog.year(p.subtitle + " " + p.secondSubtitle);
        for (int i = 0; i < tracks.length(); i++) {
            tracks.getJSONObject(i).put("albumArtist", p.artist).put("albumArtRef", art(p.thumb));
            if (year > 0) {
                tracks.getJSONObject(i).put("year", year);
            }
        }
        JSONObject o = new JSONObject().put("albumId", nid).put("name", p.title).put("artist", p.artist)
                .put("albumArtist", p.artist).put("albumArtRef", p.thumb.length() == 0 ? "" : Art.address(p.thumb))
                .put("trackCount", tracks.length()).put("tracks", tracks);
        return p.artistId.startsWith("UC") ? o.put("artistId", new JSONArray().put("A" + p.artistId)) : o;
    }

    private JSONObject fetchArtist(String nid, int topTracks, int related) throws IOException, JSONException {
        if (!nid.startsWith("AUC")) {
            return null;
        }
        Page p = catalog.artist(nid.substring(1));
        List<Future<Page>> more = new ArrayList<Future<Page>>();
        for (final Page.Section s : p.sections) {
            final boolean albums = !s.items.isEmpty() && s.items.get(0).type == Item.ALBUM;
            final boolean songs = s.style == Page.Section.LIST && s.moreBrowseId.startsWith("VL");
            // the page itself has only ten albums of a kind and five songs
            more.add(s.moreBrowseId.length() == 0 || !albums && !songs ? null : parts.submit(new Callable<Page>() {
                public Page call() throws IOException {
                    return songs ? catalog.start(s.moreBrowseId) : catalog.page(s.moreBrowseId, s.moreParams);
                }
            }));
        }
        List<Song> top = p.songs();
        Map<String, JSONObject> albums = new LinkedHashMap<String, JSONObject>();
        JSONArray others = new JSONArray();
        for (int n = 0; n < more.size(); n++) {
            List<Item> items = p.sections.get(n).items;
            if (more.get(n) != null) {
                try {
                    Page all = wait(more.get(n));
                    if (p.sections.get(n).style == Page.Section.LIST) {
                        top = all.songs().size() > top.size() ? all.songs() : top;
                    } else if (Catalog.items(all, Item.ALBUM).size() > items.size()) {
                        items = Catalog.items(all, Item.ALBUM);
                    }
                } catch (IOException e) {
                    log.info("artist with a short list: " + e.getMessage());
                }
            }
            for (Item i : items) {
                if (i.type == Item.ALBUM && usable(i)) {
                    albums.put(i.browseId, album(i, p.title));
                } else if (i.type == Item.ARTIST && usable(i) && others.length() < related) {
                    others.put(artist(i));
                }
            }
        }
        return new JSONObject().put("artistId", nid).put("name", p.title).put("artistBio", p.description)
                .put("artistArtRef", p.thumb.length() == 0 ? "" : Art.address(p.thumb))
                .put("topTracks", tracks(top, topTracks)).put("albums", new JSONArray(albums.values()))
                .put("related_artists", others);
    }

    // ---- Explore ----

    private JSONObject tab(int type, String genre, int max) throws IOException, JSONException {
        type = type < TABS.length ? type : 0;
        JSONArray groups = new JSONArray();
        Item g = genre.length() == 0 ? null : genre(genre);
        Page p = g != null ? catalog.page(g.browseId, g.params) : catalog.page(type == 1 ? "FEmusic_charts"
                : type == 2 ? "FEmusic_new_releases_albums" : "FEmusic_home", "");
        if (type == 1) {
            // the songs of the chart itself come first
            List<Item> lists = Catalog.items(p, Item.PLAYLIST);
            for (int i = 0; i < lists.size() && groups.length() == 0; i++) {
                if (usable(lists.get(i))) {
                    JSONArray songs = new JSONArray();
                    List<Song> chart = catalog.playlist(Catalog.playlistId(lists.get(i))).songs();
                    for (Song s : catalog.withoutVideos(chart.subList(0, Math.min(max, chart.size())))) {
                        songs.put(new JSONObject().put("track", track(s, 1)));
                    }
                    group(groups, lists.get(i).title, songs);
                }
            }
        }
        if (type == 1 && g == null) {
            // what else the page has are lists of music videos
            p = catalog.search("top hits", YouTube.PLAYLISTS);
        }
        for (Page.Section s : p.sections) {
            // the app shows a group as what its first thing is
            for (int kind : new int[] {Item.ALBUM, Item.PLAYLIST, Item.SONG}) {
                JSONArray a = new JSONArray();
                for (Item i : s.items) {
                    if (i.type == kind && usable(i) && a.length() < max) {
                        a.put(kind == Item.ALBUM ? new JSONObject().put("album", album(i, ""))
                                : kind == Item.PLAYLIST ? new JSONObject().put("playlist", playlist(i))
                                : new JSONObject().put("track", track(i.song, 1)));
                    }
                }
                if (type != 2 || g == null || kind == Item.ALBUM) {
                    group(groups, s.title.length() > 0 ? s.title : p.title, a);
                }
            }
        }
        if (groups.length() == 0 && g != null) {
            // YouTube has no new albums for this genre: its lists are better than an error
            return type == 0 ? new JSONObject().put("groups", groups) : tab(0, genre, max).put("tab_type", TABS[type]);
        }
        return new JSONObject().put("tab_type", TABS[type]).put("data_status", "OK").put("groups", groups);
    }

    private static void group(JSONArray to, String title, JSONArray entities) throws JSONException {
        if (entities.length() > 0) {
            to.put(new JSONObject().put("title", title).put("description", "").put("entities", entities));
        }
    }

    private List<Item> genreTiles() throws IOException {
        return Catalog.items(catalog.page("FEmusic_moods_and_genres", ""), Item.NAV);
    }

    private JSONArray genres() throws IOException, JSONException {
        JSONArray a = new JSONArray();
        for (Item g : genreTiles()) {
            a.put(new JSONObject().put("id", genreId(g.title)).put("name", g.title));
        }
        return a;
    }

    /** "Dance & electronic" is "DANCE_ELECTRONIC". */
    private static String genreId(String title) {
        return title.toUpperCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]+", "_").replaceAll("^_|_$", "");
    }

    private Item genre(String id) throws IOException {
        for (Item g : genreTiles()) {
            if (genreId(g.title).equals(id)) {
                return g;
            }
        }
        return null;
    }

    // ---- radio ----

    private List<Song> radio(JSONObject seed) throws IOException {
        String track = seed.optString("trackId", seed.optString("trackLockerId"));
        String album = seed.optString("albumId");
        String artist = seed.optString("artistId");
        String genre = seed.optString("genreId");
        if (video(track).length() > 0) {
            return catalog.mix(video(track));
        } else if (album.startsWith("BT")) {
            return catalog.mix(video(album.substring(1)));
        } else if (album.length() > 0) {
            List<Song> songs = catalog.album(album.substring(1)).songs();
            return songs.isEmpty() ? songs : catalog.mix(any(songs).videoId);
        } else if (artist.length() > 0) {
            Page p = catalog.artist(artist.substring(1));
            List<Song> songs = p.radioPlaylistId.length() == 0 ? new ArrayList<Song>()
                    : catalog.queue(p.radioVideoId, p.radioPlaylistId);
            return songs.size() > 1 || p.songs().isEmpty() ? songs : catalog.mix(any(p.songs()).videoId);
        }
        Item g = genre.length() == 0 ? null : genre(genre);
        Page p = g == null ? catalog.page("FEmusic_home", "") : catalog.page(g.browseId, g.params);
        List<Item> lists = new ArrayList<Item>();
        for (Item i : Catalog.items(p, Item.PLAYLIST)) {
            if (usable(i)) {
                lists.add(i);
            }
        }
        if (lists.isEmpty()) {
            return new ArrayList<Song>();
        }
        List<Song> songs = new ArrayList<Song>(catalog.playlist(Catalog.playlistId(any(lists))).songs());
        Collections.shuffle(songs);
        return songs;
    }

    private static <T> T any(List<T> list) {
        return list.get((int) (Math.random() * list.size()));
    }

    /** New songs for a station: without those just played, going on from the last of them when they run out. */
    private JSONArray songs(JSONObject seed, JSONArray played, int max) throws IOException, JSONException {
        Set<String> heard = new HashSet<String>();
        String last = "";
        for (int i = 0; played != null && i < played.length(); i++) {
            String v = video(played.getJSONObject(i).optString("id"));
            heard.add(v);
            last = last.length() == 0 ? v : last;
        }
        List<Song> r = new ArrayList<Song>();
        for (Song s : catalog.withoutVideos(radio(seed))) {
            if (heard.add(s.videoId)) {
                r.add(s);
            }
        }
        if (r.size() < 2 && last.length() > 0) {
            for (Song s : catalog.mix(last)) {
                if (heard.add(s.videoId)) {
                    r.add(s);
                }
            }
        }
        return tracks(r, max > 0 ? max : 25);
    }

    private JSONObject stationFeed(JSONObject sent) throws IOException, JSONException {
        JSONArray r = new JSONArray();
        JSONArray wanted = sent.optJSONArray("stations");
        for (int i = 0; wanted != null && i < wanted.length(); i++) {
            JSONObject w = wanted.getJSONObject(i);
            JSONObject kept = library.get(Library.STATIONS, w.optString("radioId"));
            JSONObject seed = w.optJSONObject("seed");
            seed = seed != null ? seed : kept == null ? null : kept.optJSONObject("seed");
            JSONObject station = new JSONObject().put("id", w.optString("radioId"));
            if (kept != null) {
                station.put("name", kept.optString("name")).put("clientId", kept.optString("clientId"));
            }
            seed = seed == null ? new JSONObject() : seed;
            r.put(station.put("seed", seed)
                    .put("tracks", songs(seed, w.optJSONArray("recentlyPlayed"), w.optInt("numEntries"))));
        }
        JSONObject mixes = sent.optJSONObject("mixes");
        if (mixes != null) {
            mixes(r, Math.min(MAX_MIXES, mixes.optInt("numSeeds")), mixes.optInt("numEntries"));
        }
        return new JSONObject().put("data", new JSONObject().put("stations", r));
    }

    /** Suggested mixes: from songs of the library, or from what YouTube recommends while that is empty. */
    private void mixes(JSONArray to, int count, int songs) throws IOException, JSONException {
        List<Song> seeds = new ArrayList<Song>();
        List<JSONObject> mine = library.list(Library.TRACKS);
        Collections.shuffle(mine);
        for (JSONObject t : mine) {
            String v = video(t.optString("id"));
            if (v.length() > 0 && seeds.size() < count) {
                seeds.add(new Song(v, t.optString("title"), t.optString("artist")));
            }
        }
        if (seeds.size() < count) {
            for (Song s : radio(new JSONObject())) {
                if (seeds.size() < count) {
                    seeds.add(s);
                }
            }
        }
        for (Song s : seeds) {
            JSONObject seed = new JSONObject().put("trackId", "T" + s.videoId);
            JSONArray tracks = songs(seed, null, songs);
            if (tracks.length() > 1) {
                to.put(new JSONObject().put("name", s.title).put("seed", seed).put("tracks", tracks)
                        .put("imageUrl", tracks.getJSONObject(0).getJSONArray("albumArtRef").length() == 0 ? ""
                                : tracks.getJSONObject(0).getJSONArray("albumArtRef").getJSONObject(0).getString("url")));
            }
        }
    }

    private JSONObject editStation(JSONObject sent) throws IOException, JSONException {
        JSONArray mutations = mutations(sent);
        for (int i = 0; i < mutations.length(); i++) {
            // Made for the queue behind a single song (AppCode), not by the user: only the last one is kept.
            JSONObject made = mutations.getJSONObject(i).optJSONObject("create");
            if (made != null && !mutations.getJSONObject(i).optBoolean("includeFeed")) {
                JSONArray old = new JSONArray();
                for (JSONObject s : library.list(Library.STATIONS)) {
                    if (s.optBoolean("pleQueue")) {
                        old.put(new JSONObject().put("delete", s.getString("id")));
                    }
                }
                library.change(Library.STATIONS, old, this);
                made.put("pleQueue", true);
            }
        }
        JSONArray r = library.change(Library.STATIONS, mutations, this);
        for (int i = 0; i < r.length(); i++) {
            JSONObject m = mutations.getJSONObject(i);
            JSONObject kept = library.get(Library.STATIONS, r.getJSONObject(i).getString("id"));
            if (kept != null) {
                JSONObject station = new JSONObject(kept.toString());
                if (m.optBoolean("includeFeed")) {
                    JSONObject seed = kept.optJSONObject("seed");
                    station.put("tracks", songs(seed == null ? new JSONObject() : seed, null, m.optInt("numEntries")));
                }
                r.getJSONObject(i).put("station", station);
            }
        }
        return new JSONObject().put("mutate_response", r);
    }

    // ---- playlists ----

    /** shortcut: changes YouTube makes to a followed playlist later are not sent, compare the songs when that is missed. */
    private JSONObject shared(JSONObject sent) throws IOException, JSONException {
        JSONArray wanted = sent.optJSONArray("entries");
        JSONArray r = new JSONArray();
        for (int i = 0; wanted != null && i < wanted.length(); i++) {
            JSONObject w = wanted.getJSONObject(i);
            String id = w.optString("shareToken");
            JSONArray entries = new JSONArray();
            JSONObject answer = new JSONObject().put("shareToken", id).put("responseCode", "OK")
                    .put("playlistEntry", entries);
            r.put(answer);
            if (w.optLong("updatedMin") > 0) {
                continue;
            }
            List<Song> songs = catalog.withoutVideos(catalog.playlist(id).songs());
            int start = (int) longNumber(w.optString("startToken"));
            int max = w.optInt("maxResults") > 0 ? w.optInt("maxResults") : 250;
            for (int n = start; n < songs.size() && n < start + max; n++) {
                entries.put(new JSONObject().put("id", id + "-" + n).put("clientId", id + "-" + n).put("playlistId", id)
                        .put("trackId", "T" + songs.get(n).videoId).put("source", 2)
                        .put("absolutePosition", String.format(Locale.US, "%06d", n))
                        .put("creationTimestamp", "1000000").put("lastModifiedTimestamp", "1000000")
                        .put("track", track(songs.get(n), n + 1)));
            }
            if (start + max < songs.size()) {
                // one for the whole answer; the app asks for one playlist at a time
                return new JSONObject().put("entries", r).put("nextPageToken", String.valueOf(start + max));
            }
        }
        return new JSONObject().put("entries", r);
    }

    @Override
    public void fill(String kind, JSONObject item) throws IOException, JSONException {
        if (Library.TRACKS.equals(kind)) {
            String v = video(item.optString("nid", item.optString("storeId", item.optString("id"))));
            if (v.length() == 0) {
                return;
            }
            if (!item.has("title") || !item.has("durationMillis")) {
                merge(catalog.song(v), item);
            }
            item.put("id", "L" + v).put("nid", "T" + v).put("storeId", "T" + v).put("trackType", 8);
        } else if (Library.ENTRIES.equals(kind) && !item.has("track")) {
            String v = video(item.optString("trackId"));
            JSONObject mine = library.get(Library.TRACKS, item.optString("trackId"));
            if (v.length() > 0 && mine == null) {
                Song s = catalog.song(v);
                if (s != null) {
                    item.put("track", track(s, 1)).put("source", 2);
                }
            }
        }
    }

    private static void merge(Song s, JSONObject item) throws JSONException {
        if (s != null) {
            JSONObject t = track(s, 1);
            for (java.util.Iterator<String> i = t.keys(); i.hasNext();) {
                String k = i.next();
                if (!item.has(k)) {
                    item.put(k, t.get(k));
                }
            }
        }
    }
}
