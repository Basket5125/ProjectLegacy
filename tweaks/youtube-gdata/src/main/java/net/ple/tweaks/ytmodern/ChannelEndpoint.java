/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.tweaks.ytmodern.InnertubeEndpoint;
import net.ple.tweaks.ytmodern.NanoHTTPD;
import net.ple.tweaks.ytmodern.PlaylistEndpoint;
import org.json.JSONArray;
import org.json.JSONObject;

public class ChannelEndpoint implements Endpoint {
    private static final int HOME_POSTS = 3;
    private static final int HOME_POST_CHANNELS = 6;
    private static final long HOME_POST_WAIT_MS = 6000;
    static final int PLAYLISTS_PER_PAGE = 20;
    private static final String PLAYLISTS_TAB_PARAMS = "EglwbGF5bGlzdHPyBgQKAkIA";
    private static final long POSTS_MAX_AGE_MS = 900000;
    static final int POSTS_PER_PAGE = 10;
    private static final String POSTS_TAB_PARAMS = "EgVwb3N0c_IGBAoCSgA=";
    private static final String SHORTS_TAB_PARAMS = "EgZzaG9ydHPyBgUKA5oBAA==";
    static final int SORT_OLDEST = 2;
    static final int SORT_POPULAR = 1;
    private static final long UPLOADS_MAX_AGE_MS = 600000;
    private static final String UPLOADS_TAB_PARAMS = "EgZ2aWRlb3PyBgQKAjoA";
    private final String mode;
    private static final Map CHANNEL_INFO = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(32);
        }
    };
    private static final Pattern REDIRECT_TARGET = Pattern.compile("[?&]q=([^&]+)");
    private static final Map COMMUNITY = new LinkedHashMap(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(8);
        }
    };
    private static final Map COMMUNITY_AGE = new HashMap();
    private static volatile List homePostRenderers = new ArrayList();
    private static final Pattern VIDEO_COUNT = Pattern.compile("([0-9][0-9,.]*)\\s*(?:videos?|episodes?|lessons?)", 2);

    public static final class ChannelInfo {
        InnertubeEndpoint.Video spotlight;
        String id = "";
        String name = "";
        String description = "";
        String avatar = "";
        String banner = "";
        String subscribers = "";
        String uploads = "";
        String country = "";
        String views = "";
        String joined = "";
        final List links = new ArrayList();
        String aboutToken = "";
        final List shelves = new ArrayList();
    }

    public ChannelEndpoint(String str) {
        this.mode = str;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) throws Exception {
        String str = "http://" + host(iHTTPSession);
        if ("events".equals(this.mode)) {
            String str2 = (String) iHTTPSession.getParms().get("author");
            return (str2 == null || str2.trim().isEmpty()) ? response(activityFeed(new ArrayList(), "", "", str)) : cachedActivity(str2.trim(), str, config, context);
        }
        String str3 = strArr.length <= 0 ? "" : strArr[0];
        if (str3.isEmpty()) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.BAD_REQUEST, "text/plain", "missing channel id");
        }
        if ("uploads".equals(this.mode)) {
            int parsePositiveInt = parsePositiveInt((String) iHTTPSession.getParms().get("start-index"), 1, 1000);
            int parsePositiveInt2 = parsePositiveInt((String) iHTTPSession.getParms().get("max-results"), 25, 50);
            File cacheFile = HttpClient.cacheFile(context.getCacheDir(), "uploads_metadata_v6", str3 + "_" + parsePositiveInt + "_" + parsePositiveInt2 + "_" + host(iHTTPSession) + (!YouTubeAuth.signedIn() ? "" : "_a"));
            if (HttpClient.isFresh(cacheFile, UPLOADS_MAX_AGE_MS)) {
                return response(HttpClient.readFile(cacheFile));
            }
            try {
                boolean[] zArr = {false};
                String uploadsFeed = uploadsFeed(resolveChannelId(str3, config), str, parsePositiveInt, parsePositiveInt2, config, context, zArr);
                HttpClient.writeFeedCache(cacheFile, uploadsFeed, zArr[0], UPLOADS_MAX_AGE_MS);
                return response(uploadsFeed);
            } catch (Exception e) {
                if (cacheFile.exists()) {
                    Log.w("ChannelEndpoint", "Uploads refresh failed; serving cached feed for " + str3, e);
                    return response(HttpClient.readFile(cacheFile));
                }
                throw e;
            }
        }
        if ("activity".equals(this.mode)) {
            return cachedActivity(str3, str, config, context);
        }
        if ("playlists".equals(this.mode)) {
            int parsePositiveInt3 = parsePositiveInt((String) iHTTPSession.getParms().get("start-index"), 1, 1000);
            int parsePositiveInt4 = parsePositiveInt((String) iHTTPSession.getParms().get("max-results"), 25, 50);
            File cacheFile2 = HttpClient.cacheFile(context.getCacheDir(), "channel_playlists_v1", str3 + "_" + parsePositiveInt3 + "_" + parsePositiveInt4 + "_" + host(iHTTPSession));
            if (HttpClient.isFresh(cacheFile2, 1800000L)) {
                return response(HttpClient.readFile(cacheFile2));
            }
            String playlistsFeed = playlistsFeed(resolveChannelId(str3, config), str, parsePositiveInt3, parsePositiveInt4, config);
            HttpClient.writeFile(cacheFile2, playlistsFeed);
            return response(playlistsFeed);
        }
        if ("channel".equals(this.mode)) {
            File cacheFile3 = HttpClient.cacheFile(context.getCacheDir(), "channel_entry_v2", str3 + "_" + host(iHTTPSession));
            if (HttpClient.isFresh(cacheFile3, 3600000L)) {
                return response(HttpClient.readFile(cacheFile3));
            }
            String channelEntry = channelEntry(fetchBrowse(resolveChannelId(str3, config), this.mode, config), str3, str);
            HttpClient.writeFile(cacheFile3, channelEntry);
            return response(channelEntry);
        }
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "not found");
    }

    private static boolean isChannelId(String str) {
        return str != null && str.matches("UC[A-Za-z0-9_-]{22}");
    }

    public static String resolveChannelId(String str, Config config) {
        String findFirst = null;
        if (str == null || isChannelId(str)) {
            return str;
        }
        try {
            findFirst = findFirst(InnertubeEndpoint.request("navigation/resolve_url", InnertubeEndpoint.context(config).put("url", "https://www.youtube.com/" + URLEncoder.encode(!str.startsWith("@") ? "@" + str : str, "UTF-8")), config), "browseId");
        } catch (Exception e) {
            Log.w("ChannelEndpoint", "Could not resolve channel " + str, e);
        }
        return !isChannelId(findFirst) ? str : findFirst;
    }

    static void clearMemory() {
        synchronized (COMMUNITY) {
            COMMUNITY.clear();
            COMMUNITY_AGE.clear();
        }
        synchronized (CHANNEL_INFO) {
            CHANNEL_INFO.clear();
        }
    }

    public static final class Uploads {
        boolean hasMore;
        final List videos = new ArrayList();
        String channelName = "";

        Uploads() {
        }
    }

    public static Uploads loadUploads(String str, int i, Config config) throws Exception {
        Uploads uploads = new Uploads();
        if (isChannelId(str)) {
            try {
                PlaylistEndpoint.Playlist fetchPlaylist = PlaylistEndpoint.fetchPlaylist("UU" + str.substring(2), i, config);
                for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) fetchPlaylist.videos) {
                    if (!video.id.isEmpty() && !containsVideo(uploads.videos, video.id)) {
                        uploads.videos.add(video);
                    }
                }
                uploads.channelName = fetchPlaylist.author;
                uploads.hasMore = fetchPlaylist.hasMore;
            } catch (Exception e) {
                Log.w("ChannelEndpoint", "Uploads playlist failed for " + str + "; using the Videos tab", e);
            }
        }
        if (uploads.videos.isEmpty()) {
            loadUploadsTab(str, i, config, uploads);
        }
        for (InnertubeEndpoint.Video video2 : (Iterable<InnertubeEndpoint.Video>) (Iterable) uploads.videos) {
            if (!uploads.channelName.isEmpty()) {
                video2.channel = uploads.channelName;
            }
            if (isChannelId(str)) {
                video2.channelId = str;
            }
        }
        return uploads;
    }

    public static List loadShorts(String str, int i, Config config) {
        ArrayList arrayList = new ArrayList();
        if (!isChannelId(str)) {
            return arrayList;
        }
        HashSet hashSet = new HashSet();
        try {
            Object shortsTabContent = shortsTabContent(InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("browseId", str).put("params", SHORTS_TAB_PARAMS), config));
            if (shortsTabContent != null) {
                ShortsFeed.collectCards(shortsTabContent, arrayList, hashSet);
                String findUploadContinuation = findUploadContinuation(shortsTabContent);
                while (!findUploadContinuation.isEmpty() && arrayList.size() < i) {
                    JSONObject request = InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("continuation", findUploadContinuation), config);
                    int size = arrayList.size();
                    ShortsFeed.collectCards(request, arrayList, hashSet);
                    findUploadContinuation = arrayList.size() != size ? findUploadContinuation(request) : "";
                }
            }
        } catch (Exception e) {
            Log.w("ChannelEndpoint", "Shorts tab failed for " + str, e);
        }
        if (arrayList.isEmpty()) {
            try {
                for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) PlaylistEndpoint.fetchPlaylist("UUSH" + str.substring(2), i, config).videos) {
                    if (InnertubeEndpoint.isValidVideoId(video.id) && hashSet.add(video.id)) {
                        arrayList.add(video);
                    }
                }
            } catch (Exception e2) {
                Log.i("ChannelEndpoint", "No Shorts list for " + str);
            }
        }
        while (arrayList.size() > i) {
            arrayList.remove(arrayList.size() - 1);
        }
        Iterator it = arrayList.iterator();
        while (it.hasNext()) {
            ((InnertubeEndpoint.Video) it.next()).channelId = str;
        }
        return arrayList;
    }

    private static Object shortsTabContent(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("contents");
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("twoColumnBrowseResultsRenderer") : null;
        if (optJSONObject2 == null && optJSONObject != null) {
            optJSONObject2 = optJSONObject.optJSONObject("singleColumnBrowseResultsRenderer");
        }
        JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("tabs") : null;
        if (optJSONArray == null) {
            return jSONObject;
        }
        for (int i = 0; i < optJSONArray.length(); i++) {
            JSONObject optJSONObject3 = optJSONArray.optJSONObject(i);
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("tabRenderer") : null;
            if (optJSONObject4 != null && optJSONObject4.optBoolean("selected")) {
                Object opt = optJSONObject4.opt("endpoint");
                if (findFirst(opt, "url").endsWith("/shorts") || findFirst(opt, "params").startsWith("EgZzaG9ydH")) {
                    return optJSONObject4;
                }
                return null;
            }
        }
        return null;
    }

    public static Uploads loadSortedUploads(String str, int i, int i2, Config config) throws Exception {
        Uploads uploads = new Uploads();
        JSONObject request = InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("browseId", str).put("params", UPLOADS_TAB_PARAMS), config);
        ArrayList arrayList = new ArrayList();
        collectChips(request, arrayList);
        String findFirst = arrayList.size() <= i ? "" : findFirst(((JSONObject) arrayList.get(i)).opt("tapCommand"), "token");
        if (findFirst.isEmpty()) {
            return sortLocally(str, i, config);
        }
        pageUploads(InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("continuation", findFirst), config), i2, config, uploads);
        for (InnertubeEndpoint.Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) uploads.videos) {
            if (isChannelId(str)) {
                video.channelId = str;
            }
        }
        return uploads;
    }

    private static Uploads sortLocally(String str, int i, Config config) throws Exception {
        Uploads loadUploads = loadUploads(str, 200, config);
        if (i == 2) {
            Collections.reverse(loadUploads.videos);
        } else {
            Collections.sort(loadUploads.videos, new ViewsDescending());
        }
        loadUploads.hasMore = false;
        return loadUploads;
    }

    public static final class ViewsDescending implements Comparator {
        private ViewsDescending() {
        }

        @Override
        public int compare(Object obj, Object obj2) {
            long views = views(((InnertubeEndpoint.Video) obj).views);
            long views2 = views(((InnertubeEndpoint.Video) obj2).views);
            if (views >= views2) {
                return views <= views2 ? 0 : -1;
            }
            return 1;
        }

        private static long views(String str) {
            if (str != null) {
                return YoutubeiResponses.parseCount(str);
            }
            return 0L;
        }
    }

    private static void collectChips(Object obj, List list) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    collectChips(jSONArray.opt(i), list);
                }
                return;
            }
            return;
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject("chipViewModel");
        if (optJSONObject == null) {
            optJSONObject = jSONObject.optJSONObject("chipCloudChipRenderer");
        }
        if (optJSONObject != null) {
            list.add(optJSONObject);
            return;
        }
        Iterator<String> keys = jSONObject.keys();
        int i2 = 0;
        while (keys != null && keys.hasNext()) {
            collectChips(jSONObject.opt(keys.next()), list);
            i2++;
        }
    }

    private static void loadUploadsTab(String str, int i, Config config, Uploads uploads) throws Exception {
        pageUploads(InnertubeEndpoint.requestFast("browse", InnertubeEndpoint.context(config).put("continuation", InnertubeEndpoint.browseContinuation(str, UPLOADS_TAB_PARAMS)), config), i, config, uploads);
    }

    private static void pageUploads(JSONObject jSONObject, int i, Config config, Uploads uploads) throws Exception {
        String str = "";
        for (int i2 = 0; i2 < 40 && uploads.videos.size() < i; i2++) {
            JSONObject optJSONObject = jSONObject.optJSONObject("metadata");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("channelMetadataRenderer") : null;
            if (optJSONObject2 != null) {
                String optString = optJSONObject2.optString("title", "");
                if (!optString.isEmpty()) {
                    uploads.channelName = optString;
                }
            }
            Object uploadItems = uploadItems(jSONObject);
            Iterator it = collectVideoRenderers(uploadItems, i).iterator();
            while (it.hasNext()) {
                InnertubeEndpoint.Video parseVideo = InnertubeEndpoint.parseVideo((JSONObject) it.next());
                if (!parseVideo.id.isEmpty() && !containsVideo(uploads.videos, parseVideo.id)) {
                    uploads.videos.add(parseVideo);
                }
            }
            str = findUploadContinuation(uploadItems);
            if (str.isEmpty() || uploads.videos.size() >= i) {
                break;
            }
            jSONObject = InnertubeEndpoint.requestFast("browse", InnertubeEndpoint.context(config).put("continuation", str), config);
        }
        uploads.hasMore = !str.isEmpty();
    }

    private static JSONObject fetchBrowse(String str, String str2, Config config) throws Exception {
        JSONObject put = InnertubeEndpoint.context(config).put("browseId", str);
        if ("playlists".equals(str2)) {
            put.put("params", PLAYLISTS_TAB_PARAMS);
        }
        return InnertubeEndpoint.request("browse", put, config);
    }

    private static NanoHTTPD.Response cachedActivity(String str, String str2, Config config, Context context) throws Exception {
        File cacheFile = HttpClient.cacheFile(context.getCacheDir(), "activity_v1", str + "_" + str2);
        if (HttpClient.isFresh(cacheFile, UPLOADS_MAX_AGE_MS)) {
            return response(HttpClient.readFile(cacheFile));
        }
        boolean[] zArr = {false};
        String activity = activity(str, resolveChannelId(str, config), str2, config, context, zArr);
        HttpClient.writeFeedCache(cacheFile, activity, zArr[0], UPLOADS_MAX_AGE_MS);
        return response(activity);
    }

    private static String activity(String str, String str2, String str3, Config config, Context context, boolean[] zArr) throws Exception {
        List list;
        Uploads loadUploads = loadUploads(str2, 7, config);
        if (loadUploads.videos.size() <= 7) {
            list = loadUploads.videos;
        } else {
            list = new ArrayList(loadUploads.videos.subList(0, 7));
        }
        List list2 = list;
        zArr[0] = InnertubeEndpoint.enrichVideos(list2, config, context);
        List completeFeedVideos = InnertubeEndpoint.completeFeedVideos(list2);
        String str4 = loadUploads.channelName;
        if (str4.isEmpty() && !completeFeedVideos.isEmpty()) {
            str4 = ((InnertubeEndpoint.Video) completeFeedVideos.get(0)).channel;
        }
        if (str4.isEmpty()) {
            str4 = str;
        }
        return activityFeed(completeFeedVideos, str4, str2, str3);
    }

    private static String activityFeed(List list, String str, String str2, String str3) {
        String escape = XmlUtil.escape(str3);
        StringBuilder append = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>").append("<feed xmlns='http://www.w3.org/2005/Atom'").append(" xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'").append(" xmlns:gd='http://schemas.google.com/g/2005'").append(" xmlns:yt='http://gdata.youtube.com/schemas/2007'").append(" xmlns:media='http://search.yahoo.com/mrss/'>").append("<id>").append(escape + "/feeds/api/events?author=" + XmlUtil.escape(!str2.isEmpty() ? str2 : str)).append("</id>").append("<updated>").append(InnertubeEndpoint.utcNow()).append("</updated>").append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#userEvent'/>").append("<title type='text'>Activity of ").append(XmlUtil.escape(str)).append("</title>").append("<logo>http://www.youtube.com/img/pic_youtubelogo_123x63.gif</logo>").append("<author><name>YouTube</name><uri>http://www.youtube.com/</uri></author>").append("<openSearch:totalResults>").append(list.size()).append("</openSearch:totalResults>").append("<openSearch:startIndex>1</openSearch:startIndex>").append("<openSearch:itemsPerPage>").append(list.size()).append("</openSearch:itemsPerPage>");
        Iterator it = list.iterator();
        while (it.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
            String escape2 = XmlUtil.escape(video.id);
            String escape3 = XmlUtil.escape(InnertubeEndpoint.toAtomDate(video.published));
            String str4 = !video.channel.isEmpty() ? video.channel : str;
            String str5 = !str2.isEmpty() ? str2 : video.channelId;
            append.append("<entry><id>tag:youtube.com,2008:video:").append(escape2).append("</id>").append("<updated>").append(escape3).append("</updated>").append("<category scheme='http://schemas.google.com/g/2005#kind' term='").append("http://gdata.youtube.com/schemas/2007#userEvent'/>").append("<category scheme='http://gdata.youtube.com/schemas/2007/userevents.cat' term='video_uploaded'/>").append("<title>").append(XmlUtil.escape(video.title)).append("</title>").append("<yt:videoid>").append(escape2).append("</yt:videoid>").append("<yt:username>").append(XmlUtil.escape(str4)).append("</yt:username>").append("<yt:groupId>0</yt:groupId>").append("<author><name>").append(XmlUtil.escape(str4)).append("</name><uri>").append(escape).append("/feeds/api/users/").append(XmlUtil.escape(str5)).append("</uri><yt:userId>").append(XmlUtil.escape(str5)).append("</yt:userId></author>").append("<link rel='http://gdata.youtube.com/schemas/2007#video' href='").append(escape).append("/feeds/api/videos/").append(escape2).append("'>").append(InnertubeEndpoint.videoEntry(video, str3)).append("</link></entry>");
        }
        return append.append("</feed>").toString();
    }

    public static final class HomeShelf {
        String title = "";
        final List videos = new ArrayList();
        final List playlists = new ArrayList();
        final List channels = new ArrayList();

        HomeShelf() {
        }

        boolean isEmpty() {
            return this.videos.isEmpty() && this.playlists.isEmpty() && this.channels.isEmpty();
        }
    }

    private static void readHome(JSONObject jSONObject, ChannelInfo channelInfo) {
        JSONObject jSONObject2 = null;
        ArrayList arrayList = new ArrayList();
        collectRenderers(jSONObject, new String[]{"tabRenderer"}, arrayList, 20);
        Iterator it = arrayList.iterator();
        while (true) {
            if (!it.hasNext()) {
                break;
            }
            JSONObject jSONObject3 = (JSONObject) it.next();
            if (jSONObject3.optBoolean("selected", false) && jSONObject3.has("content")) {
                jSONObject2 = jSONObject3.optJSONObject("content");
                break;
            }
        }
        if (jSONObject2 != null) {
            JSONObject optJSONObject = jSONObject2.optJSONObject("sectionListRenderer");
            JSONArray optJSONArray = optJSONObject != null ? optJSONObject.optJSONArray("contents") : null;
            for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
                JSONObject optJSONObject2 = optJSONArray.optJSONObject(i) != null ? optJSONArray.optJSONObject(i).optJSONObject("itemSectionRenderer") : null;
                JSONArray optJSONArray2 = optJSONObject2 != null ? optJSONObject2.optJSONArray("contents") : null;
                for (int i2 = 0; optJSONArray2 != null && i2 < optJSONArray2.length(); i2++) {
                    JSONObject optJSONObject3 = optJSONArray2.optJSONObject(i2);
                    if (optJSONObject3 != null) {
                        JSONObject optJSONObject4 = optJSONObject3.optJSONObject("channelVideoPlayerRenderer");
                        if (optJSONObject4 != null && channelInfo.spotlight == null) {
                            InnertubeEndpoint.Video video = new InnertubeEndpoint.Video();
                            video.id = optJSONObject4.optString("videoId", "");
                            video.title = text(optJSONObject4.optJSONObject("title"));
                            video.views = text(optJSONObject4.optJSONObject("viewCountText"));
                            video.published = text(optJSONObject4.optJSONObject("publishedTimeText"));
                            video.description = text(optJSONObject4.optJSONObject("description"));
                            video.channel = channelInfo.name;
                            video.channelId = channelInfo.id;
                            if (video.id.matches("[A-Za-z0-9_-]{11}")) {
                                channelInfo.spotlight = video;
                            }
                        }
                        JSONObject optJSONObject5 = optJSONObject3.optJSONObject("shelfRenderer");
                        if (optJSONObject5 != null) {
                            HomeShelf readShelf = readShelf(optJSONObject5, channelInfo);
                            if (!readShelf.isEmpty()) {
                                channelInfo.shelves.add(readShelf);
                            }
                        }
                    }
                }
            }
        }
    }

    private static HomeShelf readShelf(JSONObject jSONObject, ChannelInfo channelInfo) {
        HomeShelf homeShelf = new HomeShelf();
        homeShelf.title = text(jSONObject.optJSONObject("title"));
        JSONObject optJSONObject = jSONObject.optJSONObject("content");
        if (optJSONObject == null) {
            return homeShelf;
        }
        ArrayList<JSONObject> arrayList = new ArrayList();
        collectRenderers(optJSONObject, new String[]{"gridChannelRenderer", "channelRenderer"}, arrayList, 30);
        for (JSONObject jSONObject2 : arrayList) {
            String optString = jSONObject2.optString("channelId", "");
            if (optString.matches("UC[A-Za-z0-9_-]{22}")) {
                String str = "";
                JSONObject optJSONObject2 = jSONObject2.optJSONObject("thumbnail");
                JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("thumbnails") : null;
                if (optJSONArray != null && optJSONArray.length() > 0) {
                    str = InnertubeEndpoint.absoluteUrl(optJSONArray.optJSONObject(optJSONArray.length() - 1).optString("url", ""));
                }
                homeShelf.channels.add(new String[]{optString, text(jSONObject2.optJSONObject("title")), str, text(jSONObject2.optJSONObject("subscriberCountText"))});
            }
        }
        if (!homeShelf.channels.isEmpty()) {
            return homeShelf;
        }
        collectPlaylists(optJSONObject, homeShelf.playlists);
        if (!homeShelf.playlists.isEmpty()) {
            return homeShelf;
        }
        for (JSONObject jSONObject3 : (Iterable<JSONObject>) (Iterable) collectVideoRenderers(optJSONObject, 30)) {
            if (!jSONObject3.has("contentType") || "LOCKUP_CONTENT_TYPE_VIDEO".equals(jSONObject3.optString("contentType"))) {
                InnertubeEndpoint.Video parseVideo = InnertubeEndpoint.parseVideo(jSONObject3);
                if (parseVideo != null && !parseVideo.id.isEmpty()) {
                    if (parseVideo.channel.isEmpty()) {
                        parseVideo.channel = channelInfo.name;
                    }
                    if (parseVideo.channelId.isEmpty()) {
                        parseVideo.channelId = channelInfo.id;
                    }
                    homeShelf.videos.add(parseVideo);
                }
            }
        }
        return homeShelf;
    }

    public static ChannelInfo fetchChannelInfo(String str, Config config) throws Exception {
        synchronized (CHANNEL_INFO) {
            Object[] objArr = (Object[]) CHANNEL_INFO.get(str);
            if (objArr != null && System.currentTimeMillis() - ((Long) objArr[1]).longValue() < 3600000) {
                return (ChannelInfo) objArr[0];
            }
            ChannelInfo readChannelInfo = readChannelInfo(fetchBrowse(str, "channel", config), str);
            loadAbout(readChannelInfo, config);
            synchronized (CHANNEL_INFO) {
                CHANNEL_INFO.put(str, new Object[]{readChannelInfo, Long.valueOf(System.currentTimeMillis())});
            }
            return readChannelInfo;
        }
    }

    static ChannelInfo readChannelInfo(JSONObject jSONObject, String str) {
        JSONObject findObject = findObject(jSONObject, "channelMetadataRenderer");
        JSONObject findObject2 = findObject(jSONObject, "pageHeaderRenderer");
        if (findObject2 == null) {
            findObject2 = findObject(jSONObject, "c4TabbedHeaderRenderer");
        }
        JSONObject optJSONObject = findObject2 != null ? findObject2.optJSONObject("content") : null;
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("pageHeaderViewModel") : null;
        String optString = findObject != null ? findObject.optString("externalId", str) : str;
        String optString2 = findObject != null ? findObject.optString("title", "") : "";
        if (optString2.isEmpty()) {
            optString2 = text(findObject2 != null ? findObject2.optJSONObject("title") : null);
        }
        if (optString2.isEmpty() && optJSONObject2 != null) {
            JSONObject optJSONObject3 = optJSONObject2.optJSONObject("title");
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("dynamicTextViewModel") : null;
            optString2 = text(optJSONObject4 != null ? optJSONObject4.optJSONObject("text") : null);
        }
        String optString3 = findObject != null ? findObject.optString("description", "") : "";
        if (optString3.isEmpty() && findObject2 != null) {
            optString3 = text(findObject2.optJSONObject("description"));
            if (optString3.isEmpty()) {
                JSONObject optJSONObject5 = optJSONObject2 != null ? optJSONObject2.optJSONObject("description") : null;
                optString3 = text(optJSONObject5 != null ? optJSONObject5.optJSONObject("descriptionPreviewViewModel") : null);
            }
        }
        String findAvatar = findAvatar(jSONObject);
        String text = text(findObject2 != null ? findObject2.optJSONObject("subscriberCountText") : null);
        String text2 = text(findObject2 != null ? findObject2.optJSONObject("videosCountText") : null);
        if (text2.isEmpty() && findObject2 != null) {
            text2 = text(findObject2.optJSONObject("videoCountText"));
        }
        if (optJSONObject2 != null) {
            JSONObject optJSONObject6 = optJSONObject2.optJSONObject("metadata");
            JSONObject optJSONObject7 = optJSONObject6 != null ? optJSONObject6.optJSONObject("contentMetadataViewModel") : null;
            JSONArray optJSONArray = optJSONObject7 != null ? optJSONObject7.optJSONArray("metadataRows") : null;
            if (optJSONArray != null) {
                for (int i = 0; i < optJSONArray.length(); i++) {
                    JSONObject optJSONObject8 = optJSONArray.optJSONObject(i);
                    JSONArray optJSONArray2 = optJSONObject8 != null ? optJSONObject8.optJSONArray("metadataParts") : null;
                    if (optJSONArray2 != null) {
                        for (int i2 = 0; i2 < optJSONArray2.length(); i2++) {
                            JSONObject optJSONObject9 = optJSONArray2.optJSONObject(i2);
                            JSONObject optJSONObject10 = optJSONObject9 != null ? optJSONObject9.optJSONObject("text") : null;
                            String optString4 = optJSONObject10 != null ? optJSONObject10.optString("content", "") : "";
                            String lowerCase = optString4.toLowerCase(Locale.US);
                            if (text.isEmpty() && lowerCase.contains("subscriber")) {
                                text = optString4;
                            }
                            if (text2.isEmpty() && lowerCase.contains("video")) {
                                text2 = optString4;
                            }
                        }
                    }
                }
            }
        }
        ChannelInfo channelInfo = new ChannelInfo();
        channelInfo.id = optString;
        channelInfo.name = optString2;
        channelInfo.description = optString3;
        channelInfo.avatar = InnertubeEndpoint.absoluteUrl(findAvatar);
        channelInfo.banner = InnertubeEndpoint.absoluteUrl(findBanner(jSONObject));
        channelInfo.subscribers = text;
        channelInfo.uploads = text2;
        if (optJSONObject2 != null) {
            channelInfo.aboutToken = findText(optJSONObject2.optJSONObject("description"), "token");
        }
        try {
            readHome(jSONObject, channelInfo);
        } catch (RuntimeException e) {
            Log.w("ChannelEndpoint", "Home shelves unreadable for " + optString + ": " + e);
        }
        return channelInfo;
    }

    private static void loadAbout(ChannelInfo channelInfo, Config config) {
        if (channelInfo.aboutToken.isEmpty()) {
            return;
        }
        try {
            JSONObject findObject = findObject(InnertubeEndpoint.requestFast("browse", InnertubeEndpoint.context(config).put("continuation", channelInfo.aboutToken), config), "aboutChannelViewModel");
            if (findObject != null) {
                String optString = findObject.optString("description", "");
                if (optString.length() > channelInfo.description.length()) {
                    channelInfo.description = optString;
                }
                channelInfo.country = findObject.optString("country", "");
                channelInfo.views = findObject.optString("viewCountText", "");
                JSONObject optJSONObject = findObject.optJSONObject("joinedDateText");
                channelInfo.joined = optJSONObject != null ? optJSONObject.optString("content", "") : "";
                if (channelInfo.subscribers.isEmpty()) {
                    channelInfo.subscribers = findObject.optString("subscriberCountText", "");
                }
                if (channelInfo.uploads.isEmpty()) {
                    channelInfo.uploads = findObject.optString("videoCountText", "");
                }
                JSONArray optJSONArray = findObject.optJSONArray("links");
                if (optJSONArray != null) {
                    for (int i = 0; i < optJSONArray.length(); i++) {
                        JSONObject optJSONObject2 = optJSONArray.optJSONObject(i);
                        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("channelExternalLinkViewModel") : null;
                        if (optJSONObject3 != null) {
                            JSONObject optJSONObject4 = optJSONObject3.optJSONObject("title");
                            JSONObject optJSONObject5 = optJSONObject3.optJSONObject("link");
                            String optString2 = optJSONObject5 != null ? optJSONObject5.optString("content", "") : "";
                            if (!optString2.isEmpty()) {
                                List list = channelInfo.links;
                                String[] strArr = new String[2];
                                strArr[0] = optJSONObject4 != null ? optJSONObject4.optString("content", "") : "";
                                strArr[1] = optString2;
                                list.add(strArr);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.i("Channel", "about of " + channelInfo.id + " failed: " + e);
        }
    }

    private static String findBanner(JSONObject jSONObject) {
        JSONObject optJSONObject;
        JSONObject findObject = findObject(jSONObject, "imageBannerViewModel");
        JSONObject optJSONObject2 = findObject != null ? findObject.optJSONObject("image") : null;
        JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("sources") : null;
        if (optJSONArray == null) {
            JSONObject findObject2 = findObject(jSONObject, "c4TabbedHeaderRenderer");
            JSONObject optJSONObject3 = findObject2 != null ? findObject2.optJSONObject("banner") : null;
            optJSONArray = optJSONObject3 != null ? optJSONObject3.optJSONArray("thumbnails") : null;
        }
        return (optJSONArray == null || optJSONArray.length() == 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? "" : optJSONObject.optString("url", "");
    }

    private static String channelEntry(JSONObject jSONObject, String str, String str2) {
        ChannelInfo readChannelInfo = readChannelInfo(jSONObject, str);
        String str3 = readChannelInfo.id;
        String str4 = readChannelInfo.name;
        String str5 = readChannelInfo.description;
        String str6 = readChannelInfo.avatar;
        String str7 = readChannelInfo.subscribers;
        String str8 = readChannelInfo.uploads;
        String utcNow = InnertubeEndpoint.utcNow();
        String escape = XmlUtil.escape(str3);
        String escape2 = XmlUtil.escape(str4);
        String escape3 = XmlUtil.escape(str5);
        String escape4 = XmlUtil.escape(str2);
        StringBuilder append = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>").append("<entry xmlns='http://www.w3.org/2005/Atom'").append(" xmlns:media='http://search.yahoo.com/mrss/'").append(" xmlns:gd='http://schemas.google.com/g/2005'").append(" xmlns:yt='http://gdata.youtube.com/schemas/2007'>").append("<id>").append(escape4).append("/feeds/api/users/").append(escape).append("</id>").append("<published>2005-04-15T00:00:00.000Z</published>").append("<updated>").append(utcNow).append("</updated>").append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#userProfile'/>").append("<title type='text'>").append(escape2).append("</title>").append("<summary>").append(escape3).append("</summary>").append("<content type='text'>").append(escape3).append("</content>").append("<link rel='alternate' type='text/html' href='https://www.youtube.com/channel/").append(escape).append("'/>").append("<link rel='self' type='application/atom+xml' href='").append(escape4).append("/feeds/api/users/").append(escape).append("?v=2'/>").append("<author><name>").append(escape2).append("</name><uri>").append(escape4).append("/feeds/api/users/").append(escape).append("</uri></author>");
        appendFeedLink(append, escape4, escape, "contacts", "user.contacts", "0", true);
        appendFeedLink(append, escape4, escape, "inbox", "user.inbox", "", false);
        appendFeedLink(append, escape4, escape, "playlists", "user.playlists", "", false);
        appendFeedLink(append, escape4, escape, "subscriptions", "user.subscriptions", "0", true);
        appendFeedLink(append, escape4, escape, "uploads", "user.uploads", numericCount(str8), true);
        appendFeedLink(append, escape4, escape, "newsubscriptionvideos", "user.newsubscriptionvideos", "", false);
        append.append("<yt:maxUploadDuration seconds='0'/>").append("<yt:statistics lastWebAccess='").append(utcNow).append("' subscriberCount='").append(XmlUtil.escape(numericCount(str7))).append("' videoWatchCount='0' viewCount='0' totalUploadViews='0'/>").append("<yt:channelId>").append(escape).append("</yt:channelId>").append("<yt:channelStatistics subscriberCount='").append(XmlUtil.escape(numericCount(str7))).append("' viewCount='0'/>");
        if (!str6.isEmpty()) {
            append.append("<media:thumbnail url='").append(XmlUtil.escape(str6)).append("'/>");
        }
        append.append("<yt:username display='").append(escape2).append("'>").append(escape).append("</yt:username></entry>");
        return append.toString();
    }

    private static String uploadsFeed(String str, String str2, int i, int i2, Config config, Context context, boolean[] zArr) throws Exception {
        Uploads loadUploads = loadUploads(str, (i + i2) - 1, config);
        List list = loadUploads.videos;
        int min = Math.min(i - 1, list.size());
        int min2 = Math.min(i2, list.size() - min);
        ArrayList arrayList = new ArrayList(list.subList(min, min + min2));
        zArr[0] = InnertubeEndpoint.enrichVideos(arrayList, config, context);
        String str3 = loadUploads.channelName;
        if (str3.isEmpty()) {
            Iterator it = arrayList.iterator();
            while (true) {
                if (!it.hasNext()) {
                    break;
                }
                InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it.next();
                if (!video.channel.isEmpty()) {
                    str3 = video.channel;
                    break;
                }
            }
        }
        List completeFeedVideos = InnertubeEndpoint.completeFeedVideos(arrayList);
        if (str3.isEmpty()) {
            str3 = str;
        }
        String str4 = str2 + "/feeds/api/users/" + str + "/uploads";
        return InnertubeEndpoint.buildFeed(completeFeedVideos, "Uploads from " + str3, str4, str2, i, ((loadUploads.hasMore || list.size() > min + min2) && !completeFeedVideos.isEmpty()) ? str4 + "?start-index=" + (i + min2) + "&max-results=" + i2 : "");
    }

    private static Object uploadItems(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("continuationContents");
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("richGridContinuation") : null;
        Object opt = optJSONObject2 != null ? optJSONObject2.opt("contents") : null;
        if (opt == null) {
            opt = jSONObject.opt("onResponseReceivedActions");
        }
        if (opt == null) {
            opt = jSONObject.opt("onResponseReceivedEndpoints");
        }
        return opt != null ? opt : jSONObject;
    }

    private static String findUploadContinuation(Object obj) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findUploadContinuation = findUploadContinuation(jSONArray.opt(i));
                    if (!findUploadContinuation.isEmpty()) {
                        return findUploadContinuation;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject("continuationItemRenderer");
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("continuationEndpoint") : null;
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("continuationCommand") : null;
        if (optJSONObject3 != null) {
            String optString = optJSONObject3.optString("token", "");
            if (!optString.isEmpty()) {
                return optString;
            }
        }
        JSONObject optJSONObject4 = jSONObject.optJSONObject("continuationItemViewModel");
        if (optJSONObject4 != null) {
            String findFirst = findFirst(optJSONObject4.opt("continuationCommand"), "token");
            if (!findFirst.isEmpty()) {
                return findFirst;
            }
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys != null) {
            int i2 = 0;
            while (keys.hasNext()) {
                String findUploadContinuation2 = findUploadContinuation(jSONObject.opt(keys.next()));
                if (!findUploadContinuation2.isEmpty()) {
                    return findUploadContinuation2;
                }
                i2++;
            }
            return "";
        }
        return "";
    }

    private static boolean containsVideo(List list, String str) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            if (str.equals(((InnertubeEndpoint.Video) it.next()).id)) {
                return true;
            }
        }
        return false;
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

    public static final class Post {
        String id = "";
        String author = "";
        String authorId = "";
        String avatar = "";
        String text = "";
        String published = "";
        String likes = "";
        String comments = "";
        String image = "";
        String imageFull = "";
        String likeAction = "";
        String unlikeAction = "";
        String dislikeAction = "";
        String undislikeAction = "";
        String voteStatus = "";
        final List runs = new ArrayList();

        Post() {
        }
    }

    private static String[] toggleActions(JSONObject jSONObject, String str) {
        JSONObject optJSONObject = jSONObject != null ? jSONObject.optJSONObject(str) : null;
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("toggleButtonRenderer") : null;
        return optJSONObject2 != null ? new String[]{findText(optJSONObject2.optJSONObject("defaultServiceEndpoint"), "action"), findText(optJSONObject2.optJSONObject("toggledServiceEndpoint"), "action")} : new String[]{"", ""};
    }

    private static String runLink(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("navigationEndpoint");
        if (optJSONObject == null) {
            return null;
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("urlEndpoint");
        if (optJSONObject2 != null) {
            String optString = optJSONObject2.optString("url", "");
            Matcher matcher = REDIRECT_TARGET.matcher(optString);
            if (!optString.contains("/redirect") || !matcher.find()) {
                return !optString.startsWith("/") ? optString : "https://www.youtube.com" + optString;
            }
            try {
                return URLDecoder.decode(matcher.group(1), "UTF-8");
            } catch (UnsupportedEncodingException e) {
                return optString;
            }
        }
        JSONObject optJSONObject3 = optJSONObject.optJSONObject("watchEndpoint");
        if (optJSONObject3 != null) {
            return "https://www.youtube.com/watch?v=" + optJSONObject3.optString("videoId", "");
        }
        String findText = findText(optJSONObject.optJSONObject("commandMetadata"), "url");
        if (findText.isEmpty()) {
            return null;
        }
        return "https://www.youtube.com" + findText;
    }

    public static final class Posts {
        final List posts = new ArrayList();
        String continuation = "";

        Posts() {
        }
    }

    public static List loadCommunity(String str, int i, Config config) throws Exception {
        return communityPage(str, i, config).posts;
    }

    public static Posts communityPage(String channelId, int limit, Config config) throws Exception {
        Posts loaded;
        synchronized (COMMUNITY) {
            Long age = (Long) COMMUNITY_AGE.get(channelId);
            loaded = (Posts) COMMUNITY.get(channelId);
            if (loaded == null || age == null
                    || System.currentTimeMillis() - age.longValue() > POSTS_MAX_AGE_MS) {
                loaded = new Posts();
                COMMUNITY.put(channelId, loaded);
                COMMUNITY_AGE.put(channelId, Long.valueOf(System.currentTimeMillis()));
            }
        }
        synchronized (loaded) {
            boolean first = loaded.posts.isEmpty() && loaded.continuation.isEmpty();
            for (int request = 0; request < 5 && loaded.posts.size() < limit; request++) {
                if (!first && loaded.continuation.isEmpty()) break;
                JSONObject payload = first
                        ? InnertubeEndpoint.context(config).put("browseId", channelId)
                                .put("params", POSTS_TAB_PARAMS)
                        : InnertubeEndpoint.context(config).put("continuation", loaded.continuation);
                JSONObject page = InnertubeEndpoint.request("browse", payload, config);
                first = false;
                int before = loaded.posts.size();
                List<JSONObject> threads = new ArrayList<JSONObject>();
                collectRenderers(page, new String[]{"backstagePostRenderer", "postRenderer"}, threads,
                        limit + POSTS_PER_PAGE);
                for (JSONObject renderer : threads) {
                    Post post = parsePost(renderer);
                    if (post.text.isEmpty() && post.image.isEmpty()) continue;
                    if (containsPost(loaded.posts, post.id)) continue;
                    loaded.posts.add(post);
                }
                loaded.continuation = findUploadContinuation(page);
                if (loaded.posts.size() == before) {
                    loaded.continuation = "";
                    break;
                }
            }
            return loaded;
        }
    }

    public static void rememberHomePosts(JSONObject jSONObject) {
        ArrayList arrayList = new ArrayList();
        collectRenderers(jSONObject, new String[]{"backstagePostRenderer", "postRenderer"}, arrayList, 3);
        homePostRenderers = arrayList;
    }

    public static List homePosts(List list, final Config config) throws Exception {
        ArrayList arrayList = new ArrayList();
        Iterator it = homePostRenderers.iterator();
        while (it.hasNext()) {
            addHomePost(arrayList, parsePost((JSONObject) it.next()));
        }
        if (arrayList.size() >= 2) {
            return arrayList;
        }
        LinkedHashSet linkedHashSet = new LinkedHashSet();
        if (YouTubeAuth.signedIn()) {
            Iterator it2 = InnertubeEndpoint.subscribedChannels(config).iterator();
            while (it2.hasNext()) {
                linkedHashSet.add(((String[]) it2.next())[0]);
            }
        }
        LinkedHashSet linkedHashSet2 = new LinkedHashSet();
        Iterator it3 = list.iterator();
        while (it3.hasNext()) {
            InnertubeEndpoint.Video video = (InnertubeEndpoint.Video) it3.next();
            if (linkedHashSet.contains(video.channelId)) {
                linkedHashSet2.add(video.channelId);
            }
        }
        linkedHashSet2.addAll(linkedHashSet);
        Iterator it4 = list.iterator();
        while (it4.hasNext()) {
            InnertubeEndpoint.Video video2 = (InnertubeEndpoint.Video) it4.next();
            if (video2.channelId != null && video2.channelId.startsWith("UC")) {
                linkedHashSet2.add(video2.channelId);
            }
        }
        ExecutorService newFixedThreadPool = Executors.newFixedThreadPool(3);
        try {
            ArrayList<Future> arrayList2 = new ArrayList();
            Iterator it5 = linkedHashSet2.iterator();
            while (it5.hasNext()) {
                final String str = (String) it5.next();
                if (arrayList2.size() >= HOME_POST_CHANNELS) {
                    break;
                }
                arrayList2.add(newFixedThreadPool.submit(new Callable() {
                    @Override
                    public List call() throws Exception {
                        return new ArrayList(ChannelEndpoint.loadCommunity(str, 1, config));
                    }
                }));
            }
            long currentTimeMillis = System.currentTimeMillis() + HOME_POST_WAIT_MS;
            for (Future future : arrayList2) {
                if (arrayList.size() >= 3) {
                    break;
                }
                try {
                    List list2 = (List) future.get(Math.max(1L, currentTimeMillis - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                    if (!list2.isEmpty()) {
                        addHomePost(arrayList, (Post) list2.get(0));
                    }
                } catch (Exception e) {
                    Log.i("YouTubeAuth", "No post for Home: " + e.getClass().getSimpleName());
                }
            }
            return arrayList;
        } finally {
            newFixedThreadPool.shutdownNow();
        }
    }

    private static void addHomePost(List list, Post post) {
        if (list.size() >= 3) {
            return;
        }
        if ((post.text.isEmpty() && post.image.isEmpty()) || post.published.contains("year") || containsPost(list, post.id)) {
            return;
        }
        list.add(post);
    }

    private static boolean containsPost(List list, String str) {
        if (str.isEmpty()) {
            return false;
        }
        Iterator it = list.iterator();
        while (it.hasNext()) {
            if (str.equals(((Post) it.next()).id)) {
                return true;
            }
        }
        return false;
    }

    private static Post parsePost(JSONObject jSONObject) {
        Post post = new Post();
        post.id = jSONObject.optString("postId", "");
        post.author = textOf(jSONObject.optJSONObject("authorText"));
        post.authorId = findText(jSONObject.optJSONObject("authorEndpoint"), "browseId");
        post.avatar = InnertubeEndpoint.absoluteUrl(firstThumbnail(jSONObject.optJSONObject("authorThumbnail")));
        post.text = textOf(jSONObject.optJSONObject("contentText"));
        post.published = textOf(jSONObject.optJSONObject("publishedTimeText"));
        if (post.published.isEmpty()) {
            post.published = textOf(jSONObject.optJSONObject("publishedTime"));
        }
        if (post.published.isEmpty()) {
            post.published = findText(jSONObject.optJSONObject("publishedTimeText"), "simpleText");
        }
        post.likes = textOf(jSONObject.optJSONObject("voteCount"));
        JSONObject findObject = findObject(jSONObject.optJSONObject("actionButtons"), "replyButton");
        JSONObject optJSONObject = findObject != null ? findObject.optJSONObject("buttonRenderer") : null;
        post.comments = optJSONObject != null ? textOf(optJSONObject.optJSONObject("text")) : "";
        JSONObject optJSONObject2 = jSONObject.optJSONObject("backstageAttachment");
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("backstageImageRenderer") : null;
        if (optJSONObject3 != null) {
            post.image = InnertubeEndpoint.absoluteUrl(thumbnailAbout(optJSONObject3.optJSONObject("image"), 480));
            post.imageFull = InnertubeEndpoint.absoluteUrl(thumbnailAbout(optJSONObject3.optJSONObject("image"), 1440));
        }
        JSONObject findObject2 = findObject(jSONObject.optJSONObject("actionButtons"), "commentActionButtonsRenderer");
        String[] strArr = toggleActions(findObject2, "likeButton");
        String[] strArr2 = toggleActions(findObject2, "dislikeButton");
        post.likeAction = strArr[0];
        post.unlikeAction = strArr[1];
        post.dislikeAction = strArr2[0];
        post.undislikeAction = strArr2[1];
        post.voteStatus = jSONObject.optString("voteStatus", "");
        JSONObject optJSONObject4 = jSONObject.optJSONObject("contentText");
        JSONArray optJSONArray = optJSONObject4 != null ? optJSONObject4.optJSONArray("runs") : null;
        for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
            JSONObject optJSONObject5 = optJSONArray.optJSONObject(i);
            if (optJSONObject5 != null) {
                post.runs.add(new String[]{optJSONObject5.optString("text", ""), runLink(optJSONObject5)});
            }
        }
        return post;
    }

    private static String textOf(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        JSONArray optJSONArray = jSONObject.optJSONArray("runs");
        if (optJSONArray == null) {
            return jSONObject.optString("simpleText", "");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < optJSONArray.length(); i++) {
            JSONObject optJSONObject = optJSONArray.optJSONObject(i);
            if (optJSONObject != null) {
                sb.append(optJSONObject.optString("text", ""));
            }
        }
        return sb.toString();
    }

    private static String firstThumbnail(JSONObject jSONObject) {
        JSONArray optJSONArray = jSONObject != null ? jSONObject.optJSONArray("thumbnails") : null;
        JSONObject optJSONObject = (optJSONArray == null || optJSONArray.length() == 0) ? null : optJSONArray.optJSONObject(0);
        return optJSONObject != null ? optJSONObject.optString("url", "") : "";
    }

    private static String thumbnailAbout(JSONObject jSONObject, int i) {
        JSONArray optJSONArray = jSONObject != null ? jSONObject.optJSONArray("thumbnails") : null;
        if (optJSONArray == null || optJSONArray.length() == 0) {
            return "";
        }
        JSONObject jSONObject2 = null;
        int i2 = Integer.MAX_VALUE;
        for (int i3 = 0; i3 < optJSONArray.length(); i3++) {
            JSONObject optJSONObject = optJSONArray.optJSONObject(i3);
            if (optJSONObject != null) {
                int optInt = optJSONObject.optInt("width", 0);
                int abs = optInt > 0 ? Math.abs(optInt - i) : i;
                if (abs < i2) {
                    i2 = abs;
                    jSONObject2 = optJSONObject;
                }
            }
        }
        return jSONObject2 != null ? jSONObject2.optString("url", "") : "";
    }

    private static String findText(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findText = findText(jSONArray.opt(i), str);
                    if (!findText.isEmpty()) {
                        return findText;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        if (jSONObject.has(str)) {
            return jSONObject.optString(str, "");
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findText2 = findText(jSONObject.opt(keys.next()), str);
            if (!findText2.isEmpty()) {
                return findText2;
            }
            i2++;
        }
        return "";
    }

    public static final class ChannelPlaylists {
        final List playlists = new ArrayList();
        String channelName = "";
        String continuation = "";

        ChannelPlaylists() {
        }
    }

    public static ChannelPlaylists loadPlaylists(String str, int i, Config config) throws Exception {
        ChannelPlaylists channelPlaylists = new ChannelPlaylists();
        JSONObject fetchBrowse = fetchBrowse(str, "playlists", config);
        JSONObject findObject = findObject(fetchBrowse, "channelMetadataRenderer");
        if (findObject != null) {
            channelPlaylists.channelName = findObject.optString("title", "");
        }
        int i2 = 0;
        while (i2 < POSTS_PER_PAGE) {
            Object uploadItems = i2 != 0 ? uploadItems(fetchBrowse) : fetchBrowse;
            collectPlaylists(uploadItems, channelPlaylists.playlists);
            channelPlaylists.continuation = findUploadContinuation(uploadItems);
            if (channelPlaylists.continuation.isEmpty() || channelPlaylists.playlists.size() >= i) {
                break;
            }
            fetchBrowse = InnertubeEndpoint.request("browse", InnertubeEndpoint.context(config).put("continuation", channelPlaylists.continuation), config);
            i2++;
        }
        return channelPlaylists;
    }

    public static final class PlaylistSummary {
        String id = "";
        String title = "";
        String count = "0";
        String firstVideoId = "";
        String thumbnail = "";

        PlaylistSummary() {
        }
    }

    private static String playlistsFeed(String str, String str2, int i, int i2, Config config) throws Exception {
        int i3 = (i + i2) - 1;
        ChannelPlaylists loadPlaylists = loadPlaylists(str, i3, config);
        List list = loadPlaylists.playlists;
        String str3 = loadPlaylists.continuation;
        String str4 = loadPlaylists.channelName;
        if (str4.isEmpty()) {
            str4 = str;
        }
        int min = Math.min(i - 1, list.size());
        int min2 = Math.min(i2, list.size() - min);
        List<PlaylistSummary> subList = list.subList(min, min + min2);
        String escape = XmlUtil.escape(str2);
        String escape2 = XmlUtil.escape(str);
        String escape3 = XmlUtil.escape(str4);
        String str5 = escape + "/feeds/api/users/" + escape2;
        StringBuilder append = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>").append("<feed xmlns='http://www.w3.org/2005/Atom' xmlns:media='http://search.yahoo.com/mrss/'").append(" xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'").append(" xmlns:gd='http://schemas.google.com/g/2005' xmlns:yt='http://gdata.youtube.com/schemas/2007'>").append("<id>").append(str5).append("/playlists</id>").append("<updated>").append(InnertubeEndpoint.utcNow()).append("</updated>").append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#playlistLink'/>").append("<title type='text'>Playlists of ").append(escape3).append("</title>").append("<logo>http://www.youtube.com/img/pic_youtubelogo_123x63.gif</logo>").append("<link rel='related' type='application/atom+xml' href='").append(str5).append("'/>").append("<author><name>").append(escape3).append("</name><uri>").append(str5).append("</uri></author>").append("<openSearch:totalResults>").append(!str3.isEmpty() ? Math.max(list.size(), i3 + 1) : list.size()).append("</openSearch:totalResults>").append("<openSearch:startIndex>").append(i).append("</openSearch:startIndex>").append("<openSearch:itemsPerPage>").append(i2).append("</openSearch:itemsPerPage>");
        if (!subList.isEmpty() && (!str3.isEmpty() || list.size() > min + min2)) {
            append.append("<link rel='next' type='application/atom+xml' href='").append(str5).append("/playlists?start-index=").append(i + min2).append("&amp;max-results=").append(i2).append("'/>");
        }
        for (PlaylistSummary playlistSummary : subList) {
            String escape4 = XmlUtil.escape(playlistSummary.id);
            String escape5 = XmlUtil.escape(playlistSummary.count);
            String str6 = str5 + "/playlists/" + escape4;
            append.append("<entry><id>").append(str6).append("</id>").append("<playlistId>").append(escape4).append("</playlistId>").append("<yt:playlistId>").append(escape4).append("</yt:playlistId>").append("<published>2008-08-25T10:05:58.000-07:00</published>").append("<updated>").append(InnertubeEndpoint.utcNow()).append("</updated>").append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#playlistLink'/>").append("<title type='text'>").append(XmlUtil.escape(playlistSummary.title)).append("</title>").append("<content type='text' src='").append(str6).append("'>None</content>").append("<link rel='related' type='application/atom+xml' href='").append(str5).append("'/>").append("<link rel='alternate' type='text/html' href='https://www.youtube.com/playlist?list=").append(escape4).append("'/>").append("<link rel='self' type='application/atom+xml' href='").append(str6).append("'/>").append("<author><name>").append(escape3).append("</name><uri>").append(str5).append("</uri><yt:userId>").append(escape2).append("</yt:userId></author>").append("<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#playlist' href='").append(escape + "/feeds/api/playlists/" + escape4).append("' countHint='").append(escape5).append("'/>").append("<yt:description>None</yt:description><yt:countHint>").append(escape5).append("</yt:countHint><summary></summary><media:group>");
            if (!playlistSummary.firstVideoId.isEmpty()) {
                for (String str7 : new String[]{"default", "mqdefault", "hqdefault"}) {
                    append.append("<media:thumbnail url='https://i.ytimg.com/vi/").append(XmlUtil.escape(playlistSummary.firstVideoId)).append("/").append(str7).append(".jpg' yt:name='").append(str7).append("'/>");
                }
            } else if (!playlistSummary.thumbnail.isEmpty()) {
                append.append("<media:thumbnail url='").append(XmlUtil.escape(playlistSummary.thumbnail)).append("' yt:name='hqdefault'/>");
            }
            append.append("<media:title type='plain'>").append(XmlUtil.escape(playlistSummary.title)).append("</media:title>").append("</media:group></entry>");
        }
        return append.append("</feed>").toString();
    }

    private static void collectPlaylists(Object obj, List list) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    collectPlaylists(jSONArray.opt(i), list);
                }
                return;
            }
            return;
        }
        JSONObject jSONObject = (JSONObject) obj;
        for (String str : new String[]{"gridPlaylistRenderer", "playlistRenderer", "compactPlaylistRenderer"}) {
            JSONObject optJSONObject = jSONObject.optJSONObject(str);
            if (optJSONObject != null) {
                PlaylistSummary playlistSummary = new PlaylistSummary();
                playlistSummary.id = optJSONObject.optString("playlistId", "");
                playlistSummary.title = text(optJSONObject.optJSONObject("title"));
                String text = text(optJSONObject.optJSONObject("videoCountText"));
                if (text.isEmpty()) {
                    text = text(optJSONObject.optJSONObject("videoCountShortText"));
                }
                if (text.isEmpty()) {
                    text = optJSONObject.optString("videoCount", "");
                }
                playlistSummary.count = numericCount(text);
                playlistSummary.firstVideoId = findFirst(optJSONObject, "videoId");
                addPlaylist(list, playlistSummary);
            }
        }
        JSONObject optJSONObject2 = jSONObject.optJSONObject("lockupViewModel");
        String optString = optJSONObject2 != null ? optJSONObject2.optString("contentType", "") : "";
        if ("LOCKUP_CONTENT_TYPE_PLAYLIST".equals(optString) || "LOCKUP_CONTENT_TYPE_PODCAST".equals(optString) || "LOCKUP_CONTENT_TYPE_COURSE".equals(optString)) {
            PlaylistSummary playlistSummary2 = new PlaylistSummary();
            playlistSummary2.id = optJSONObject2.optString("contentId", "");
            JSONObject optJSONObject3 = optJSONObject2.optJSONObject("metadata");
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("lockupMetadataViewModel") : null;
            JSONObject optJSONObject5 = optJSONObject4 != null ? optJSONObject4.optJSONObject("title") : null;
            playlistSummary2.title = optJSONObject5 != null ? optJSONObject5.optString("content", "") : "";
            String findMatchingString = findMatchingString(optJSONObject2.opt("contentImage"), VIDEO_COUNT);
            if (findMatchingString.isEmpty()) {
                findMatchingString = findMatchingString(optJSONObject2.opt("metadata"), VIDEO_COUNT);
            }
            playlistSummary2.count = numericCount(findMatchingString);
            playlistSummary2.firstVideoId = findFirst(optJSONObject2, "videoId");
            JSONObject findObject = findObject(optJSONObject2, "image");
            JSONArray optJSONArray = findObject != null ? findObject.optJSONArray("sources") : null;
            JSONObject optJSONObject6 = (optJSONArray == null || optJSONArray.length() == 0) ? null : optJSONArray.optJSONObject(optJSONArray.length() - 1);
            if (optJSONObject6 != null) {
                playlistSummary2.thumbnail = optJSONObject6.optString("url", "");
            }
            addPlaylist(list, playlistSummary2);
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return;
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String next = keys.next();
            if (!"lockupViewModel".equals(next)) {
                collectPlaylists(jSONObject.opt(next), list);
            }
            i2++;
        }
    }

    private static void addPlaylist(List list, PlaylistSummary playlistSummary) {
        if (playlistSummary.id.startsWith("VL")) {
            playlistSummary.id = playlistSummary.id.substring(2);
        }
        if (!playlistSummary.id.isEmpty() && playlistSummary.id.matches("[A-Za-z0-9_-]+")) {
            Iterator it = list.iterator();
            while (it.hasNext()) {
                if (((PlaylistSummary) it.next()).id.equals(playlistSummary.id)) {
                    return;
                }
            }
            if (playlistSummary.title.isEmpty()) {
                playlistSummary.title = "Playlist";
            }
            list.add(playlistSummary);
        }
    }

    private static String findMatchingString(Object obj, Pattern pattern) {
        if (obj instanceof String) {
            return !pattern.matcher((String) obj).find() ? "" : (String) obj;
        }
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findMatchingString = findMatchingString(jSONArray.opt(i), pattern);
                    if (!findMatchingString.isEmpty()) {
                        return findMatchingString;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findMatchingString2 = findMatchingString(jSONObject.opt(keys.next()), pattern);
            if (!findMatchingString2.isEmpty()) {
                return findMatchingString2;
            }
            i2++;
        }
        return "";
    }

    private static List collectVideoRenderers(Object obj, int i) {
        ArrayList arrayList = new ArrayList();
        collectRenderers(obj, new String[]{"videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "videoWithContextRenderer", "lockupViewModel"}, arrayList, i);
        return arrayList;
    }

    private static void collectRenderers(Object obj, String[] strArr, List list, int i) {
        if (list.size() < i) {
            if (!(obj instanceof JSONObject)) {
                if (obj instanceof JSONArray) {
                    JSONArray jSONArray = (JSONArray) obj;
                    for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                        collectRenderers(jSONArray.opt(i2), strArr, list, i);
                    }
                    return;
                }
                return;
            }
            JSONObject jSONObject = (JSONObject) obj;
            for (String str : strArr) {
                JSONObject optJSONObject = jSONObject.optJSONObject(str);
                if (optJSONObject != null && !list.contains(optJSONObject)) {
                    list.add(optJSONObject);
                }
            }
            Iterator<String> keys = jSONObject.keys();
            if (keys == null) {
                return;
            }
            int i3 = 0;
            while (keys.hasNext() && list.size() < i) {
                collectRenderers(jSONObject.opt(keys.next()), strArr, list, i);
                i3++;
            }
        }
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

    private static String findFirst(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findFirst = findFirst(jSONArray.opt(i), str);
                    if (!findFirst.isEmpty()) {
                        return findFirst;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        if (jSONObject.has(str)) {
            return jSONObject.optString(str, "");
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findFirst2 = findFirst(jSONObject.opt(keys.next()), str);
            if (!findFirst2.isEmpty()) {
                return findFirst2;
            }
            i2++;
        }
        return "";
    }

    private static String findAvatar(Object obj) {
        JSONObject optJSONObject;
        JSONObject optJSONObject2;
        JSONObject findObject = findObject(obj, "avatarViewModel");
        JSONObject optJSONObject3 = findObject != null ? findObject.optJSONObject("image") : null;
        JSONArray optJSONArray = optJSONObject3 != null ? optJSONObject3.optJSONArray("sources") : null;
        if (optJSONArray != null && optJSONArray.length() > 0 && (optJSONObject2 = optJSONArray.optJSONObject(optJSONArray.length() - 1)) != null) {
            return optJSONObject2.optString("url", "");
        }
        JSONObject findObject2 = findObject(obj, "avatar");
        if (findObject2 == null) {
            return "";
        }
        JSONArray optJSONArray2 = findObject2.optJSONArray("sources");
        if (optJSONArray2 == null || optJSONArray2.length() == 0) {
            JSONObject optJSONObject4 = findObject2.optJSONObject("image");
            optJSONArray2 = optJSONObject4 != null ? optJSONObject4.optJSONArray("sources") : null;
        }
        if (optJSONArray2 == null || optJSONArray2.length() == 0) {
            JSONObject optJSONObject5 = findObject2.optJSONObject("avatarViewModel");
            JSONObject optJSONObject6 = optJSONObject5 != null ? optJSONObject5.optJSONObject("image") : null;
            optJSONArray2 = optJSONObject6 != null ? optJSONObject6.optJSONArray("sources") : null;
        }
        return (optJSONArray2 == null || optJSONArray2.length() == 0 || (optJSONObject = optJSONArray2.optJSONObject(optJSONArray2.length() - 1)) == null) ? "" : optJSONObject.optString("url", "");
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
        if (optJSONArray == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < optJSONArray.length(); i++) {
            JSONObject optJSONObject = optJSONArray.optJSONObject(i);
            if (optJSONObject != null) {
                sb.append(optJSONObject.optString("text", ""));
            }
        }
        return sb.toString();
    }

    private static String numericCount(String str) {
        if (str == null || str.trim().isEmpty()) {
            return "0";
        }
        Matcher matcher = Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*([kmb]?)").matcher(str.trim().toLowerCase(Locale.US).replace(",", ""));
        if (!matcher.find()) {
            return "0";
        }
        try {
            double parseDouble = Double.parseDouble(matcher.group(1));
            String group = matcher.group(2);
            if ("k".equals(group)) {
                parseDouble *= 1000.0d;
            } else if ("m".equals(group)) {
                parseDouble *= 1000000.0d;
            } else if ("b".equals(group)) {
                parseDouble *= 1.0E9d;
            }
            return Long.toString(Math.round(parseDouble));
        } catch (NumberFormatException e) {
            return "0";
        }
    }

    private static void appendFeedLink(StringBuilder sb, String str, String str2, String str3, String str4, String str5, boolean z) {
        sb.append("<gd:feedLink rel='http://gdata.youtube.com/schemas/2007#").append(str4).append("' href='").append(str).append("/feeds/api/users/").append(str2).append("/").append(str3).append("'");
        if (z) {
            sb.append(" countHint='").append(XmlUtil.escape(str5)).append("'");
        }
        sb.append("/>");
    }

    private static String host(NanoHTTPD.IHTTPSession iHTTPSession) {
        String str = (String) iHTTPSession.getHeaders().get("host");
        return (str == null || str.isEmpty()) ? "127.0.0.1" : str;
    }

    private static NanoHTTPD.Response response(String str) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/atom+xml; charset=utf-8", str);
    }
}
