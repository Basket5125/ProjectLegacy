package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class PlayerProtoEndpointTest {

    /** Minimal protobuf reader for the assertions: field number to raw value (Long or byte[]). */
    private static List<Object[]> fields(byte[] data) {
        List<Object[]> out = new ArrayList<Object[]>();
        int[] pos = {0};
        while (pos[0] < data.length) {
            long key = varint(data, pos);
            int field = (int) (key >>> 3);
            int type = (int) (key & 7);
            if (type == 0) {
                out.add(new Object[] {field, varint(data, pos)});
            } else if (type == 2) {
                int len = (int) varint(data, pos);
                out.add(new Object[] {field, Arrays.copyOfRange(data, pos[0], pos[0] + len)});
                pos[0] += len;
            } else {
                throw new AssertionError("wire type " + type);
            }
        }
        return out;
    }

    private static long varint(byte[] d, int[] pos) {
        long v = 0;
        int shift = 0;
        while (true) {
            int b = d[pos[0]++] & 0xFF;
            v |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return v;
            shift += 7;
        }
    }

    private static String str(Object o) throws Exception {
        return new String((byte[]) o, "UTF-8");
    }

    @Test
    void playableResponseHasOkStatusAndProgressiveFormats() throws Exception {
        List<PlayerProtoEndpoint.Format> formats = new ArrayList<PlayerProtoEndpoint.Format>();
        formats.add(new PlayerProtoEndpoint.Format(18, "https://rr1.googlevideo.com/videoplayback?itag=18",
                "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", 640, 360, 1234567L));
        byte[] body = PlayerProtoEndpoint.encodePlayable(formats);

        List<Object[]> top = fields(body);
        assertEquals(2, top.size());
        assertEquals(2, top.get(0)[0]);
        List<Object[]> playability = fields((byte[]) top.get(0)[1]);
        assertEquals(1, playability.size());
        assertEquals(1, playability.get(0)[0]);
        assertEquals(0L, playability.get(0)[1]); // status OK written explicitly: unset means VIDEO_ERROR

        assertEquals(4, top.get(1)[0]);
        List<Object[]> streaming = fields((byte[]) top.get(1)[1]);
        assertEquals(1, streaming.get(0)[0]);
        assertEquals(PlayerProtoEndpoint.EXPIRES_IN_SECONDS, streaming.get(0)[1]);
        assertEquals(2, streaming.get(1)[0]);
        List<Object[]> format = fields((byte[]) streaming.get(1)[1]);
        assertEquals(1, format.get(0)[0]);
        assertEquals(18L, format.get(0)[1]);
        assertEquals(2, format.get(1)[0]);
        assertEquals("https://rr1.googlevideo.com/videoplayback?itag=18", str(format.get(1)[1]));
        assertEquals(5, format.get(2)[0]);
        assertEquals("video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", str(format.get(2)[1]));
        assertArrayEquals(new Object[] {7, 640L}, format.get(3));
        assertArrayEquals(new Object[] {8, 360L}, format.get(4));
        assertArrayEquals(new Object[] {12, 1234567L}, format.get(5));
    }

    @Test
    void unplayableResponseCarriesReason() throws Exception {
        List<Object[]> top = fields(PlayerProtoEndpoint.encodeUnplayable("gone"));
        assertEquals(1, top.size());
        List<Object[]> playability = fields((byte[]) top.get(0)[1]);
        assertArrayEquals(new Object[] {1, 2L}, playability.get(0));
        assertEquals(2, playability.get(1)[0]);
        assertEquals("gone", str(playability.get(1)[1]));
    }

    @Test
    void picksProgressiveMp4WithUrlsItag18First() throws Exception {
        JSONObject player = new JSONObject("{\"streamingData\":{\"formats\":["
                + "{\"itag\":22,\"mimeType\":\"video/mp4; codecs=x\",\"url\":\"u22\",\"width\":1280,\"height\":720},"
                + "{\"itag\":17,\"mimeType\":\"video/3gpp\",\"url\":\"u17\"},"
                + "{\"itag\":18,\"mimeType\":\"video/mp4; codecs=y\",\"url\":\"u18\",\"width\":640,\"height\":360,"
                + "\"contentLength\":\"99\"},"
                + "{\"itag\":18,\"mimeType\":\"video/mp4\",\"signatureCipher\":\"s=abc\"}]}}");
        List<PlayerProtoEndpoint.Format> out = PlayerProtoEndpoint.fromPlayer(player);
        assertEquals(2, out.size());
        assertEquals(18, out.get(0).itag);
        assertEquals("u18", out.get(0).url);
        assertEquals(99L, out.get(0).contentLength);
        assertEquals(22, out.get(1).itag);
        assertEquals(720, out.get(1).height);
        assertEquals(0, PlayerProtoEndpoint.fromPlayer(new JSONObject("{}")).size());
    }
}
