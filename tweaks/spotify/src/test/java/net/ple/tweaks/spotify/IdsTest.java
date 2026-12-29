package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import org.junit.jupiter.api.Test;

public class IdsTest {
    @Test
    public void youtubeIdsSurviveTheTrip() {
        for (String id : new String[] {"dQw4w9WgXcQ", "-_-_-_-_-_-", "AAAAAAAAAAA", "zzzzzzzzzzz"}) {
            assertEquals(id, Ids.videoId(Ids.unbase62(Ids.base62(Ids.track(id)))));
            assertEquals("", Ids.albumId(Ids.track(id)));
        }
        assertEquals("MPREb_K8qWMWVqXGi", Ids.albumId(Ids.album("MPREb_K8qWMWVqXGi")));
    }

    @Test
    public void channelsAndNames() throws Exception {
        File f = File.createTempFile("ids", ".txt");
        Store store = new Store(f);
        byte[] a = Ids.artist("UCRr1xG_2WIDs18a6cIiCxeA", "Daft Punk", store);
        assertEquals("UCRr1xG_2WIDs18a6cIiCxeA", Ids.channelId(Ids.unbase62(Ids.base62(a))));
        byte[] named = Ids.artist("", "Zażółć", store);
        assertEquals("", Ids.channelId(named));
        assertEquals("Zażółć", new Store(f).get("n:" + Bytes.hex(named)));
        f.delete();
    }

    @Test
    public void coverSizes() {
        byte[] c = Ids.cover('a', Ids.album("MPREb_K8qWMWVqXGi"));
        assertEquals(20, c.length);
        assertArrayEquals(c, Ids.sized(Ids.sized(c, Ids.LARGE), Ids.MEDIUM));
    }
}
