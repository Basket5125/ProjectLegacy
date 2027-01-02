package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Audio addresses straight from YouTube's "player" endpoint. The VISIONOS client gives AAC that can be read in full
 * without a token; ANDROID gives a small MP4 with picture and sound (itag 18) as a fallback.
 */
final class Streams {
    private static final String[] VISIONOS = {"VISIONOS", "101", "0.1", "Mozilla/5.0"};
    private static final String[] ANDROID = {"ANDROID", "3", "21.29.366", "com.google.android.youtube/21.29.366 "
            + "(Linux; U; Android 14; en_US; Pixel 7 Build/UP1A.231005.007) gzip"};

    static final class Stream {
        String url;
        String userAgent;
        long length;
        long at;
        long samples;
        /** Bytes before the first fragment that every part needs, and where the list of fragments lies. */
        int head;
        int indexAt;
        int indexEnd;
        byte[] begin;
        /** Decibels that bring the song to YouTube's usual loudness (never louder). */
        float gain;
        /** The same song at the lowest data rate, or null. */
        Stream small;
    }

    private final YouTube tube;
    private final Map<String, Stream> cache = new LinkedHashMap<String, Stream>();

    private final Turns turns = new Turns();
    private final Pause pause = new Pause();
    private final Log log;

    Streams(YouTube tube, Log log) {
        this.tube = tube;
        this.log = log;
    }

    void forget(String videoId) {
        synchronized (cache) {
            cache.remove(videoId);
        }
    }

    /** YouTube is not asked at the moment, see {@link Pause}. */
    static final class Paused extends IOException {
        private static final long serialVersionUID = 1L;

        Paused(long left) {
            super("YouTube refuses this network; asking again in " + (left / 1000 + 1) + " s");
        }
    }

    Stream resolve(String videoId) throws IOException {
        synchronized (turns.of(videoId)) {
            return ask(videoId);
        }
    }

    private Stream ask(String videoId) throws IOException {
        synchronized (cache) {
            Stream s = cache.get(videoId);
            if (s != null && System.currentTimeMillis() - s.at < 3 * 3600 * 1000L) {
                return s;
            }
        }
        long left = pause.left(System.currentTimeMillis());
        if (left > 0) {
            throw new Paused(left);
        }
        String why = "no playable stream";
        boolean refused = false;
        Stream s = null;
        for (int attempt = 0; attempt < 3 && s == null; attempt++) {
            boolean android = attempt == 2;
            refused = false;
            try {
                // "Sign in to confirm you're not a bot" goes away with a fresh visitor id.
                JSONObject a = tube.player(videoId, android ? ANDROID : VISIONOS,
                        android ? androidDevice() : new JSONObject(), attempt == 1);
                JSONObject status = a.optJSONObject("playabilityStatus");
                if (status != null && "OK".equals(status.optString("status"))) {
                    s = pick(a, android, 140);
                    if (s != null && !android) {
                        s.small = pick(a, false, 139);
                    }
                } else if (status != null) {
                    why = status.optString("reason", status.optString("status"));
                    refused = Pause.isRefusal(status.optString("status"), why);
                }
            } catch (IOException e) {
                why = e.toString();
            }
        }
        if (s == null && refused && pause.refused(System.currentTimeMillis())) {
            log.tell("YouTube is taking a break", "It gives this network no more songs for now. Downloads and new songs "
                    + "go on by themselves later, often within an hour or two. Another network may work at once.");
        }
        if (s == null) {
            throw new IOException("YouTube: " + why);
        }
        pause.answered();
        synchronized (cache) {
            if (cache.size() > 50) {
                cache.clear();
            }
            cache.put(videoId, s);
        }
        return s;
    }

    private static JSONObject androidDevice() {
        try {
            return new JSONObject().put("osName", "Android").put("osVersion", "14").put("androidSdkVersion", 34)
                    .put("deviceMake", "Google").put("deviceModel", "Pixel 7");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Stream pick(JSONObject answer, boolean android, int wanted) {
        JSONObject data = answer.optJSONObject("streamingData");
        JSONArray formats = data == null ? null : data.optJSONArray(android ? "formats" : "adaptiveFormats");
        JSONObject best = null;
        int bestScore = 0;
        for (int i = 0; formats != null && i < formats.length(); i++) {
            JSONObject f = formats.optJSONObject(i);
            int itag = f.optInt("itag");
            int score = itag == wanted || itag == 18 ? 8 : itag == 139 || itag == 140 ? 4 : 0;
            if (score == 0 || f.optString("url").length() == 0) {
                continue;
            }
            JSONObject track = f.optJSONObject("audioTrack");
            score += track == null || track.optBoolean("audioIsDefault", true) ? 2 : 0; // not a dubbed copy
            score += f.optBoolean("isDrc") ? 0 : 1;
            if (score > bestScore) {
                bestScore = score;
                best = f;
            }
        }
        if (best == null) {
            return null;
        }
        Stream s = new Stream();
        s.url = best.optString("url");
        s.userAgent = (android ? ANDROID : VISIONOS)[3];
        s.length = Long.parseLong(best.optString("contentLength", "0"));
        s.at = System.currentTimeMillis();
        s.samples = Long.parseLong(best.optString("approxDurationMs", "0")) * OggHeader.SAMPLE_RATE / 1000;
        JSONObject init = best.optJSONObject("initRange");
        JSONObject index = best.optJSONObject("indexRange");
        if (init != null && index != null) {
            s.head = init.optInt("end") + 1;
            s.indexAt = index.optInt("start");
            s.indexEnd = index.optInt("end") + 1;
        }
        s.gain = (float) -Math.max(0, best.optDouble("loudnessDb", 0));
        return s;
    }
}
