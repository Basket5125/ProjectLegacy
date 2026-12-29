package net.ple.tweaks.spotify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPOutputStream;

/**
 * The list of devices that may keep songs for offline use. Downloads start once the app finds itself in it. The app
 * asks on a channel (0x6e {channel, 0, id}, 0x6f to add itself {channel, 1, 0, id, "android"}, 0x70 to take a device
 * away), and this phone is always the only one. The answer is gzipped XML with the ids in hex.
 */
final class Devices {
    static final int GET = 0x6e;
    static final int ADD = 0x6f;
    static final int REVOKE = 0x70;
    private static final int CHANNEL_DATA = 0x09;
    private static final int ANDROID = 6;
    private String id = "";
    private byte[] cache = new byte[20];

    /** The 20 bytes the app sends at login; the first 16 name its song storage. */
    void cache(byte[] hash) {
        cache = hash;
    }

    void answer(ApConnection conn, int cmd, byte[] p) throws IOException {
        int at = cmd == GET ? 3 : 4;
        if (cmd != REVOKE && p.length > at + 2) {
            id = Bytes.hex(Bytes.slice(p, at + 2, Bytes.u16(p, at)));
        }
        byte[] channel = Bytes.slice(p, 0, 2);
        conn.send(CHANNEL_DATA, Bytes.concat(channel, Bytes.be16(0)));
        conn.send(CHANNEL_DATA, Bytes.concat(channel, gzip(list())));
        conn.send(CHANNEL_DATA, channel);
    }

    private static byte[] gzip(String s) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        GZIPOutputStream z = new GZIPOutputStream(o);
        z.write(Bytes.utf8(s));
        z.close();
        return o.toByteArray();
    }

    private String list() {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><restrictions><offline><limits><max_seconds>2592000</max_seconds>"
                + "<songs_per_device>9999</songs_per_device></limits><devices>");
        s.append("<device><device_id>").append(id).append("</device_id><cache_id>")
                .append(Bytes.hex(Bytes.slice(cache, 0, 16))).append("</cache_id><platform>").append(ANDROID)
                .append("</platform></device>");
        return s.append("</devices></offline></restrictions>").toString();
    }
}
