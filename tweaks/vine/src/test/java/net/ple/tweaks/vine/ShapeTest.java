package net.ple.tweaks.vine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.KeyValueStore;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShapeTest {
    private static final String ID = "ffb19425a32449d65e572816f79ebe7dd08b054d08ff47ccd27fe662d40ce708";
    private static final String BACH = "81acbb70475b8b715c38d072ce93769ca275783d187990117ec0c01ea849bf95";

    @TempDir
    Path dir;

    private static final class Store implements KeyValueStore {
        final Map<String, String> all = new HashMap<>();

        @Override
        public String get(String key) {
            return all.get(key);
        }

        @Override
        public void put(String key, String value) {
            all.put(key, value);
        }

        @Override
        public void remove(String key) {
            all.remove(key);
        }

        @Override
        public Set<String> keys() {
            return all.keySet();
        }
    }

    private static JSONObject video() {
        return new JSONObject().put("id", ID).put("pubkey", BACH).put("d_tag", "ip1dd9tAlmw")
                .put("title", "Girlfriend. \ud83d\ude33 w/nostr:npub1y8he32qm670wlu03ctqz2y6e7k54sjr3msg373exrqwlsd9x0q6qyq0lmdy #KingBach")
                .put("video_url", "https://media.divine.video/" + ID).put("author_name", "KingBach")
                .put("thumbnail", "https://media.divine.video/" + ID + ".jpg").put("published_at", 1458771798L)
                .put("loops", 122987).put("embedded_likes", 183830)
                .put("tags", new JSONArray().put(new JSONArray().put("loops").put("8443388")));
    }

    @Test
    void theNumberOfAPostIsTheOneItHadOnVine() {
        assertEquals(929068513891602432L, Ids.decode("bjHh0zHdgZT"));
        assertEquals("bjHh0zHdgZT", Ids.encode(929068513891602432L));
        assertEquals(-1, Ids.decode("no-vine"));
        assertEquals(-1, Ids.decode(""));
    }

    @Test
    void otherNumbersAreFoundAgainAfterARestart() {
        File f = dir.resolve("ids.txt").toFile();
        long n = new Ids(f).of(BACH);
        assertTrue(n > 0);
        assertEquals(BACH, new Ids(f).hex(n));
        assertNull(new Ids(f).hex(5));
    }

    @Test
    void aVideoInTheWordsOfVine() {
        Me me = new Me(new Store());
        Shape shape = new Shape(new Ids(dir.resolve("ids.txt").toFile()), me);
        JSONObject v = shape.video(video());
        assertEquals("Girlfriend. \ud83d\ude33 #KingBach ", v.getString("description"));
        JSONObject tag = v.getJSONArray("entities").getJSONObject(0);
        assertEquals("KingBach", tag.getString("title"));
        assertEquals("[14,23]", tag.getJSONArray("range").toString());
        assertEquals("http://api.vineapp.com/ple/video/" + ID + ".mp4", v.getString("videoUrl"));
        assertEquals("http://api.vineapp.com/ple/image/" + ID + ".jpg", v.getString("thumbnailUrl"));
        assertEquals(8443388.5, v.getJSONObject("loops").getDouble("count"));
        assertEquals("2016-03-23T22:23:18.000000", v.getString("created"));
        assertEquals(0, v.getInt("liked"));
        me.keep("likes", ID, video());
        v = shape.video(me.posts("likes").get(0));
        assertEquals(1, v.getInt("liked"));
        assertEquals(183831, v.getJSONObject("likes").getInt("count"));
        me.keep("likes", ID, null);
        assertTrue(me.posts("likes").isEmpty());
    }

    @Test
    void picturesKeepTheirAddress() {
        String p = Shape.picture("https://example.com/a b.png?x=1");
        assertEquals("https://example.com/a b.png?x=1",
                Shape.pictureUrl(p.substring(p.lastIndexOf('/') + 1, p.length() - 4)));
        assertEquals("", Shape.picture("http://example.com/a.png"));
        assertNull(Shape.pictureUrl("zz"));
    }
}
