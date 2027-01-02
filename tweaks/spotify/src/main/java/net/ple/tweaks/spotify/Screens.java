package net.ple.tweaks.spotify;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** The screens Spotify 3 added: start page, charts, discover, activity, running. */
final class Screens {
    private static final int MAX_SHELVES = 12;
    private static final int MIN_TEMPO = 140;
    private static final int MAX_TEMPO = 190;
    private static final int TEMPO_STEP = 5;
    private static final String TEMPO = "rttb-view/v1/ple/";
    /** Genre of YouTube Music, name, line under it. */
    private static final String[][] MOMENTS = {
        {"energize", "Wake up", "Energy for the morning"},
        {"commute", "On the way", "Music for the road"},
        {"focus", "Focus", "Concentrate"},
        {"workout", "Workout", "Keep moving"},
        {"feel-good", "Feel good", "Songs for a good mood"},
        {"party", "Party", "Turn it up"},
        {"chill", "Chill", "Slow down"},
        {"sleep", "Sleep", "Good night"},
    };
    private static final String[][] RUNS = {
        {"running", "Running mix"}, {"pop", "Pop"}, {"rock", "Rock"}, {"edm", "Dance & electronic"},
        {"hip hop", "Hip-hop"},
    };
    private final Catalog catalog;
    private final Browse browse;
    private final Radio radio;
    private final Log log;

    Screens(Catalog catalog, Browse browse, Radio radio, Log log) {
        this.log = log;
        this.catalog = catalog;
        this.browse = browse;
        this.radio = radio;
    }

    /** {@code path} is what follows "hm://"; null when it is not one of these screens. */
    String answer(String path) throws IOException, JSONException {
        int q = path.indexOf('?');
        String p = q < 0 ? path : path.substring(0, q);
        if (p.startsWith("apollo-browse/v3/space/")) {
            return browse.space(decode(last(p)), number(path, "page", 0), number(path, "per_page", 50)).toString();
        }
        if (p.equals("intro/v1/startpage")) {
            return start(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)).toString();
        }
        if (p.startsWith("chartview/v1/chart/")) {
            return chart(decode(p.split("/")[3])).toString();
        }
        if (p.startsWith("chartview/v1/")) {
            return charts().toString();
        }
        if (p.startsWith("bartender2/v1/stories")) {
            return discover().toString();
        }
        if (p.startsWith("social-feed-view/v2/android/feed")) {
            return activity(path.contains("newer_than=")).toString();
        }
        if (p.startsWith("track-resolver/")) {
            return context(decode(Backend.param(path, "uri", ""))).toString();
        }
        if (p.startsWith(TEMPO)) {
            return tempo(decode(p.split("/")[3]), Integer.parseInt(last(p))).toString();
        }
        if (p.startsWith("rttb-view/v1/recommendation")) {
            return (p.endsWith("/setup") ? runs() : run(decode(last(p)))).toString();
        }
        return null;
    }

    private static String last(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String decode(String s) throws IOException {
        return URLDecoder.decode(s, "UTF-8");
    }

    private static int number(String uri, String name, int def) {
        try {
            return Integer.parseInt(Backend.param(uri, name, String.valueOf(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ------------------------------------------------------------------ start page

    /** The moment that suits an hour of the day. */
    static String moment(int hour) {
        return hour < 5 ? "sleep" : hour < 8 ? "energize" : hour < 10 ? "commute" : hour < 15 ? "focus"
                : hour < 17 ? "workout" : hour < 20 ? "feel-good" : hour < 22 ? "chill" : "sleep";
    }

    private static JSONObject moment(String id, String name, String line, int n, JSONArray contexts)
            throws JSONException {
        return new JSONObject().put("id", id).put("name", name).put("tagline", line).put("icon", "moment-icon-" + n % 7)
                .put("background", "ambience-" + n % 7).put("requestId", "ple").put("contexts", contexts);
    }

    private JSONObject context(Item i) throws JSONException {
        JSONObject o = entry(i);
        return new JSONObject().put("name", i.title).put("tagline", "").put("description", i.subtitle)
                .put("image", o.getString("image")).put("type", "AUDIO").put("uri", o.getString("uri"));
    }

    /** The shelves of the Spotify account; none without one or when it does not answer. */
    private List<Page.Section> home() throws JSONException {
        Spotify s = catalog.spotify;
        if (s != null && s.ready()) {
            try {
                return new ArrayList<Page.Section>(s.home());
            } catch (IOException e) {
                log.info("start page: " + e.getMessage());
            }
        }
        return new ArrayList<Page.Section>();
    }

    private JSONObject start(int hour) throws IOException, JSONException {
        JSONArray moments = new JSONArray();
        for (Page.Section s : home()) {
            JSONArray contexts = new JSONArray();
            for (Item i : s.items) {
                if (contexts.length() < 10 && i.type != Item.ARTIST) {
                    contexts.put(context(i));
                }
            }
            if (contexts.length() > 0 && moments.length() < MAX_SHELVES) {
                moments.put(moment("shelf" + moments.length(), s.title, "", moments.length(), contexts));
            }
        }
        if (moments.length() > 0) {
            return new JSONObject().put("moments", moments).put("currentMomentId", "shelf0")
                    .put("tests", new JSONObject().put("prefetch", false).put("cpi", false));
        }
        for (int m = 0; m < MOMENTS.length; m++) {
            JSONArray contexts = new JSONArray();
            for (Item i : browse.genreLists(MOMENTS[m][0])) {
                if (contexts.length() < 10 && entry(i) != null) {
                    contexts.put(context(i));
                }
            }
            // a moment without playlists makes the app fall over
            if (contexts.length() > 0) {
                moments.put(moment(MOMENTS[m][0], MOMENTS[m][1], MOMENTS[m][2], m, contexts));
            }
        }
        if (moments.length() == 0) {
            throw new IOException("no moods");
        }
        return new JSONObject().put("moments", moments).put("currentMomentId", moment(hour))
                .put("tests", new JSONObject().put("prefetch", false).put("cpi", false));
    }

    // ------------------------------------------------------------------ charts

    private JSONObject charts() throws IOException, JSONException {
        JSONArray items = new JSONArray();
        boolean spotify = catalog.spotify != null && catalog.spotify.ready();
        for (Item i : spotify ? catalog.spotify.charts() : browse.genreLists(Browse.TOP_LISTS)) {
            JSONObject o = entry(i);
            if (o != null) {
                items.put(new JSONObject().put("uri", "spotify:chart:" + last(o.getString("uri").replace(':', '/')))
                        .put("title", i.title).put("name", i.title)
                        .put("image_urls", new JSONArray().put(o.getString("image"))));
            }
        }
        return new JSONObject().put("blocks", new JSONArray().put(new JSONObject().put("type", "STATIC")
                .put("name", spotify ? "Spotify charts" : "YouTube Music charts").put("items", items)));
    }

    private JSONObject chart(String id) throws IOException, JSONException {
        String list = catalog.store.get("p:" + Bytes.hex(Ids.unbase62(id)));
        if (list.length() == 0 && catalog.spotify == null) {
            throw new IOException("unknown chart");
        }
        Page page = list.length() > 0 ? catalog.playlist(list) : catalog.spotify.playlist(id);
        JSONArray entries = new JSONArray();
        for (Song s : page.songs()) {
            int rank = entries.length() + 1;
            entries.put(new JSONObject().put("uri", track(s)).put("name", s.title).put("status", "EQUAL")
                    .put("playable", true).put("explicit", false).put("rank", rank).put("current_pos", rank)
                    .put("previous_pos", rank)
                    .put("artists", named(s.firstArtist(), "spotify:artist:" + Ids.base62(catalog.artistGid(s))))
                    .put("album", named(s.album.length() > 0 ? s.album : s.title,
                            "spotify:album:" + Ids.base62(Ids.album(s)))));
        }
        return new JSONObject().put("image_url", Browse.picture(catalog.cover('p', Ids.unbase62(id), page.thumb)))
                .put("rank_type", "POPULARITY").put("title", page.title).put("description", page.description)
                .put("new_entries_count", 0).put("duration", 0).put("entries", entries);
    }

    private static JSONArray named(String name, String uri) throws JSONException {
        return new JSONArray().put(new JSONObject().put("name", name).put("uri", uri));
    }

    // ------------------------------------------------------------------ discover and activity

    /** The shelves of YouTube Music's home and of its new releases. */
    private JSONArray discover() throws IOException, JSONException {
        JSONArray groups = new JSONArray();
        List<Page.Section> shelves = home();
        if (shelves.isEmpty()) {
            for (String page : new String[] {"FEmusic_home", "FEmusic_new_releases_albums"}) {
                shelves.addAll(catalog.page(page, "").sections);
            }
        }
        for (Page.Section s : shelves) {
            JSONArray stories = new JSONArray();
            for (Item i : s.items) {
                JSONObject o = stories.length() < 12 ? entry(i) : null;
                if (o != null) {
                    stories.put(new JSONObject().put("title", i.title).put("titleUri", o.getString("uri"))
                            .put("imageUrl", o.getString("image")).put("subtitle", i.subtitle)
                            .put("subtitleUri", o.getString("uri")));
                }
            }
            if (stories.length() > 0) {
                groups.put(new JSONObject().put("stories", stories).put("reason", new JSONObject()
                        .put("title", s.title.length() > 0 ? s.title : "New releases").put("titleUri", "")));
            }
        }
        return groups;
    }

    /** Nobody to follow here: the newest albums tell what is going on. */
    private JSONObject activity(boolean newer) throws IOException, JSONException {
        JSONArray stories = new JSONArray();
        long now = System.currentTimeMillis();
        if (!newer) {
            for (Item i : Catalog.items(catalog.page("FEmusic_new_releases_albums", ""), Item.ALBUM)) {
                JSONObject o = stories.length() < 30 ? entry(i) : null;
                if (o == null) {
                    continue;
                }
                String artist = i.subtitle.substring(i.subtitle.lastIndexOf('•') + 1).trim();
                String artistUri = "spotify:artist:" + Ids.base62(Ids.artist("", artist, catalog.store));
                String uri = o.getString("uri");
                JSONObject parent = new JSONObject().put("name", artist).put("image", "").put("uri", artistUri)
                        .put("type", "ARTIST");
                stories.put(new JSONObject().put("id", uri).put("description", "").put("album_uri", uri)
                        .put("artist_uri", artistUri).put("timestamp", now)
                        .put("author", new JSONObject().put("name", artist).put("image", o.getString("image"))
                                .put("uri", artistUri))
                        .put("resource", new JSONObject().put("name", i.title).put("image", o.getString("image"))
                                .put("uri", uri).put("type", "ALBUM").put("parent", parent))
                        .put("streams", new JSONObject().put("count", 0).put("include_requesting_user", false)
                                .put("users", new JSONArray())));
            }
        }
        return new JSONObject().put("stories", stories);
    }

    // ------------------------------------------------------------------ running

    private JSONObject runs() throws JSONException {
        JSONArray cards = new JSONArray();
        for (String[] r : RUNS) {
            cards.put(new JSONObject().put("card", new JSONObject()
                    .put("text", new JSONObject().put("items", new JSONArray()
                            .put(new JSONObject().put("text", r[1]).put("format", "plain").put("font", "primary"))))
                    .put("image", new JSONObject().put("uri", "http://o.scdn.co/run/" + Browse.genreId(r[0]))
                            .put("shape", "square").put("placeholder", "running"))
                    .put("link", new JSONObject().put("type", "internal").put("targetTitle", r[1])
                            .put("uri", "spotify:internal:running:mix:" + Browse.genreId(r[0])))
                    .put("enabled", true)));
        }
        return new JSONObject().put("title", "Running").put("spaces", new JSONArray().put(new JSONObject()
                .put("id", "running").put("title", "Running").put("space", new JSONObject().put("views",
                        new JSONObject().put("list", new JSONObject().put("orientation", "vertical")
                                .put("items", cards))))));
    }

    private static String query(String id) {
        for (String[] r : RUNS) {
            if (Browse.genreId(r[0]).equals(id)) {
                return r[0];
            }
        }
        return "running";
    }

    private JSONObject run(String id) throws JSONException {
        JSONObject lists = new JSONObject();
        for (int t = MIN_TEMPO; t <= MAX_TEMPO; t += TEMPO_STEP) {
            lists.put(String.valueOf(t), TEMPO + id + "/" + t);
        }
        return new JSONObject().put("image_url", "http://o.scdn.co/run/" + id).put("default_tempo", 160)
                .put("tracklists", lists);
    }

    /** YouTube does not know the tempo of a song, but people make playlists for one and name them after it. */
    private Item tempoList(String id, int tempo) throws IOException {
        String kind = query(id);
        Item other = null;
        for (String text : new String[] {kind + " " + tempo + " bpm", "running " + tempo + " bpm"}) {
            for (Item i : Catalog.items(catalog.search(text, YouTube.PLAYLISTS), Item.PLAYLIST)) {
                if (Browse.playlistId(i).length() > 0) {
                    if (names(i.title, tempo)) {
                        return i;
                    }
                    other = other == null ? i : other;
                }
            }
        }
        return other;
    }

    /** "160 BPM Running" names the tempo 160; "150-160 BPM" and "1600 songs" do not. */
    static boolean names(String title, int tempo) {
        return title.toLowerCase(Locale.US).matches("(.*[^0-9\\-–])?" + tempo + "\\s*bpm.*");
    }

    private JSONObject tempo(String id, int tempo) throws IOException, JSONException {
        Item list = tempoList(id, tempo);
        List<Song> songs = list == null ? new ArrayList<Song>() : catalog.playlist(Browse.playlistId(list)).songs();
        return new JSONObject().put("page_url", "hm://" + TEMPO + id + "/" + tempo)
                .put("tracks", tracks(songs, 100)).put("percentage_mapping", false).put("shuffle", false)
                .put("metadata", new JSONObject().put("context_description", query(id) + " " + tempo + " BPM"));
    }

    byte[] runPicture(String id) throws IOException {
        Item list = tempoList(id, 160);
        byte[] cover = list == null ? null
                : catalog.cover('p', Ids.playlist(Browse.playlistId(list), catalog.store), list.thumb);
        if (cover == null) {
            throw new IOException("no picture for " + id);
        }
        return cover;
    }

    // ------------------------------------------------------------------ shared

    /** The songs of an album, artist, playlist or song, as the player takes them. */
    private JSONObject context(String uri) throws IOException, JSONException {
        return new JSONObject().put("entity_uri", uri).put("uri", uri).put("metadata", new JSONObject())
                .put("pages", new JSONArray().put(new JSONObject().put("page_url", "")
                        .put("tracks", tracks(radio.songsOf(uri), 200))));
    }

    static String track(Song s) {
        return "spotify:track:" + Ids.base62(Ids.track(s));
    }

    JSONArray tracks(List<Song> songs, int max) throws JSONException {
        return tracks(catalog, songs, max);
    }

    static JSONArray tracks(Catalog catalog, List<Song> songs, int max) throws JSONException {
        JSONArray r = new JSONArray();
        for (Song s : songs) {
            if (r.length() < max) {
                r.put(new JSONObject().put("uri", track(s)).put("uid", "ple" + r.length())
                        .put("album_uri", "spotify:album:" + Ids.base62(Ids.album(s)))
                        .put("artist_uri", "spotify:artist:" + Ids.base62(catalog.artistGid(s)))
                        .put("metadata", new JSONObject().put("title", s.title).put("artist_name", s.firstArtist())
                                .put("album_title", s.album.length() > 0 ? s.album : s.title)
                                .put("image_url", Backend.image(catalog.cover(s)))));
            }
        }
        return r;
    }

    /** Where a tile leads and its picture: {uri, image}, or null for what Spotify has no screen for. */
    private JSONObject entry(Item i) throws JSONException {
        if (i.song != null) {
            return new JSONObject().put("uri", "spotify:album:" + Ids.base62(Ids.album(i.song)))
                    .put("image", Browse.picture(catalog.cover(i.song)));
        }
        byte[] gid = Ids.of(i, catalog.store);
        if (gid == null) {
            return null;
        }
        if (i.type == Item.ALBUM) {
            return new JSONObject().put("uri", "spotify:album:" + Ids.base62(gid))
                    .put("image", Browse.picture(catalog.cover('a', gid, i.thumb)));
        }
        if (i.type == Item.ARTIST) {
            return new JSONObject().put("uri", "spotify:artist:" + Ids.base62(gid))
                    .put("image", Browse.picture(catalog.cover('r', gid, i.thumb)));
        }
        if (i.type == Item.PLAYLIST) {
            catalog.store.put("pn:" + Ids.base62(gid), i.title);
            return new JSONObject().put("uri", Ids.playlistUri(i, gid))
                    .put("image", Browse.picture(catalog.cover('p', gid, i.thumb)));
        }
        return null;
    }
}
