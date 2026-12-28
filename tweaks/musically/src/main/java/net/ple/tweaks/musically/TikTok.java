package net.ple.tweaks.musically;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Reads what tiktok.com shows to a visitor who is not signed in. Only calls that the site answers without a request
 * signature are used: the explore list, the comment list, and the JSON inside the embed, profile and video pages.
 */
final class TikTok {
    static final String SITE = "https://www.tiktok.com/";
    static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Version/16.6 Safari/605.1.15";
    /** Categories of the site's explore page; 120 is "all". */
    static final int[] CATEGORIES = {120, 119, 104, 105, 107, 111, 112};
    private static final int MAX_TEXT = 6 * 1024 * 1024;

    private final UpstreamClient client;
    private final Object visitLock = new Object();
    private final Map<String, String> cookies = new LinkedHashMap<String, String>();

    TikTok(UpstreamClient client) {
        this.client = client;
    }

    JSONArray explore(int category) throws IOException, JSONException {
        String path = "api/explore/item_list/?aid=1988&count=16&categoryType=" + category;
        visit(false);
        JSONArray items = list(new JSONObject(text(path)), "itemList");
        if (items.length() == 0) {
            visit(true);
            items = list(new JSONObject(text(path)), "itemList");
        }
        return items;
    }

    /**
     * Opens the explore page like a new visitor. Its cookies are required: without {@code ttwid} the explore list is
     * empty, and without {@code tt_chain_token} the video links answer 403.
     */
    private void visit(boolean again) throws IOException {
        synchronized (visitLock) {
            synchronized (cookies) {
                if (!again && cookies.containsKey("tt_chain_token")) {
                    return;
                }
                cookies.clear();
            }
            text("explore");
        }
    }

    JSONObject comments(String videoId, int cursor, int count) throws IOException, JSONException {
        return new JSONObject(text("api/comment/list/?aid=1988&aweme_id=" + enc(videoId) + "&count=" + count
                + "&cursor=" + cursor));
    }

    /** {@code {userInfo, videoList}}: a creator and their newest videos (about ten). */
    JSONObject creatorVideos(String handle) throws IOException, JSONException {
        return embed(text("embed/@" + enc(handle)));
    }

    /** {@code {videoList}}: about ten popular videos of a tag. */
    JSONObject tagVideos(String tag) throws IOException, JSONException {
        return embed(text("embed/tag/" + enc(tag)));
    }

    /** {@code {user, stats}} of a profile, or null when there is no such user. */
    JSONObject profile(String handle) throws IOException, JSONException {
        JSONObject info = part(text("@" + enc(handle)), "userInfo");
        return info == null || info.optJSONObject("user") == null ? null : info;
    }

    /** One video, or null when it is gone or private. */
    JSONObject video(String id) throws IOException, JSONException {
        return part(text("@/video/" + enc(id)), "itemStruct");
    }

    /** Opens a picture, sound or video. Video links only work with the cookies of the visit that produced them. */
    UpstreamResponse media(String url, String range) throws IOException {
        UpstreamRequest r = UpstreamRequest.get(url).header("User-Agent", UA).header("Referer", SITE)
                .header("Accept", "image/jpeg,video/mp4,audio/mp4,*/*;q=0.5");
        if (range != null) {
            r.header("Range", range);
        }
        // Cookies go to TikTok's own site only, not to the CDN hosts.
        if (Media.host(url).endsWith(".tiktok.com")) {
            addCookies(r);
        }
        return client.execute(r);
    }

    private String text(String path) throws IOException {
        UpstreamRequest r = UpstreamRequest.get(SITE + path).header("User-Agent", UA)
                .header("Accept-Language", "en-US,en;q=0.8").header("Referer", SITE);
        addCookies(r);
        UpstreamResponse u = client.execute(r);
        try {
            keepCookies(u.headers("Set-Cookie"));
            if (u.statusCode() != 200) {
                throw new IOException("tiktok.com answered " + u.statusCode());
            }
            String s = read(u.body());
            if (s.length() == 0) {
                throw new IOException("tiktok.com answered with an empty body");
            }
            return s;
        } finally {
            u.close();
        }
    }

    private void addCookies(UpstreamRequest r) {
        StringBuilder b = new StringBuilder();
        synchronized (cookies) {
            for (Map.Entry<String, String> e : cookies.entrySet()) {
                b.append(b.length() == 0 ? "" : "; ").append(e.getKey()).append('=').append(e.getValue());
            }
        }
        if (b.length() > 0) {
            r.header("Cookie", b.toString());
        }
    }

    private void keepCookies(List<String> lines) {
        if (lines == null) {
            return;
        }
        synchronized (cookies) {
            for (String line : lines) {
                int end = line.indexOf(';');
                String pair = end < 0 ? line : line.substring(0, end);
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                }
            }
        }
    }

    // ---- page parsing ----

    /**
     * One named object out of a page's data, or null. The data also holds hundreds of kilobytes of translations, and
     * parsing them all takes an old phone seconds, so parsing starts at the object itself.
     */
    static JSONObject part(String html, String name) throws IOException, JSONException {
        String data = script(html, "__UNIVERSAL_DATA_FOR_REHYDRATION__");
        String key = "\"" + name + "\":{";
        int at = data.indexOf(key);
        return at < 0 ? null : new JSONObject(new JSONTokener(data.substring(at + key.length() - 1)));
    }

    static JSONObject embed(String html) throws IOException, JSONException {
        JSONObject source = new JSONObject(script(html, "__FRONTITY_CONNECT_STATE__")).optJSONObject("source");
        JSONObject data = source == null ? null : source.optJSONObject("data");
        JSONArray names = data == null ? null : data.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            if (names.getString(i).startsWith("/embed/")) {
                return data.getJSONObject(names.getString(i));
            }
        }
        return new JSONObject();
    }

    static String script(String html, String id) throws IOException {
        int at = html.indexOf("id=\"" + id + "\"");
        int from = at < 0 ? -1 : html.indexOf('>', at);
        int to = from < 0 ? -1 : html.indexOf("</script>", from);
        if (to < 0) {
            throw new IOException("the page has no " + id);
        }
        return html.substring(from + 1, to);
    }

    private static JSONArray list(JSONObject o, String key) {
        JSONArray a = o.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > MAX_TEXT) {
                throw new IOException("answer is too large");
            }
            out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    static List<JSONObject> objects(JSONArray a) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) {
                out.add(o);
            }
        }
        return out;
    }
}
