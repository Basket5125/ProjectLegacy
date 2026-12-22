package net.ple.tweaks.ytgdata;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code POST https://www.googleapis.com/youtubei/v1/player?key=…&id=VIDEO_ID&t=…} of YouTube 5.x (5.1.10): an
 * early InnerTube player call with a protobuf body ({@code Content-Type: application/x-protobuf}). Today's
 * server answers it with 400, so the tweak answers in the 2014 protobuf format, built from its own stream lookup.
 *
 * <p>Response message read by 5.1.10 ({@code com.google.a.a.a.a.ec}, wrapped by
 * {@code datalib.innertube.a.e}); only the fields the app reads are written:
 * <ul>
 *   <li>2 playabilityStatus: 1 status (0 OK, 2 UNPLAYABLE; unset means error), 2 reason</li>
 *   <li>4 streamingData: 1 expiresInSeconds, 2 formats (progressive), 3 adaptiveFormats (not written)</li>
 * </ul>
 * Format ({@code bo}): 1 itag, 2 url, 5 mimeType (first token checked against video/mp4, video/3gpp),
 * 7 width, 8 height (the app picks by height: 360, 720), 12 contentLength.
 */
public class PlayerProtoEndpoint implements Endpoint {

    static final long EXPIRES_IN_SECONDS = 21540;

    /** One progressive stream for the old player. */
    static final class Format {
        final int itag;
        final String url;
        final String mimeType;
        final int width;
        final int height;
        final long contentLength;

        Format(int itag, String url, String mimeType, int width, int height, long contentLength) {
            this.itag = itag;
            this.url = url;
            this.mimeType = mimeType;
            this.width = width;
            this.height = height;
            this.contentLength = contentLength;
        }
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] pathParams,
                                     Config config, Ctx context) throws Exception {
        Map<String, String> qs = session.getParms();
        String videoId = qs.get("id");
        byte[] body;
        if (!InnertubeEndpoint.isValidVideoId(videoId)) {
            body = encodeUnplayable("Invalid video id");
        } else {
            JSONObject player = null;
            try {
                player = PlayerLookup.fetchPlaybackPlayer(videoId, config, "360p");
            } catch (Exception e) {
                Log.w("PlayerProto", "InnerTube lookup failed for " + videoId + ": " + e);
            }
            List<Format> formats = lookup(videoId, config, player);
            Details details = Details.of(videoId, player);
            body = formats.isEmpty() ? encodeUnplayable("This video is unavailable", details)
                    : encodePlayable(formats, details);
            Log.i("PlayerProto", videoId + ": " + formats.size() + " format(s)");
        }
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/x-protobuf",
                new ByteArrayInputStream(body), body.length);
    }

    /** Progressive MP4 from InnerTube (itag 18, and 22 when YouTube still has it), else Invidious's file. */
    static List<Format> lookup(String videoId, Config config, JSONObject player) {
        List<Format> out = playable(fromPlayer(player), "app");
        if (out.isEmpty()) {
            // YouTube often has no single 360p file any more (Dec 2026): the tweak then muxes 360p out of
            // YouTube's own video and audio streams, as it does for the 10.x-14.x apps.
            try {
                InvidiousLookup.Streams streams = InvidiousLookup.streams(videoId, config);
                InvidiousLookup.Pair pair = streams != null && InvidiousLookup.YOUTUBE.equals(streams.instance)
                        ? streams.pair(360) : null;
                if (pair != null) {
                    int[] size = InvidiousLookup.dimensions(pair.video);
                    out.add(new Format(18, "http://" + YouTubeGDataTweak.GDATA + "/video/" + videoId + "?q=360",
                            "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                            size == null ? 640 : size[0], size == null ? 360 : size[1], 0));
                    VideoRedirectEndpoint.warm(videoId, config, 360, false);
                }
            } catch (Exception e) {
                Log.w("PlayerProto", "Muxed 360p unavailable for " + videoId + ": " + e);
            }
        }
        if (out.isEmpty()) {
            // The WEB client, signed with the user's session when there is one.
            try {
                out = playable(fromPlayer(PlayerLookup.fetch(videoId, config, null)), "web");
            } catch (Exception e) {
                Log.w("PlayerProto", "WEB lookup failed for " + videoId + ": " + e);
            }
        }
        if (out.isEmpty()) {
            try {
                String single = InvidiousLookup.progressiveUrl(videoId, config);
                if (single != null) {
                    // Instances use CAs the phone's media player does not know: the engine fetches it.
                    out.add(new Format(18, StreamRelayEndpoint.relay(single),
                            "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", 640, 360, 0));
                }
            } catch (Exception e) {
                Log.w("PlayerProto", "Invidious lookup failed for " + videoId + ": " + e);
            }
        }
        return out;
    }

    /**
     * The formats whose first link the server lets this phone fetch. Without a PO token some clients' links answer
     * 403 (MWEB, even signed in); handing such a link to the player only ends in "Disconnected from server".
     */
    static List<Format> playable(List<Format> formats, String source) {
        if (formats.isEmpty()) return formats;
        int status = HttpClient.probe(formats.get(0).url, null);
        if (status == 200 || status == 206) return formats;
        Log.i("PlayerProto", source + " link refused (HTTP " + status + "), trying the next source");
        return new ArrayList<Format>();
    }

    /** Progressive mp4 formats of a today's player JSON with a URL the phone can fetch, itag 18 first. */
    static List<Format> fromPlayer(JSONObject player) {
        List<Format> out = new ArrayList<Format>();
        JSONObject streaming = player == null ? null : player.optJSONObject("streamingData");
        JSONArray formats = streaming == null ? null : streaming.optJSONArray("formats");
        if (formats == null) return out;
        for (int i = 0; i < formats.length(); i++) {
            JSONObject f = formats.optJSONObject(i);
            if (f == null) continue;
            int itag = f.optInt("itag");
            String mime = f.optString("mimeType", "");
            String url = PlayerLookup.playableFormatUrl(f);
            if (url.isEmpty() || !mime.toLowerCase(java.util.Locale.US).startsWith("video/mp4")) continue;
            int height = f.optInt("height", itag == 22 ? 720 : 360);
            long length = 0;
            try {
                length = Long.parseLong(f.optString("contentLength", "0"));
            } catch (NumberFormatException ignored) { }
            Format format = new Format(itag, url, mime, f.optInt("width", height * 16 / 9), height, length);
            if (itag == 18) out.add(0, format); else out.add(format);
        }
        return out;
    }

    /**
     * videoDetails (field 11), which 5.18 reads and 5.1.10 skips: 1 videoId, 15 title, 16 lengthSeconds,
     * 19 channelId, 21 shortDescription, 32 viewCount, 33 author (the numbers of today's VideoDetails).
     * Without a videoId 5.18 fails a checkArgument and crashes as soon as a video is opened.
     */
    static final class Details {
        String videoId = "";
        String title = "";
        long lengthSeconds;
        String channelId = "";
        String description = "";
        String viewCount = "";
        String author = "";

        static Details of(String videoId, JSONObject player) {
            Details d = new Details();
            d.videoId = videoId;
            JSONObject v = player == null ? null : player.optJSONObject("videoDetails");
            if (v != null) {
                d.title = v.optString("title", "");
                d.lengthSeconds = v.optLong("lengthSeconds", 0);
                d.channelId = v.optString("channelId", "");
                d.description = v.optString("shortDescription", "");
                d.viewCount = v.optString("viewCount", "");
                d.author = v.optString("author", "");
            }
            return d;
        }

        Proto encode() {
            Proto p = new Proto().string(1, videoId);
            if (!title.isEmpty()) p.string(15, title);
            if (lengthSeconds > 0) p.varint(16, lengthSeconds);
            if (!channelId.isEmpty()) p.string(19, channelId);
            if (!description.isEmpty()) p.string(21, description);
            if (!viewCount.isEmpty()) p.string(32, viewCount);
            if (!author.isEmpty()) p.string(33, author);
            return p;
        }
    }

    static byte[] encodePlayable(List<Format> formats, Details details) {
        byte[] base = encodePlayable(formats);
        return details == null ? base : concat(base, new Proto().message(11, details.encode()).bytes());
    }

    static byte[] encodeUnplayable(String reason, Details details) {
        byte[] base = encodeUnplayable(reason);
        return details == null ? base : concat(base, new Proto().message(11, details.encode()).bytes());
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    static byte[] encodePlayable(List<Format> formats) {
        Proto streaming = new Proto().varint(1, EXPIRES_IN_SECONDS);
        for (Format f : formats) {
            Proto p = new Proto().varint(1, f.itag).string(2, f.url).string(5, f.mimeType);
            if (f.width > 0) p.varint(7, f.width);
            if (f.height > 0) p.varint(8, f.height);
            if (f.contentLength > 0) p.varint(12, f.contentLength);
            streaming.message(2, p);
        }
        return new Proto().message(2, new Proto().varint(1, 0)).message(4, streaming).bytes();
    }

    static byte[] encodeUnplayable(String reason) {
        return new Proto().message(2, new Proto().varint(1, 2).string(2, reason)).bytes();
    }

    /** Minimal protobuf writer (varint and length-delimited fields). */
    static final class Proto {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Proto varint(int field, long value) {
            raw((long) field << 3);
            raw(value);
            return this;
        }

        Proto string(int field, String value) {
            try {
                return lengthDelimited(field, value.getBytes("UTF-8"));
            } catch (java.io.UnsupportedEncodingException e) {
                throw new IllegalStateException(e);
            }
        }

        Proto message(int field, Proto message) {
            return lengthDelimited(field, message.bytes());
        }

        byte[] bytes() {
            return out.toByteArray();
        }

        private Proto lengthDelimited(int field, byte[] data) {
            raw(((long) field << 3) | 2);
            raw(data.length);
            out.write(data, 0, data.length);
            return this;
        }

        private void raw(long value) {
            while ((value & ~0x7FL) != 0) {
                out.write((int) ((value & 0x7F) | 0x80));
                value >>>= 7;
            }
            out.write((int) value);
        }
    }
}
