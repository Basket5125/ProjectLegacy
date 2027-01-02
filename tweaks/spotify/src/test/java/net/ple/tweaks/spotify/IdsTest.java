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

    @Test
    void base62IsTheSameAsWithBigNumbers() {
        java.util.Random random = new java.util.Random(1);
        for (int n = 0; n < 2000; n++) {
            byte[] gid = new byte[16];
            random.nextBytes(gid);
            if (n < 20) {
                java.util.Arrays.fill(gid, (byte) (n < 10 ? 0 : 255));
                gid[n % 10] = (byte) n;
            }
            java.math.BigInteger b = new java.math.BigInteger(1, gid);
            StringBuilder s = new StringBuilder();
            String digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
            for (int i = 0; i < 22; i++) {
                s.insert(0, digits.charAt(b.mod(java.math.BigInteger.valueOf(62)).intValue()));
                b = b.divide(java.math.BigInteger.valueOf(62));
            }
            assertEquals(s.toString(), Ids.base62(gid));
            org.junit.jupiter.api.Assertions.assertArrayEquals(gid, Ids.unbase62(s.toString()));
        }
    }
}
