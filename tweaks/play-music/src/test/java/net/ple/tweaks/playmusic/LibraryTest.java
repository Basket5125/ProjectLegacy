package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class LibraryTest {
    private static final Log LOG = new Log() {
        public void info(String message) { }

        public void debug(String message) { }

        public void tell(String title, String text) { }
    };
    private static final Library.Filler NOTHING = new Library.Filler() {
        public void fill(String kind, JSONObject item) { }
    };
    @TempDir
    File folder;
    private File file;
    private Library library;

    @BeforeEach
    public void setUp() throws Exception {
        file = new File(folder, "library.json");
        library = new Library(file, LOG);
    }

    private String change(String kind, String mutation) throws Exception {
        JSONObject r = library.change(kind, new JSONArray("[" + mutation + "]"), NOTHING).getJSONObject(0);
        assertEquals("OK", r.getString("response_code"));
        return r.getString("id");
    }

    private String order(String playlist) {
        TreeMap<String, String> t = new TreeMap<String, String>();
        for (JSONObject e : library.list(Library.ENTRIES)) {
            if (playlist.equals(e.optString("playlistId"))) {
                t.put(e.getString("absolutePosition"), e.getString("clientId"));
            }
        }
        StringBuilder s = new StringBuilder();
        for (String c : t.values()) {
            s.append(c);
        }
        return s.toString();
    }

    private String entry(String playlist, String client, String before, String after) throws Exception {
        return change(Library.ENTRIES, "{create:{playlistId:'" + playlist + "',clientId:'" + client
                + "',precedingEntryId:'" + before + "',followingEntryId:'" + after + "'}}");
    }

    @Test
    public void playlistKeepsItsOrderAndSurvivesARestart() throws Exception {
        String p = change(Library.PLAYLISTS, "{create:{name:'Mine',clientId:'p'}}");
        String other = change(Library.PLAYLISTS, "{create:{name:'Other',clientId:'o'}}");
        entry(other, "x", "", "");
        entry(p, "a", "", "");
        entry(p, "b", "a", "");
        entry(p, "c", "b", "");
        entry(p, "d", "a", "b");
        entry(p, "e", "", "a");
        String f = entry(p, "f", "a", "");
        assertEquals("eafdbc", order(p));
        change(Library.ENTRIES, "{update:{id:'" + f + "',precedingEntryId:'c'}}");
        assertEquals("eadbcf", order(p));
        library = new Library(file, LOG);
        assertEquals("eadbcf", order(p));
        change(Library.PLAYLISTS, "{delete:'" + p + "'}");
        assertEquals("", order(p));
        assertEquals("x", order(other));
    }

    @Test
    public void feedHasWhatChangedSince() throws Exception {
        String a = change(Library.TRACKS, "{create:{title:'A',clientId:'1'}}");
        assertEquals(a, change(Library.TRACKS, "{create:{title:'A',clientId:'1'}}"), "a repeated request adds nothing");
        change(Library.TRACKS, "{create:{title:'B',clientId:'2'}}");
        JSONObject first = library.feed(Library.TRACKS, 0, 0, 1);
        assertEquals("1", first.getString("nextPageToken"));
        JSONObject second = library.feed(Library.TRACKS, 0, 1, 1);
        assertTrue(!second.has("nextPageToken"));
        long since = second.getJSONObject("data").getJSONArray("items").getJSONObject(0).getLong("lastModifiedTimestamp");
        assertEquals(0, library.feed(Library.TRACKS, since, 0, 9).getJSONObject("data").getJSONArray("items").length());
        change(Library.TRACKS, "{delete:'" + a + "'}");
        assertNull(library.get(Library.TRACKS, a));
        JSONArray changed = library.feed(Library.TRACKS, since, 0, 9).getJSONObject("data").getJSONArray("items");
        assertTrue(changed.length() == 1 && changed.getJSONObject(0).getBoolean("deleted"));
        assertEquals(1, library.feed(Library.TRACKS, 0, 0, 9).getJSONObject("data").getJSONArray("items").length());
        JSONObject r = library.change(Library.TRACKS, new JSONArray("[{update:{id:'none',rating:'5'}}]"), NOTHING)
                .getJSONObject(0);
        assertEquals("INVALID_REQUEST", r.getString("response_code"));
    }

    @Test
    public void placesAlwaysFit() {
        List<String> places = new ArrayList<String>();
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 3000; i++) {
            int n = i % 3 == 0 ? places.size() : i % 7 == 0 ? 0 : random.nextInt(places.size() + 1);
            String a = n == 0 ? "" : places.get(n - 1);
            String b = n == places.size() ? "" : places.get(n);
            String p = Library.between(a, b);
            assertTrue(p.compareTo(a) > 0 && (b.length() == 0 || p.compareTo(b) < 0), a + " " + p + " " + b);
            places.add(n, p);
        }
    }

    @Test
    public void unreadableFileIsKept() throws Exception {
        java.io.FileOutputStream out = new java.io.FileOutputStream(file);
        out.write("{broken".getBytes("UTF-8"));
        out.close();
        assertEquals(0, new Library(file, LOG).list(Library.TRACKS).size());
        assertTrue(new File(file.getPath() + ".bad").exists());
    }
}
