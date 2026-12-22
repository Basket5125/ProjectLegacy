package net.ple.tweaks.playmusic;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Audio of a YouTube video from YouTube itself (InnerTube {@code player}), straight from the phone: no Invidious or
 * other community servers. The app clients whose answers carry direct (non-ciphered) URLs are tried in order, and
 * the original-language AAC track (itag 140 when present) with its init/index ranges is returned for {@link Mp4Mux}.
 *
 * <p>IOS_PRODUCER (YouTube's creator app for iPhone) comes first: its links play to the end with neither a PO
 * token nor the player script (tested December 2026, the client yt-dlp also uses). Without a PO token the other
 * clients' links may be cut off after about a minute of media (HTTP 403); {@link GpmStream} then asks again with
 * the clients that have not failed yet.
 */
final class YouTubePlayer {

    private static final String TAG = "YTPlayer";
    private static final String PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
    private static final String VISITOR_URL = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false";
    private static final String VR_UA =
            "com.google.android.apps.youtube.vr.oculus/%s (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip";

    /** {clientName, clientVersion, X-YouTube-Client-Name, User-Agent, osName, osVersion, make, model, sdk} */
    private static final String[][] PROFILES = {
        {"IOS_PRODUCER", "0.147.945", "92",
            "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            "iPhone", "18.3.2.22D82", "Apple", "iPhone16,2", "0"},
        {"ANDROID_VR", "1.65.10", "28", String.format(VR_UA, "1.65.10"), "Android", "12L", "Oculus", "Quest 3", "32"},
        {"ANDROID_VR", "1.62.27", "28", String.format(VR_UA, "1.62.27"), "Android", "12L", "Oculus", "Quest 3", "32"},
        {"ANDROID", "21.29.366", "3",
            "com.google.android.youtube/21.29.366 (Linux; U; Android 14; en_US; Pixel 7 Build/UP1A.231005.007) gzip",
            "Android", "14", "Google", "Pixel 7", "34"},
        {"IOS", "20.11.6", "5", "com.google.ios.youtube/20.11.6 (iPhone14,5; U; CPU iOS 18_5 like Mac OS X;)",
            "iPhone", "18.5.0.22F76", "Apple", "iPhone14,5", "0"},
    };

    private static final long VISITOR_MAX_AGE_MS = 24L * 60 * 60 * 1000;
    private static final long STREAM_MAX_AGE_MS = 3L * 60 * 60 * 1000;

    private static String visitorData = "";
    private static long visitorTime;

    /** Picked audio per video, with the time it was looked up (stream URLs expire after a few hours). */
    private static final Map<String, Object[]> CACHE = new LinkedHashMap<String, Object[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > MemoryBudget.entries(64);
        }
    };

    /** The chosen audio format of a video. */
    static final class Audio {
        final JSONObject format;
        final String url;
        final String client;

        Audio(JSONObject format, String url, String client) {
            this.format = format;
            this.url = url;
            this.client = client;
        }
    }

    private YouTubePlayer() {
    }

    /** How many clients there are to try. */
    static int clientCount() {
        return PROFILES.length;
    }

    static Audio audio(String videoId, Config config) throws IOException {
        return audio(videoId, config, java.util.Collections.<String>emptySet());
    }

    /**
     * The audio of a video from the first client that answers with one, skipping the clients in {@code failed}
     * (named as {@link Audio#client}: their links were refused or cut off).
     */
    static Audio audio(String videoId, Config config, java.util.Set<String> failed) throws IOException {
        synchronized (CACHE) {
            Object[] kept = CACHE.get(videoId);
            if (kept != null && System.currentTimeMillis() - (Long) kept[1] < STREAM_MAX_AGE_MS
                    && !failed.contains(((Audio) kept[0]).client)) {
                return (Audio) kept[0];
            }
        }
        IOException last = null;
        for (String[] p : PROFILES) {
            if (failed.contains(p[0] + " " + p[1])) {
                continue;
            }
            try {
                JSONObject player = fetch(videoId, p, config);
                JSONObject status = player.optJSONObject("playabilityStatus");
                String state = status == null ? "" : status.optString("status", "");
                if (!"OK".equals(state)) {
                    Log.i(TAG, p[0] + " " + p[1] + ": " + state + " "
                            + (status == null ? "" : status.optString("reason", "")));
                    continue;
                }
                JSONObject format = pickAudio(player, config.getString("audio_quality", "high"));
                if (format == null) {
                    Log.i(TAG, p[0] + " " + p[1] + ": no direct AAC audio");
                    continue;
                }
                Audio audio = new Audio(format, format.optString("url", ""), p[0] + " " + p[1]);
                Log.i(TAG, videoId + " audio itag " + format.optInt("itag") + " from " + audio.client);
                synchronized (CACHE) {
                    CACHE.put(videoId, new Object[] {audio, Long.valueOf(System.currentTimeMillis())});
                }
                return audio;
            } catch (Exception e) {
                last = e instanceof IOException ? (IOException) e : new IOException(e.toString());
                Log.i(TAG, p[0] + " " + p[1] + " failed: " + e);
            }
        }
        throw last != null ? last : new IOException("no YouTube client returned playable audio for " + videoId);
    }

    /** Forgets a video's stream (after a 403 from googlevideo), so the next request looks it up again. */
    static void forget(String videoId) {
        synchronized (CACHE) {
            CACHE.remove(videoId);
        }
    }

    private static JSONObject fetch(String videoId, String[] p, Config config) throws Exception {
        JSONObject client = new JSONObject()
                .put("clientName", p[0]).put("clientVersion", p[1])
                .put("hl", config.getString("music_language", "pl"))
                .put("gl", config.getString("music_region", "PL"))
                .put("osName", p[4]).put("osVersion", p[5]).put("deviceMake", p[6]).put("deviceModel", p[7]);
        int sdk = Integer.parseInt(p[8]);
        if (sdk > 0) {
            client.put("androidSdkVersion", sdk);
        }
        String visitor = visitor();
        if (visitor.length() > 0) {
            client.put("visitorData", visitor);
        }
        JSONObject payload = new JSONObject()
                .put("context", new JSONObject().put("client", client))
                .put("videoId", videoId)
                .put("contentCheckOk", true)
                .put("racyCheckOk", true);
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("X-YouTube-Client-Name", p[2]);
        headers.put("X-YouTube-Client-Version", p[1]);
        if (visitor.length() > 0) {
            headers.put("X-Goog-Visitor-Id", visitor);
        }
        return new JSONObject(HttpClient.postJson(PLAYER_URL, payload.toString(), p[3], headers));
    }

    /** A visitor id from YouTube (the VR clients refuse requests without one), kept for a day. */
    private static synchronized String visitor() {
        if (visitorData.length() > 0 && System.currentTimeMillis() - visitorTime < VISITOR_MAX_AGE_MS) {
            return visitorData;
        }
        try {
            JSONObject payload = new JSONObject().put("context", new JSONObject().put("client",
                    new JSONObject().put("clientName", "WEB").put("clientVersion", "2.20260722.01.00")));
            JSONObject answer = new JSONObject(HttpClient.postJson(VISITOR_URL, payload.toString(), "Mozilla/5.0"));
            JSONObject rc = answer.optJSONObject("responseContext");
            String v = rc == null ? "" : rc.optString("visitorData", "");
            if (v.length() > 0) {
                visitorData = v;
                visitorTime = System.currentTimeMillis();
            }
        } catch (Exception e) {
            Log.i(TAG, "visitor id lookup failed: " + e);
        }
        return visitorData;
    }

    static JSONObject pickAudio(JSONObject player) {
        return pickAudio(player, "high");
    }

    /**
     * The original-language, non-DRC AAC track with a direct URL and init/index ranges. "high" takes the
     * highest bitrate, "normal" itag 140 (128 kbit/s), "low" itag 139 (48 kbit/s); a missing itag falls back
     * to the highest bitrate.
     */
    static JSONObject pickAudio(JSONObject player, String quality) {
        int wanted = "low".equals(quality) ? 139 : "normal".equals(quality) ? 140 : 0;
        JSONObject streaming = player.optJSONObject("streamingData");
        JSONArray formats = streaming == null ? null : streaming.optJSONArray("adaptiveFormats");
        if (formats == null) {
            return null;
        }
        JSONObject best = null;
        long bestScore = Long.MIN_VALUE;
        for (int i = 0; i < formats.length(); i++) {
            JSONObject f = formats.optJSONObject(i);
            if (f == null || !f.optString("mimeType", "").startsWith("audio/mp4")) {
                continue;
            }
            if (f.optString("url", "").length() == 0 || f.optJSONObject("initRange") == null
                    || f.optJSONObject("indexRange") == null) {
                continue;
            }
            JSONObject track = f.optJSONObject("audioTrack");
            boolean defaultTrack = track == null || track.optBoolean("audioIsDefault", false);
            boolean drc = f.optBoolean("isDrc", false);
            long score = (defaultTrack ? 4000000000L : 0) + (drc ? 0 : 2000000000L)
                    + (wanted != 0 && f.optInt("itag") == wanted ? 1000000000L : 0)
                    + f.optInt("averageBitrate", f.optInt("bitrate", 0));
            if (score > bestScore) {
                bestScore = score;
                best = f;
            }
        }
        return best;
    }
}
