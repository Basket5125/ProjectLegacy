package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlaylistsTest {
    private static final String LIST = "user/x/playlist/0M79JPmfRlZ448qh3NMbcH";
    private static final Log QUIET = new Log() {
        public void tell(String title, String text) {
        }

        public void info(String m) { }

        public void debug(String m) { }
    };
    /** Sent by the app for a new list "Testowa" with one song. */
    private static final String NEW = "0a0800000000726f6f74125f12110806320d0a0b0a090a07546573746f776112370802123308001"
            + "22f0a2473706f746966793a747261636b3a334862686954684a6372675150595779636e6949506d120710d0e4a6f5ab342211"
            + "0a08746573747573657210ffe2a6f5ab34180120013001";

    private static Mercury ask(String method, String path, byte[] body) throws java.io.IOException {
        Proto header = new Proto().str(1, "hm://playlist/" + path).str(3, method);
        byte[] h = header.build();
        byte[] b = body == null ? new byte[0] : Bytes.concat(Bytes.be16(body.length), body);
        return Mercury.parse(Bytes.concat(Bytes.be16(1), new byte[] {7, 1}, Bytes.be16(body == null ? 1 : 2),
                Bytes.be16(h.length), h, b));
    }

    private static Proto.Msg body(Mercury.Reply r) {
        assertEquals(200, r.status);
        return Proto.parse(r.parts.get(0));
    }

    @Test
    void aListSentTwiceIsThereOnce(@TempDir Path dir) throws Exception {
        Catalog catalog = new Catalog(null, new Store(new File(dir.toFile(), "ids")));
        Playlists lists = new Playlists(catalog, new File(dir.toFile(), "lists"), QUIET);
        lists.answer(LIST + "/", ask("CHANGES", LIST, Bytes.unhex(NEW)));
        Proto.Msg done = body(lists.answer(LIST, ask("CHANGES", LIST, Bytes.unhex(NEW))));
        assertEquals(1, done.all(8).size());
        Proto.Msg all = body(lists.answer(LIST, ask("GET", LIST, null)));
        assertEquals("Testowa", all.msg(3).str(1));
        assertEquals(1, all.msg(5).all(3).size());

        String root = LIST + "?revision=0%2c726f6f7400000000000000000000000000000000";
        Proto.Msg diff = body(lists.answer(root, ask("DIFF", root, null))).msg(6);
        assertEquals(2, diff.all(2).size());
        String now = LIST + "?revision=2%2c" + Bytes.hex(diff.bytes(3)).substring(8);
        assertTrue(body(lists.answer(now, ask("DIFF", now, null))).num(10, 0) == 1);
    }

    @Test
    void longAnswersGoInSeveralPackets() {
        byte[] big = new byte[150000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 31 >> 3);
        }
        byte[] seen = new byte[0];
        java.util.List<byte[]> packets = Mercury.reply(new byte[] {7}, Mercury.Reply.ok("x", big), "hm://y");
        for (int n = 0; n < packets.size(); n++) {
            byte[] p = packets.get(n);
            assertTrue(p.length < 65536);
            assertEquals(n == packets.size() - 1 ? 1 : 2, p[3]);
            int at = 6;
            for (int parts = p[5]; parts > 0; parts--) {
                int size = (p[at] & 255) << 8 | p[at + 1] & 255;
                if (n > 0 || at > 6) {
                    seen = Bytes.concat(seen, Bytes.slice(p, at + 2, size));
                }
                at += 2 + size;
            }
            assertEquals(p.length, at);
        }
        org.junit.jupiter.api.Assertions.assertArrayEquals(big, seen);
    }
}
