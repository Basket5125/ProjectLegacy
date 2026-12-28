package net.ple.tweaks.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.ple.sdk.KeyValueStore;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

/** Sample JSON below is made up in today's shapes; no real account data. */
public class FeedTest {
    private final Map<String, String> stored = new HashMap<String, String>();
    private final KeyValueStore store = (KeyValueStore) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {KeyValueStore.class}, (p, m, a) -> m.getName().equals("get") ? stored.get((String) a[0])
                    : m.getName().equals("put") ? stored.put((String) a[0], (String) a[1]) : null);

    private static JSONObject page(String next, int... ids) throws Exception {
        JSONArray items = new JSONArray();
        for (int i : ids) {
            items.put(new JSONObject().put("id", i + "_9"));
        }
        return new JSONObject().put("items", items).put("next_max_id", next);
    }

    private static String ids(JSONObject page) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < page.getJSONArray("items").length(); i++) {
            b.append(Posts.number(page.getJSONArray("items").getJSONObject(i).getString("id"))).append(' ');
        }
        return b.toString();
    }

    @Test
    public void refreshStartsWithNewPosts() throws Exception {
        Seen s = new Seen(store, "k");
        s.fresh(page("a", 1, 2, 3, 4), true);
        s.passed("a");
        assertEquals("5 6 7 8 ", ids(s.fresh(page("b", 1, 2, 5, 6, 7, 8), true)));
        assertEquals("9 1 2 3 ", ids(new Seen(store, "k").fresh(page("c", 1, 2, 3, 4, 9), true)));
        assertEquals("3,4", s.newest(2));
    }

    @Test
    public void firstPageIsShownAtMostTwice() throws Exception {
        Seen s = new Seen(store, "k");
        s.fresh(page("a", 1, 2), true);
        assertEquals("1 2 3 4 5 ", ids(s.fresh(page("a", 1, 2, 3, 4, 5), true)));
        assertEquals("3 4 5 6 ", ids(s.fresh(page("a", 1, 2, 3, 4, 5, 6), true)));
    }

    @Test
    public void limitsCalls() {
        Limit l = new Limit();
        long now = 100 * Cache.STALE;
        for (int i = 0; i < Limit.BURST; i++) {
            assertEquals(0, l.count(store, now));
        }
        assertEquals(Limit.STEP, l.count(store, now));
        for (int i = Limit.BURST + 1; i < Limit.HOUR; i++) {
            l.count(store, now + Cache.MINUTE);
        }
        assertTrue(l.left(store, now + Cache.MINUTE) > 50 * Cache.MINUTE);
        assertEquals(0, l.left(store, now + 62 * Cache.MINUTE));
        stored.put("calls_today", "100:" + Limit.DAY);
        assertTrue(new Limit().left(store, now) > 0);
        assertEquals(0, new Limit().left(store, now + Cache.STALE));
        for (int i = 0; i < Limit.CHANGES; i++) {
            assertEquals(0, l.change(false, now));
        }
        assertTrue(l.change(false, now) > 0);
        assertEquals(0, l.change(true, now));
    }

    @Test
    public void postsAreCutDown() throws Exception {
        JSONObject p = Slim.post(new JSONObject("{\"id\":\"1_2\",\"junk\":{\"a\":1},\"caption\":{\"text\":\"t\",\"junk\":1,"
                + "\"user\":{\"pk_id\":\"2\",\"username\":\"a\",\"junk\":1}},\"user\":{\"pk\":2,\"username\":\"a\"},"
                + "\"usertags\":{\"in\":[{\"user\":{\"pk\":3},\"position\":[0.5,0.5]}]},\"image_versions2\":{\"candidates\":["
                + "{\"url\":\"big\",\"width\":1440,\"height\":1800},{\"url\":\"a\",\"width\":1080,\"height\":1350},"
                + "{\"url\":\"b\",\"width\":1000,\"height\":1250},{\"url\":\"square\",\"width\":640,\"height\":640},"
                + "{\"url\":\"c\",\"width\":320,\"height\":400}]}}"));
        assertFalse(p.toString().contains("junk"));
        assertEquals("2", p.getJSONObject("caption").getJSONObject("user").getString("pk"));
        assertEquals(1, p.getJSONObject("usertags").getJSONArray("in").length());
        JSONArray c = p.getJSONObject("image_versions2").getJSONArray("candidates");
        assertEquals("a", c.getJSONObject(0).getString("url"));
        assertEquals("c", c.getJSONObject(1).getString("url"));
        assertEquals(2, c.length());
    }
}
