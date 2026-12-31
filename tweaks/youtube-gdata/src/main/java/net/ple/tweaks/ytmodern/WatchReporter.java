/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import net.ple.tweaks.ytmodern.proto.ProtoWriter;
import org.json.JSONObject;

public final class WatchReporter {
    private static final String BASE = "https://s.youtube.com/api/stats/";
    private static final String MARK = "ple";
    private static final String NONCE = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_";
    static final String SETTING = "record_history";
    private static final String TAG = "WatchReporter";
    private static final Map VIDEOS = new LinkedHashMap() {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 40;
        }
    };

    private WatchReporter() {
    }

    public static boolean wanted(Config config) {
        return config.getBool(SETTING, true) && YouTubeAuth.signedIn();
    }

    public static byte[] tracking(String str, boolean z) {
        String str2 = "?docid=" + str + (!z ? "" : "&ple=1");
        ProtoWriter protoWriter = new ProtoWriter();
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(1, "https://s.youtube.com/api/stats/playback" + str2);
        protoWriter.writeBytes(1, protoWriter2.toByteArray());
        ProtoWriter protoWriter3 = new ProtoWriter();
        protoWriter3.writeString(1, "https://s.youtube.com/api/stats/watchtime" + str2);
        protoWriter.writeBytes(3, protoWriter3.toByteArray());
        ProtoWriter protoWriter4 = new ProtoWriter();
        protoWriter4.writeBytes(9, protoWriter.toByteArray());
        return protoWriter4.toByteArray();
    }

    public static void ping(boolean z, Map map, Config config) {
        String[] video;
        String str = (String) map.get("docid");
        if ("1".equals(map.get(MARK)) && str != null && InnertubeEndpoint.isValidVideoId(str)) {
            ShortsFeed.markPlayed(str);
            if (!wanted(config) || (video = video(str, config)) == null) {
                return;
            }
            String str2 = video[!z ? (char) 0 : (char) 1];
            if (str2.length() != 0) {
                String str3 = (String) map.get("cpn");
                if (str3 == null || str3.length() == 0) {
                    str3 = video[2];
                }
                LinkedHashMap linkedHashMap = new LinkedHashMap();
                linkedHashMap.put("ver", "2");
                linkedHashMap.put("el", "detailpage");
                linkedHashMap.put("cpn", str3);
                for (String str4 : new String[]{"cmt", "st", "et"}) {
                    String str5 = (String) map.get(str4);
                    if (str5 != null && str5.length() > 0) {
                        linkedHashMap.put(str4, str5);
                    }
                }
                try {
                    HttpClient.getUrl(with(str2, linkedHashMap), "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:102.0) Gecko/20100101 Firefox/102.0", YouTubeAuth.cookieHeader());
                    Log.i(TAG, "Saved to watch history: " + str + (!z ? " (started)" : " (time watched)"));
                } catch (Exception e) {
                    Log.w(TAG, "History not saved for " + str + ": " + e.getClass().getSimpleName());
                }
            }
        }
    }

    private static synchronized String[] video(String str, Config config) {
        synchronized (WatchReporter.class) {
            String[] strArr = (String[]) VIDEOS.get(str);
            if (strArr != null) {
                return strArr;
            }
            try {
                JSONObject request = InnertubeEndpoint.request("player", InnertubeEndpoint.context(config).put("videoId", str).put("contentCheckOk", true).put("racyCheckOk", true), config);
                JSONObject optJSONObject = request.optJSONObject("playbackTracking");
                String baseUrl = baseUrl(optJSONObject, "videostatsPlaybackUrl");
                String baseUrl2 = baseUrl(optJSONObject, "videostatsWatchtimeUrl");
                if (baseUrl.length() == 0 && baseUrl2.length() == 0) {
                    JSONObject optJSONObject2 = request.optJSONObject("playabilityStatus");
                    Log.w(TAG, "No history links for " + str + " (status " + (optJSONObject2 != null ? optJSONObject2.optString("status", "unknown") : "unknown") + ")");
                    return null;
                }
                SecureRandom secureRandom = new SecureRandom();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 16; i++) {
                    sb.append(NONCE.charAt(secureRandom.nextInt(NONCE.length())));
                }
                String[] strArr2 = {baseUrl, baseUrl2, sb.toString()};
                VIDEOS.put(str, strArr2);
                return strArr2;
            } catch (Exception e) {
                Log.w(TAG, "No history links for " + str + ": " + e.getClass().getSimpleName());
                return null;
            }
        }
    }

    private static String baseUrl(JSONObject jSONObject, String str) {
        JSONObject optJSONObject = jSONObject != null ? jSONObject.optJSONObject(str) : null;
        String optString = optJSONObject != null ? optJSONObject.optString("baseUrl", "") : "";
        return !optString.startsWith("https://") ? "" : optString;
    }

    static String with(String str, Map map) {
        int indexOf = str.indexOf(63);
        StringBuilder sb = new StringBuilder(indexOf >= 0 ? str.substring(0, indexOf) : str);
        char c = '?';
        if (indexOf >= 0) {
            for (String str2 : str.substring(indexOf + 1).split("&")) {
                int indexOf2 = str2.indexOf(61);
                if (str2.length() != 0) {
                    if (!map.containsKey(indexOf2 >= 0 ? str2.substring(0, indexOf2) : str2)) {
                        sb.append(c).append(str2);
                        c = '&';
                    }
                }
            }
        }
        for (Map.Entry entry : (Iterable<Map.Entry>) (Iterable) map.entrySet()) {
            sb.append(c).append((String) entry.getKey()).append('=').append(encode((String) entry.getValue()));
            c = '&';
        }
        return sb.toString();
    }

    private static String encode(String str) {
        try {
            return URLEncoder.encode(str, "UTF-8").replace("%2C", ",");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }
}
