/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.tweaks.ytmodern.InnertubeEndpoint;
import net.ple.tweaks.ytmodern.NanoHTTPD;
import org.json.JSONArray;
import org.json.JSONObject;

public class PlaylistEndpoint implements Endpoint {
    private static final long LOADED_MAX_AGE_MS = 600000;
    private static final int MAX_PAGES = 60;
    private final boolean userPlaylist;
    private static final Map LOADED = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(24);
        }
    };
    private static final Map LOCKS = new HashMap();
    private static final Pattern VIDEO_COUNT = Pattern.compile("^([0-9][0-9,.\\u00a0 ]*)\\s+videos?$", 2);

    public PlaylistEndpoint() {
        this(false);
    }

    public PlaylistEndpoint(boolean z) {
        this.userPlaylist = z;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) throws Exception {
        String str = strArr.length <= 0 ? "" : strArr[strArr.length - 1];
        String str2 = (this.userPlaylist && strArr.length > 1) ? strArr[0] : "";
        if (str.startsWith("VL")) {
            str = str.substring(2);
        }
        if (str.isEmpty() || !str.matches("[A-Za-z0-9_-]+")) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.BAD_REQUEST, "text/plain", "missing/invalid playlist id");
        }
        int parsePositiveInt = parsePositiveInt((String) iHTTPSession.getParms().get("start-index"), 1, 5000);
        int parsePositiveInt2 = parsePositiveInt((String) iHTTPSession.getParms().get("max-results"), 25, 50);
        int i = (parsePositiveInt + parsePositiveInt2) - 1;
        String str3 = (String) iHTTPSession.getHeaders().get("host");
        String str4 = "http://" + ((str3 == null || str3.isEmpty()) ? "127.0.0.1" : str3);
        File cacheFile = HttpClient.cacheFile(context.getCacheDir(), "playlist_feed_v1", str + "_" + str2 + "_" + parsePositiveInt + "_" + parsePositiveInt2 + "_" + str4);
        if (HttpClient.isFresh(cacheFile, 900000L)) {
            return atom(HttpClient.readFile(cacheFile));
        }
        Playlist fetchPlaylist = fetchPlaylist(str, i, config);
        int min = Math.min(parsePositiveInt - 1, fetchPlaylist.videos.size());
        int min2 = Math.min(parsePositiveInt2, fetchPlaylist.videos.size() - min);
        ArrayList arrayList = new ArrayList(fetchPlaylist.videos.subList(min, min + min2));
        boolean enrichVideos = InnertubeEndpoint.enrichVideos(arrayList, config, context);
        List completeFeedVideos = InnertubeEndpoint.completeFeedVideos(arrayList);
        if (fetchPlaylist.author.isEmpty() && !completeFeedVideos.isEmpty()) {
            fetchPlaylist.author = ((InnertubeEndpoint.Video) completeFeedVideos.get(0)).channel;
            fetchPlaylist.authorId = ((InnertubeEndpoint.Video) completeFeedVideos.get(0)).channelId;
        }
        if (str2.isEmpty()) {
            str2 = fetchPlaylist.authorId;
        }
        String str5 = str4 + (!str2.isEmpty() ? "/feeds/api/users/" + str2 + "/playlists/" + str : "/feeds/api/playlists/" + str);
        String str6 = "";
        if (min2 > 0 && fetchPlaylist.hasMore) {
            str6 = str5 + "?start-index=" + (parsePositiveInt + min2) + "&max-results=" + parsePositiveInt2;
        }
        int max = Math.max(fetchPlaylist.total, fetchPlaylist.videos.size());
        String buildFeed = InnertubeEndpoint.buildFeed(completeFeedVideos, fetchPlaylist.title, str5, str4, parsePositiveInt, str6, playlistHeader(str, fetchPlaylist, !fetchPlaylist.videos.isEmpty() ? ((InnertubeEndpoint.Video) fetchPlaylist.videos.get(0)).id : "", str2, str4, max), max, true);
        if (enrichVideos) {
            HttpClient.writeFile(cacheFile, buildFeed);
        }
        return atom(buildFeed);
    }

    private static NanoHTTPD.Response atom(String str) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/atom+xml; charset=utf-8", str);
    }

    private static String playlistHeader(String str, Playlist playlist, String str2, String str3, String str4, int i) {
        String escape = XmlUtil.escape(str);
        String escape2 = XmlUtil.escape(str4);
        String escape3 = XmlUtil.escape(!playlist.author.isEmpty() ? playlist.author : str3);
        String str5 = escape2 + "/feeds/api/users/" + XmlUtil.escape(str3);
        StringBuilder append = new StringBuilder().append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#playlistLink'/>").append("<summary>").append(XmlUtil.escape(playlist.description)).append("</summary>").append("<content type='application/atom+xml;type=feed' src='").append(escape2).append("/feeds/api/playlists/").append(escape).append("'/>");
        if (!str3.isEmpty()) {
            append.append("<link rel='related' type='application/atom+xml' href='").append(str5).append("'/>").append("<link rel='self' type='application/atom+xml' href='").append(str5).append("/playlists/").append(escape).append("'/>");
        }
        append.append("<link rel='alternate' type='text/html' href='https://www.youtube.com/playlist?list=").append(escape).append("'/>").append("<author><name>").append(escape3).append("</name><uri>").append(str5).append("</uri></author>").append("<yt:description>").append(XmlUtil.escape(playlist.description)).append("</yt:description>").append("<yt:countHint>").append(i).append("</yt:countHint><media:group>").append("<media:title type='plain'>").append(XmlUtil.escape(playlist.title)).append("</media:title>");
        if (!str2.isEmpty()) {
            String escape4 = XmlUtil.escape(str2);
            append.append("<media:thumbnail url='http://i.ytimg.com/vi/").append(escape4).append("/default.jpg' height='90' width='120' yt:name='default'/>").append("<media:thumbnail url='http://i.ytimg.com/vi/").append(escape4).append("/hqdefault.jpg' height='360' width='480' yt:name='hqdefault'/>");
        }
        return append.append("</media:group><yt:playlistId>").append(escape).append("</yt:playlistId>").append("<playlistId>").append(escape).append("</playlistId>").toString();
    }

    public static final class Playlist {
        boolean hasMore;
        String title = "Playlist";
        String description = "";
        String author = "";
        String authorId = "";
        int total = -1;
        List videos = new ArrayList();

        Playlist() {
        }
    }

    public static final class LoadedPlaylist {
        String continuation;
        long loadedAt;
        final Playlist metadata;
        final List videos;

        private LoadedPlaylist() {
            this.metadata = new Playlist();
            this.videos = new ArrayList();
            this.continuation = "";
        }
    }

    public static Playlist fetchPlaylist(String playlistId, int limit, Config config) throws Exception {
        // The signed-in owner also sees private uploads, so those lists are kept apart.
        String key = YouTubeAuth.signedIn() ? playlistId + "|a" : playlistId;
        Object lock;
        synchronized (LOADED) {
            lock = LOCKS.get(key);
            if (lock == null) {
                lock = new Object();
                LOCKS.put(key, lock);
            }
        }
        synchronized (lock) {
            LoadedPlaylist loaded;
            synchronized (LOADED) {
                loaded = (LoadedPlaylist) LOADED.get(key);
            }
            if (loaded == null || System.currentTimeMillis() - loaded.loadedAt > LOADED_MAX_AGE_MS) {
                loaded = new LoadedPlaylist();
                JSONObject response = InnertubeEndpoint.request("browse",
                        InnertubeEndpoint.context(config).put("browseId", "VL" + playlistId), config);
                readMetadata(response, loaded.metadata);
                addPage(response, loaded);
                loaded.loadedAt = System.currentTimeMillis();
            }
            for (int page = 0; page < MAX_PAGES && !loaded.continuation.isEmpty()
                    && loaded.videos.size() < limit; page++) {
                JSONObject nextPage = InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config)
                        .put("continuation", loaded.continuation), config);
                int previousSize = loaded.videos.size();
                addPage(nextPage, loaded);
                if (loaded.videos.size() == previousSize) loaded.continuation = "";
            }
            synchronized (LOADED) {
                LOADED.put(key, loaded);
            }
            Playlist playlist = new Playlist();
            playlist.title = loaded.metadata.title;
            playlist.description = loaded.metadata.description;
            playlist.author = loaded.metadata.author;
            playlist.authorId = loaded.metadata.authorId;
            playlist.total = loaded.metadata.total;
            playlist.hasMore = !loaded.continuation.isEmpty() || loaded.videos.size() > limit;
            for (int i = 0; i < loaded.videos.size() && i < limit; i++) {
                playlist.videos.add(((InnertubeEndpoint.Video) loaded.videos.get(i)).copy());
            }
            return playlist;
        }
    }

    private static void addPage(JSONObject jSONObject, LoadedPlaylist loadedPlaylist) {
        ArrayList arrayList = new ArrayList();
        collectPlaylistVideos(jSONObject, arrayList, Integer.MAX_VALUE);
        HashSet hashSet = new HashSet();
        Iterator it = loadedPlaylist.videos.iterator();
        while (it.hasNext()) {
            hashSet.add(((InnertubeEndpoint.Video) it.next()).id);
        }
        Iterator it2 = arrayList.iterator();
        while (it2.hasNext()) {
            InnertubeEndpoint.Video parseVideo = InnertubeEndpoint.parseVideo((JSONObject) it2.next());
            if (hashSet.add(parseVideo.id)) {
                loadedPlaylist.videos.add(parseVideo);
            }
        }
        loadedPlaylist.continuation = findContinuation(jSONObject);
    }

    private static void readMetadata(JSONObject jSONObject, Playlist playlist) {
        JSONObject findObject;
        JSONObject findObject2 = findObject(jSONObject, "playlistMetadataRenderer");
        JSONObject findObject3 = findObject(jSONObject, "playlistHeaderRenderer");
        JSONObject findObject4 = findObject(jSONObject, "playlistSidebarPrimaryInfoRenderer");
        JSONObject findObject5 = findObject(jSONObject, "pageHeaderViewModel");
        String stringOrText = findObject2 != null ? stringOrText(findObject2, "title") : "";
        if (stringOrText.isEmpty() && findObject3 != null) {
            stringOrText = stringOrText(findObject3, "title");
        }
        if (stringOrText.isEmpty() && findObject4 != null) {
            stringOrText = stringOrText(findObject4, "title");
        }
        if (stringOrText.isEmpty() && findObject5 != null) {
            JSONObject optJSONObject = findObject5.optJSONObject("title");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("dynamicTextViewModel") : null;
            JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("text") : null;
            if (optJSONObject3 != null) {
                stringOrText = optJSONObject3.optString("content", "");
            }
        }
        if (!stringOrText.isEmpty()) {
            playlist.title = stringOrText;
        }
        if (findObject2 != null) {
            playlist.description = stringOrText(findObject2, "description");
        }
        if (findObject3 != null) {
            JSONObject optJSONObject4 = findObject3.optJSONObject("ownerText");
            playlist.author = text(optJSONObject4);
            playlist.authorId = findString(optJSONObject4, "browseId");
        }
        if (playlist.authorId.isEmpty() && (findObject = findObject(jSONObject, "videoOwnerRenderer")) != null) {
            playlist.author = text(findObject.optJSONObject("title"));
            playlist.authorId = findString(findObject, "browseId");
        }
        if (playlist.authorId.isEmpty() && findObject5 != null) {
            String findString = findString(findObject5, "browseId");
            if (findString.startsWith("UC")) {
                playlist.authorId = findString;
            }
        }
        playlist.total = findVideoCount(jSONObject);
    }

    private static int findVideoCount(Object obj) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    int findVideoCount = findVideoCount(jSONArray.opt(i));
                    if (findVideoCount >= 0) {
                        return findVideoCount;
                    }
                }
                return -1;
            }
            return -1;
        }
        JSONObject jSONObject = (JSONObject) obj;
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return -1;
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String next = keys.next();
            if (!"playlistVideoListRenderer".equals(next) && !"playlistVideoRenderer".equals(next)) {
                Object opt = jSONObject.opt(next);
                if (opt instanceof String) {
                    Matcher matcher = VIDEO_COUNT.matcher(((String) opt).trim());
                    if (matcher.find()) {
                        String replaceAll = matcher.group(1).replaceAll("[^0-9]", "");
                        if (!replaceAll.isEmpty()) {
                            return Integer.parseInt(replaceAll);
                        }
                    } else {
                        continue;
                    }
                } else if (next.equals("runs") && (opt instanceof JSONArray)) {
                    Matcher matcher2 = VIDEO_COUNT.matcher(runsText((JSONArray) opt).trim());
                    if (matcher2.find()) {
                        String replaceAll2 = matcher2.group(1).replaceAll("[^0-9]", "");
                        if (!replaceAll2.isEmpty()) {
                            return Integer.parseInt(replaceAll2);
                        }
                    } else {
                        continue;
                    }
                } else {
                    int findVideoCount2 = findVideoCount(opt);
                    if (findVideoCount2 >= 0) {
                        return findVideoCount2;
                    }
                }
            }
            i2++;
        }
        return -1;
    }

    static void clearMemory() {
        synchronized (LOADED) {
            LOADED.clear();
        }
    }

    public static String findContinuation(Object obj) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findContinuation = findContinuation(jSONArray.opt(i));
                    if (!findContinuation.isEmpty()) {
                        return findContinuation;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject("continuationItemRenderer");
        if (optJSONObject != null) {
            String continuationToken = continuationToken(optJSONObject.optJSONObject("continuationEndpoint"));
            if (!continuationToken.isEmpty()) {
                return continuationToken;
            }
        }
        JSONObject optJSONObject2 = jSONObject.optJSONObject("continuationItemViewModel");
        if (optJSONObject2 != null) {
            String continuationToken2 = continuationToken(optJSONObject2.optJSONObject("continuationEndpoint"));
            if (!continuationToken2.isEmpty()) {
                return continuationToken2;
            }
            String findString = findString(optJSONObject2.opt("continuationCommand"), "token");
            if (!findString.isEmpty()) {
                return findString;
            }
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findContinuation2 = findContinuation(jSONObject.opt(keys.next()));
            if (!findContinuation2.isEmpty()) {
                return findContinuation2;
            }
            i2++;
        }
        return "";
    }

    private static String continuationToken(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        JSONObject optJSONObject = jSONObject.optJSONObject("continuationCommand");
        if (optJSONObject != null) {
            return optJSONObject.optString("token", "");
        }
        JSONObject optJSONObject2 = jSONObject.optJSONObject("commandExecutorCommand");
        JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("commands") : null;
        if (optJSONArray == null) {
            return "";
        }
        for (int i = 0; i < optJSONArray.length(); i++) {
            JSONObject optJSONObject3 = optJSONArray.optJSONObject(i);
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("continuationCommand") : null;
            if (optJSONObject4 != null) {
                return optJSONObject4.optString("token", "");
            }
        }
        return "";
    }

    private static int parsePositiveInt(String str, int i, int i2) {
        if (str == null) {
            return i;
        }
        try {
            int parseInt = Integer.parseInt(str.trim());
            return parseInt >= 1 ? Math.min(parseInt, i2) : i;
        } catch (NumberFormatException e) {
            return i;
        }
    }

    private static void collectPlaylistVideos(Object obj, List list, int i) {
        if (list.size() < i) {
            if (!(obj instanceof JSONObject)) {
                if (obj instanceof JSONArray) {
                    JSONArray jSONArray = (JSONArray) obj;
                    for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                        collectPlaylistVideos(jSONArray.opt(i2), list, i);
                    }
                    return;
                }
                return;
            }
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject("playlistVideoRenderer");
            if (optJSONObject != null && optJSONObject.optBoolean("isPlayable", true)) {
                addVideo(list, optJSONObject, optJSONObject.optString("videoId", ""));
            }
            JSONObject optJSONObject2 = jSONObject.optJSONObject("lockupViewModel");
            if (optJSONObject2 != null && "LOCKUP_CONTENT_TYPE_VIDEO".equals(optJSONObject2.optString("contentType", ""))) {
                addVideo(list, jSONObject, optJSONObject2.optString("contentId", ""));
            }
            Iterator<String> keys = jSONObject.keys();
            if (keys == null) {
                return;
            }
            int i3 = 0;
            while (keys.hasNext() && list.size() < i) {
                String next = keys.next();
                if (!"playlistVideoRenderer".equals(next) && !"lockupViewModel".equals(next)) {
                    collectPlaylistVideos(jSONObject.opt(next), list, i);
                }
                i3++;
            }
        }
    }

    private static void addVideo(List list, JSONObject jSONObject, String str) {
        if (InnertubeEndpoint.isValidVideoId(str) && !containsVideo(list, str)) {
            list.add(jSONObject);
        }
    }

    private static boolean containsVideo(List list, String str) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            JSONObject jSONObject = (JSONObject) it.next();
            JSONObject optJSONObject = jSONObject.optJSONObject("lockupViewModel");
            if (str.equals(optJSONObject == null ? jSONObject.optString("videoId", "") : optJSONObject.optString("contentId", ""))) {
                return true;
            }
        }
        return false;
    }

    private static JSONObject findObject(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    JSONObject findObject = findObject(jSONArray.opt(i), str);
                    if (findObject != null) {
                        return findObject;
                    }
                }
                return null;
            }
            return null;
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject(str);
        if (optJSONObject != null) {
            return optJSONObject;
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return null;
        }
        int i2 = 0;
        while (keys.hasNext()) {
            JSONObject findObject2 = findObject(jSONObject.opt(keys.next()), str);
            if (findObject2 != null) {
                return findObject2;
            }
            i2++;
        }
        return null;
    }

    private static String findString(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findString = findString(jSONArray.opt(i), str);
                    if (!findString.isEmpty()) {
                        return findString;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        Object opt = jSONObject.opt(str);
        if ((opt instanceof String) && !((String) opt).isEmpty()) {
            return (String) opt;
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findString2 = findString(jSONObject.opt(keys.next()), str);
            if (!findString2.isEmpty()) {
                return findString2;
            }
            i2++;
        }
        return "";
    }

    private static String stringOrText(JSONObject jSONObject, String str) {
        Object opt = jSONObject.opt(str);
        return !(opt instanceof String) ? !(opt instanceof JSONObject) ? "" : text((JSONObject) opt) : (String) opt;
    }

    private static String text(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        String optString = jSONObject.optString("simpleText", "");
        if (!optString.isEmpty()) {
            return optString;
        }
        JSONArray optJSONArray = jSONObject.optJSONArray("runs");
        return optJSONArray != null ? runsText(optJSONArray) : jSONObject.optString("content", "");
    }

    private static String runsText(JSONArray jSONArray) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < jSONArray.length(); i++) {
            JSONObject optJSONObject = jSONArray.optJSONObject(i);
            if (optJSONObject != null) {
                sb.append(optJSONObject.optString("text", ""));
            }
        }
        return sb.toString();
    }
}
