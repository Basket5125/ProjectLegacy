package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpotifyTest {
    @TempDir
    File dir;

    private static Song song(String id, String title, String artist, int seconds) {
        Song s = new Song(id, title, artist);
        s.durationSec = seconds;
        return s;
    }

    @Test
    void takesTheSameRecording() {
        Song wanted = song("", "Bohemian Rhapsody - Remastered 2011", "Queen", 354);
        Song live = song("live", "Bohemian Rhapsody (Live Aid)", "Queen", 149);
        Song cover = song("cover", "Bohemian Rhapsody", "Panic! At The Disco", 361);
        Song right = song("right", "Bohemian Rhapsody", "Queen", 355);
        assertSame(right, Match.best(wanted, Arrays.asList(live, cover, right), Match.GOOD));
        assertNull(Match.best(wanted, Arrays.asList(live, cover), Match.GOOD));
        assertEquals("Bohemian Rhapsody Queen", Match.query(wanted));
    }

    @Test
    void aBareTitleComesBeforeVideosAndRemixes() {
        Song wanted = song("", "Kalinka", "Majki", 189);
        Song clip = song("clip", "Kalinka (Official Video)", "Majki", 189);
        Song video = song("video", "Kalinka", "Majki", 189);
        video.video = true;
        Song remix = song("remix", "Kalinka (Remix)", "Majki", 189);
        Song right = song("right", "Kalinka", "Majki", 192);
        assertSame(right, Match.choose(wanted, Arrays.asList(clip, video, remix, right)));
        assertSame(clip, Match.choose(wanted, Arrays.asList(video, clip)));
        assertSame(video, Match.choose(wanted, Arrays.asList(video)));
        assertSame(remix, Match.choose(song("", "Kalinka - Remix", "Majki", 189), Arrays.asList(right, remix)));
    }

    @Test
    void onlySongsOfAListCanBeChanged() {
        byte[] spotify = change(2, "spotify:track:7tFiyTwD0nx5a1eklYtX2J");
        assertTrue(Spotify.songsOnly(spotify));
        assertFalse(Spotify.songsOnly(change(2, "spotify:track:" + Ids.base62(Ids.track("dQw4w9WgXcQ")))));
        assertFalse(Spotify.songsOnly(change(6, "")));
        assertFalse(Spotify.songsOnly(new byte[0]));
    }

    private static byte[] change(int kind, String uri) {
        Proto add = new Proto().msg(2, new Proto().str(1, uri));
        return new Proto().bytes(1, new byte[24]).msg(2, new Proto().msg(2, new Proto().num(1, kind).msg(2, add))).build();
    }

    @Test
    void accentsAndSignsDoNotMatter() {
        assertTrue(Match.score(song("", "w ogień", "lovebombing, Julia Wieniawa", 146),
                song("x", "W ogien!", "lovebombing & Julia Wieniawa", 147)) >= Match.GOOD);
        assertEquals("lodz", Match.plain("Łódź"));
    }

    @Test
    void tellsSpotifyFromYouTube() {
        assertTrue(Spotify.mine("spotify:track:7tFiyTwD0nx5a1eklYtX2J"));
        assertTrue(Spotify.mine("spotify:user:spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"));
        assertFalse(Spotify.mine("spotify:track:" + Ids.base62(Ids.track("dQw4w9WgXcQ"))));
        assertFalse(Spotify.mine("spotify:user:youtubemusic:playlist:37i9dQZF1DXcBWIGoYBM5M"));
        assertFalse(Spotify.mine("spotify:genre:chill"));
    }

    @Test
    void picturesOfSpotifyHaveSizesToo() {
        byte[] album = Bytes.unhex("ab67616d00001e02e8b066f70c206551210d902b");
        assertEquals("ab67616d0000b273e8b066f70c206551210d902b", Bytes.hex(Ids.sized(album, Ids.LARGE)));
        assertEquals("ab67616d00004851e8b066f70c206551210d902b", Bytes.hex(Ids.sized(album, Ids.SMALL)));
        byte[] old = Bytes.unhex("7a746d72be9e20ff34b0412d98135fc4958aef6e");
        assertArrayEquals(old, Ids.sized(old, Ids.LARGE));
    }

    @Test
    void shelvesOfTheStartPage() throws Exception {
        List<Page.Section> s = Spotify.shelves(new JSONObject("{'body':[".replace('\'', '"')
                + head("Empty") + "," + head("Yours") + ","
                + card("spotify:playlist:37i9dQZF1Epo7VW9lMHRcZ", "On Repeat") + ","
                + card("spotify:show:37i9dQZF1Epo7VW9lMHRcZ", "A podcast") + "]}"));
        assertEquals(1, s.size());
        assertEquals("Yours", s.get(0).title);
        assertEquals(1, s.get(0).items.size());
        Item i = s.get(0).items.get(0);
        assertEquals("spotify:user:spotify:playlist:37i9dQZF1Epo7VW9lMHRcZ", Ids.playlistUri(i, i.gid));
    }

    private static String head(String title) {
        return "{\"component\":{\"id\":\"glue:sectionHeader\"},\"text\":{\"title\":\"" + title + "\"}}";
    }

    private static String card(String uri, String title) {
        return "{\"component\":{\"id\":\"glue2:card\"},\"text\":{\"title\":\"" + title + "\"},\"target\":{\"uri\":\""
                + uri + "\"}}";
    }

    /** The account is only looked at: nothing that changes it may leave the phone. */
    @Test
    void changesStayOut() throws Exception {
        Web none = new Web() {
            public String postJson(String url, String json, Map<String, String> headers) {
                throw new AssertionError(url);
            }

            public byte[] get(String url, String userAgent, String range) {
                throw new AssertionError(url);
            }

            public Answer send(String method, String url, Map<String, String> headers, byte[] body) {
                throw new AssertionError(url);
            }
        };
        Log log = new Log() {
            public void info(String m) { }

            public void debug(String m) { }

            public void tell(String title, String text) { }
        };
        Catalog c = new Catalog(new YouTube(none, "en", "US"), new Store(new File(dir, "ids.txt")));
        c.spotify = new Spotify(new Account(none, new File(dir, "account.txt")), c.store, "US", new File(dir, "home.txt"), null, log);
        Backend b = new Backend(c, null, null, dir, log);
        for (String uri : new String[] {"hm://collection/collection/me", "hm://playlist/user/me/rootlist/changes",
            "hm://playlist/user/me/playlist/37i9dQZF1DXcBWIGoYBM5M/changes", "hm://playlist/user/me"}) {
            Mercury m = new Mercury();
            m.method = "PUT";
            m.uri = uri;
            assertEquals(403, b.answer(m).status, uri);
        }
    }

    @Test
    void theAccountIsForgottenOnSignOut() throws Exception {
        File f = new File(dir, "account.txt");
        new Lines(f).write("{\"refresh\":\"r\",\"device\":\"d\",\"user\":\"someone\"}\n");
        Account a = new Account(null, f);
        assertTrue(a.signedIn());
        assertEquals("someone", a.user());
        a.signOut();
        assertFalse(new Account(null, f).signedIn());
        assertEquals("", new Account(null, f).user());
        assertEquals("d", new Account(null, f).device());
    }

    @Test
    void leavesOutWhatIsNotShown() {
        String json = "{\"a\":1,\"users\":{\"x\":\"}\\\"{\",\"y\":{\"z\":2}},\"b\":{\"c\":3}}";
        assertEquals("{\"a\":1,\"users\":{},\"b\":{\"c\":3}}",
                Bytes.utf8(Spotify.without(Bytes.utf8(json), "users", "genres")));
        String broken = "{\"users\":{\"x\":1";
        assertEquals(broken, Bytes.utf8(Spotify.without(Bytes.utf8(broken), "users")));
    }

    @Test
    void aStationTellsItsSongs() {
        JSONObject about = new JSONObject().put("title", "Money").put("artist_name", "Pink Floyd")
                .put("album_title", "The Dark Side").put("image_url", "spotify:image:ab67616d0000b273ce4f1737bc8a646c8c4bd25a");
        JSONObject song = new JSONObject().put("uri", "spotify:track:7snQQk1zcKl8gZ92AnueZW")
                .put("album_uri", "spotify:album:28yHV3Gdg30AiB8h8em1eW")
                .put("artist_uri", "spotify:artist:3qm84nBOXUEQ2vnTfUTTFC").put("metadata", about);
        List<Song> songs = Spotify.stationSongs(new org.json.JSONArray().put(song)
                .put(new JSONObject().put("uri", "spotify:episode:7snQQk1zcKl8gZ92AnueZW")));
        assertEquals(1, songs.size());
        assertEquals("Money", songs.get(0).title);
        assertEquals("28yHV3Gdg30AiB8h8em1eW", Ids.base62(songs.get(0).albumGid));
        assertEquals("https://i.scdn.co/image/ab67616d0000b273ce4f1737bc8a646c8c4bd25a", songs.get(0).thumb);
    }

    @Test
    void theStartPageIsKept() {
        Item i = new Item();
        i.type = Item.PLAYLIST;
        i.gid = Ids.unbase62("1MTQRrGl7dsa19LcRWfoP0");
        i.title = "Mix \"1\"";
        i.owner = "spotify";
        Page.Section s = new Page.Section();
        s.title = "Made for you";
        s.items.add(i);
        List<Page.Section> back = Spotify.saved(new org.json.JSONArray(Spotify.save(Arrays.asList(s)).toString()));
        assertEquals("Made for you", back.get(0).title);
        assertEquals("Mix \"1\"", back.get(0).items.get(0).title);
        assertArrayEquals(i.gid, back.get(0).items.get(0).gid);
    }

    @Test
    void oneQuestionForManySongsAskedAtOnce() throws Exception {
        java.util.concurrent.atomic.AtomicInteger questions = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger entries = new java.util.concurrent.atomic.AtomicInteger();
        Web web = new Web() {
            public String postJson(String url, String json, Map<String, String> headers) {
                return "{}";
            }

            public byte[] get(String url, String userAgent, String range) {
                return new byte[0];
            }

            public Answer send(String method, String url, Map<String, String> headers, byte[] body)
                    throws java.io.IOException {
                if (url.contains("clienttoken")) {
                    return new Answer(200, new Proto().msg(2, new Proto().str(1, "c").num(3, 7200)).build());
                }
                if (url.contains("api/token")) {
                    return new Answer(200, Bytes.utf8("{\"access_token\":\"a\",\"expires_in\":3600}"));
                }
                questions.incrementAndGet();
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
                Proto list = new Proto();
                for (byte[] q : Proto.parse(body).all(2)) {
                    entries.incrementAndGet();
                    String uri = Proto.parse(q).str(1);
                    byte[] gid = Ids.unbase62(uri.substring(uri.lastIndexOf(':') + 1));
                    list.msg(3, new Proto().str(2, uri).msg(3, new Proto().bytes(2, new Proto().bytes(1, gid)
                            .str(2, "Song").msg(3, new Proto().bytes(1, gid).str(2, "Album"))
                            .msg(4, new Proto().bytes(1, gid).str(2, "Artist")).build())));
                }
                return new Answer(200, new Proto().msg(2, list).build());
            }
        };
        File file = new File(dir, "a.txt");
        java.nio.file.Files.write(file.toPath(),
                Bytes.utf8("{\"refresh\":\"r\",\"device\":\"d\",\"user\":\"u\"}\n"));
        Spotify s = new Spotify(new Account(web, file), new Store(new File(dir, "ids2.txt")), "US",
                new File(dir, "home.txt"), null, null);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(20);
        List<java.util.concurrent.Future<Song>> all = new java.util.ArrayList<java.util.concurrent.Future<Song>>();
        for (int i = 0; i < 40; i++) {
            byte[] gid = new byte[16];
            gid[5] = (byte) (1 + i % 20); // each song twice
            all.add(pool.submit(() -> s.song(gid)));
        }
        for (java.util.concurrent.Future<Song> f : all) {
            assertEquals("Song", f.get(10, java.util.concurrent.TimeUnit.SECONDS).title);
        }
        pool.shutdown();
        assertEquals(20, entries.get());
        assertTrue(questions.get() <= 4, "questions: " + questions);
    }
}
