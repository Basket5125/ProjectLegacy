package net.ple.tweaks.vine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShortsTest {
    private static final long LAST_VINE = 1440000000000000000L;

    @TempDir
    Path dir;

    private static List<Long> number(Order o, String source, int page, long time, String... names) {
        List<JSONObject> videos = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (String n : names) {
            videos.add(new JSONObject().put("postId", 1).put("myRepostId", 0));
            ids.add(Ids.fromYouTube(n));
        }
        o.number("graph", source, page, videos, ids, time);
        List<Long> out = new ArrayList<>();
        for (JSONObject v : videos) {
            assertEquals(v.getString("postIdStr"), String.valueOf(v.getLong("postId")));
            out.add(v.getLong("postId"));
        }
        return out;
    }

    @Test
    void idsOfYouTubeComeBack() {
        for (String name : Arrays.asList("dQw4w9WgXcQ", "-_abcDEF012", "UCuAXFkgsw1L7xaCfnd5JJOw")) {
            String id = Ids.fromYouTube(name);
            assertTrue(Ids.isHex(id));
            assertEquals(name, Ids.youTube(id));
        }
        assertNull(Ids.youTube("ffb19425a32449d65e572816f79ebe7dd08b054d08ff47ccd27fe662d40ce708"));
        assertNull(Ids.youTube(null));
    }

    @Test
    void countsAsYouTubeWritesThem() {
        assertEquals(1234, Shorts.count("1,234"));
        assertEquals(1200000, Shorts.count("1.2M"));
        assertEquals(37000, Shorts.count("37K"));
    }

    @Test
    void answersToACommentAreNoNextPage() {
        String more = "{'continuationItemRenderer':{'continuationEndpoint':{'continuationCommand':{'token':'%s'}}}}";
        String thread = "{'commentThreadRenderer':{'replies':{'contents':[" + String.format(more, "answers") + "]}}}";
        String all = "{'onResponseReceivedEndpoints':[{'reloadContinuationItemsCommand':{'continuationItems':[%s]}}]}";
        assertNull(Shorts.nextComments(new JSONObject(String.format(all, thread).replace('\'', '"'))));
        assertEquals("page2", Shorts.nextComments(new JSONObject(
                String.format(all, thread + "," + String.format(more, "page2")).replace('\'', '"'))));
    }

    @Test
    void listsStayInTheirOrder() {
        File file = dir.resolve("order.txt").toFile();
        Order o = new Order(file);
        assertFalse(o.has("graph"));
        List<Long> first = number(o, "shorts", 1, 1000, "aaaaaaaaaaa", "bbbbbbbbbbb");
        List<Long> second = number(o, "shorts", 2, 1030, "ccccccccccc");
        List<Long> refreshed = number(o, "shorts", 1, 1060, "ddddddddddd", "bbbbbbbbbbb");
        assertTrue(first.get(0) > first.get(1));
        assertTrue(first.get(1) > second.get(0), "the second page goes below the first");
        assertTrue(second.get(0) > LAST_VINE);
        assertTrue(refreshed.get(0) > first.get(0), "a new video goes to the top");
        assertEquals(first.get(1), refreshed.get(1), "a video that is there stays one video");

        o = new Order(file);
        assertTrue(o.has("graph"));
        assertEquals(Ids.fromYouTube("ccccccccccc"), o.hex(second.get(0)));
        List<Long> other = number(o, "vine", 1, 1060, "bbbbbbbbbbb");
        assertTrue(other.get(0) > refreshed.get(0), "after a change of the source its videos are on top");
        assertEquals(Ids.fromYouTube("bbbbbbbbbbb"), o.hex(first.get(1)), "the old number is still known");
    }
}
