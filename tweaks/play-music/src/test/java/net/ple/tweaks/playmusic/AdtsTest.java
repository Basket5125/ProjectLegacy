package net.ple.tweaks.playmusic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

public class AdtsTest {
    private static final int[] FRAMES = {430, 430, 200};
    private int indexAt;
    private int indexEnd;
    /** What the song should become. */
    private byte[] expected;
    private int[] starts;
    private int refuse;
    private int breakAfter = Integer.MAX_VALUE;
    private long loaded;
    private final byte[] file = file();
    private final Web web = new Web() {
        public String postJson(String url, String json, Map<String, String> headers) {
            return new JSONObject().put("playabilityStatus", new JSONObject().put("status", "OK"))
                    .put("streamingData", new JSONObject().put("adaptiveFormats", new JSONArray().put(new JSONObject()
                            .put("itag", 140).put("url", "u").put("contentLength", "" + file.length)
                            .put("initRange", new JSONObject().put("start", "0").put("end", "" + (indexAt - 1)))
                            .put("indexRange", new JSONObject().put("start", "" + indexAt)
                                    .put("end", "" + (indexEnd - 1)))))).toString();
        }

        public byte[] get(String url, String userAgent, String range) {
            String[] r = range.substring(6).split("-");
            return Arrays.copyOfRange(file, Integer.parseInt(r[0]), Integer.parseInt(r[1]) + 1);
        }

        public InputStream open(String url, String userAgent, long from, long to) throws IOException {
            if (refuse > 0 && refuse-- > 0) {
                throw new Refused(403);
            }
            int end = (int) Math.min(to + 1, from + breakAfter);
            loaded += end - from;
            return new ByteArrayInputStream(file, (int) from, (int) (end - from));
        }
    };
    private final Streams streams = new Streams(new YouTube(web, "en", "US"), new Log() {
        public void info(String message) { }

        public void debug(String message) { }

        public void tell(String title, String text) { }
    });

    private static void box(DataOutputStream o, String name, byte[] body) throws IOException {
        o.writeInt(8 + body.length);
        o.writeBytes(name);
        o.write(body);
    }

    /** A song laid out like YouTube's: settings, list of fragments, fragments of up to 430 frames. */
    private byte[] file() {
        try {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            DataOutputStream o = new DataOutputStream(all);
            box(o, "ftyp", new byte[16]);
            byte[] esds = {0, 0, 0, 0, 3, 25, 0, 0, 0, 4, 17, 0x40, 0x15, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5, 2, 0x12, 0x10,
                6, 1, 2};
            ByteArrayOutputStream moov = new ByteArrayOutputStream();
            box(new DataOutputStream(moov), "esds", esds);
            box(o, "moov", moov.toByteArray());
            indexAt = all.size();
            java.util.Random random = new java.util.Random(5);
            ByteArrayOutputStream fragments = new ByteArrayOutputStream();
            ByteArrayOutputStream adts = new ByteArrayOutputStream();
            ByteArrayOutputStream list = new ByteArrayOutputStream();
            DataOutputStream index = new DataOutputStream(list);
            for (int v : new int[] {0, 1, 44100, 0, 0, FRAMES.length}) {
                index.writeInt(v);
            }
            starts = new int[1061];
            int frame = 0;
            for (int count : FRAMES) {
                ByteArrayOutputStream run = new ByteArrayOutputStream();
                DataOutputStream r = new DataOutputStream(run);
                r.writeInt(0x201);
                r.writeInt(count);
                r.writeInt(0);
                ByteArrayOutputStream sound = new ByteArrayOutputStream();
                for (int i = 0; i < count; i++) {
                    byte[] b = new byte[300 + random.nextInt(150)];
                    random.nextBytes(b);
                    r.writeInt(b.length);
                    sound.write(b);
                    starts[frame++] = adts.size();
                    int n = b.length + 7;
                    adts.write(new byte[] {(byte) 0xff, (byte) 0xf1, 0x50, (byte) (0x80 | n >> 11), (byte) (n >> 3),
                        (byte) (n << 5 | 0x1f), (byte) 0xfc});
                    adts.write(b);
                }
                ByteArrayOutputStream traf = new ByteArrayOutputStream();
                box(new DataOutputStream(traf), "trun", run.toByteArray());
                int before = fragments.size();
                box(new DataOutputStream(fragments), "moof", traf.toByteArray());
                box(new DataOutputStream(fragments), "mdat", sound.toByteArray());
                index.writeInt(fragments.size() - before);
                index.writeInt(count * 1024);
                index.writeInt(0x90000000);
            }
            starts[frame] = adts.size();
            box(o, "sidx", list.toByteArray());
            indexEnd = all.size();
            o.write(fragments.toByteArray());
            expected = adts.toByteArray();
            return all.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private Adts song(long ms) throws IOException {
        return new Adts(web, streams, "abcdefghijk", false, ms);
    }

    private static byte[] all(Adts a) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[5000];
        for (int n = a.read(b); n > 0; n = a.read(b)) {
            o.write(b, 0, n);
        }
        return o.toByteArray();
    }

    @Test
    public void theWholeSongHasThePromisedLength() throws Exception {
        Adts a = song(0);
        assertEquals(expected.length, a.length());
        assertTrue(loaded <= 64 * 1024, "answers before the song is loaded");
        assertArrayEquals(expected, all(a));
        Adts.ahead(web, streams.resolve("abcdefghijk"));
        assertArrayEquals(expected, all(song(0)));
    }

    @Test
    public void startsAtTheWantedFrame() throws Exception {
        for (int frame : new int[] {1, 429, 430, 700, 1059}) {
            loaded = 0;
            Adts a = song((frame * 1024L * 1000 + 44099) / 44100);
            assertEquals(expected.length - starts[frame], a.length());
            assertArrayEquals(Arrays.copyOfRange(expected, starts[frame], expected.length), all(a));
        }
        assertEquals(0, song(99999999).length());
    }

    @Test
    public void goesOnWithABrokenDownload() throws Exception {
        for (int at : new int[] {1, starts[430], starts[860] + 3, expected.length - 1}) {
            Adts a = song(0);
            long left = at;
            while (left > 0) {
                left -= a.skip(left);
            }
            assertArrayEquals(Arrays.copyOfRange(expected, at, expected.length), all(a));
        }
    }

    @Test
    public void anotherAddressAndBrokenConnectionsDoNotHurt() throws Exception {
        refuse = 1;
        breakAfter = 30000;
        Adts a = song(0);
        byte[] b = new byte[100000];
        new java.io.DataInputStream(a).readFully(b);
        refuse = 1;
        byte[] rest = all(a);
        assertEquals(expected.length, b.length + rest.length);
        assertArrayEquals(Arrays.copyOfRange(expected, b.length, expected.length), rest);
    }
}
