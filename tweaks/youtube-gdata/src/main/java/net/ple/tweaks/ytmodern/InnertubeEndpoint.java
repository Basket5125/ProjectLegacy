/*
 * Part of the YouTube 15.33-17.34 support added by Bloxxer, based on youtubelocalproxy-v15 (MIT, see
 * assets/LICENSE-youtubelocalproxy-v15.txt). Recovered from the published tweak, so local names are plain.
 */
package net.ple.tweaks.ytmodern;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.tweaks.ytmodern.NanoHTTPD;
import net.ple.tweaks.ytmodern.proto.ProtoWriter;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class InnertubeEndpoint implements Endpoint {
    private static final long ACCOUNT_LISTS_TTL = 300000;
    static final String CATEGORY_CHIP = "cat:";
    static final String CHIP_PARAMS = "vtpchip:";
    private static final long COMMENTS_MAX_AGE_MS = 900000;
    private static final int COMMENT_PAGE = 20;
    static final String DEFAULT_WEB_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:102.0) Gecko/20100101 Firefox/102.0";
    private static final long ENRICH_BUDGET_MS = 2000;
    private static final int FOREIGN_LETTERS_PERCENT = 25;
    private static final String LIVE_NOW = "EgJAAQ==";
    private static final int MAX_REPLY_PAGES_PER_THREAD = 250;
    private static final int MAX_RESULTS = 20;
    private static final int MAX_SHORTS_SECONDS = 60;
    private static final int MUSIC_VIDEO_EVERY = 4;
    private static final String POPULAR_THIS_MONTH = "CAMSBAgEEAE=";
    private static final String POPULAR_THIS_WEEK = "CAMSBAgDEAE=";
    static final String RELATED_CHIP = "vtprc:";
    private static final long RELATED_MAX_AGE_MS = 900000;
    private static final long SEARCH_MAX_AGE_MS = 1800000;
    static final String SHORTS_BROWSE_PARAMS = "vtpshorts";
    static final int SHORTS_MAX_SECONDS = 60;
    static final String SHORTS_QUERY_PREFIX = "vtshorts:";
    static final String SHORTS_SEARCH_PARAMS = "dnRzaG9ydHM=";
    private static final String YOUTUBEI = "https://www.youtube.com/youtubei/v1/";
    private static final String YT2009_CLIENT_VERSION = "2.20230206.06.00";
    private static final String YT2009_VISITOR_DATA = "CgtaUVZYcmNmQXlIUSjtuZ-fBg%3D%3D";
    private static volatile long historyAt;
    private static volatile List historyCache;
    private static volatile long playlistsAt;
    private static volatile List playlistsCache;
    private static long recentShortsAt;
    private static volatile long subscribedAt;
    private static volatile List subscribedCache;
    private final String mode;
    private static List recentShorts = new ArrayList();
    private static final Map REGION_SCRIPTS = regionScripts();
    private static final Map MUSIC_CHARTS = Collections.synchronizedMap(new HashMap());
    private static final Map SEARCHES = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(16);
        }
    };
    private static final ExecutorService PREFETCH = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "search-prefetch");
            thread.setDaemon(true);
            thread.setPriority(1);
            return thread;
        }
    });
    private static final Map RELATED = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(16);
        }
    };
    private static final Map COMMENTS_OFF = Collections.synchronizedMap(new LinkedHashMap(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 64;
        }
    });
    private static final Map COMMENTS_OFF_URL = Collections.synchronizedMap(new HashMap());
    private static final Map COMMENTS = new LinkedHashMap(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(8);
        }
    };
    private static final Map REPLY_TOKENS = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 1500;
        }
    };
    private static final Map REPLY_PAGE_HISTORY = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 128;
        }
    };
    private static final Map CREATE_PARAMS = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 200;
        }
    };
    private static final Map REPLY_PARAM_VIDEOS = new LinkedHashMap(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 500;
        }
    };
    private static final Map DELETE_COMMENT_ACTIONS = new LinkedHashMap(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 500;
        }
    };
    private static final Map SEEN_COMMENTS = new LinkedHashMap(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > 1500;
        }
    };
    static final ThreadLocal ATOM_DATE = new ThreadLocal() {
        @Override
        public SimpleDateFormat initialValue() {
            SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            simpleDateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
            return simpleDateFormat;
        }
    };
    private static volatile List sHomeChips = new ArrayList();
    private static final Map RELATED_CHIPS = new ConcurrentHashMap();
    private static long sUnseenAt = 0;
    private static int sUnseen = 0;
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern COMMENT_LINK = Pattern.compile("[?&]lc=([A-Za-z0-9_.-]+)");
    private static final Pattern LOCKUP_VIDEO_COUNT = Pattern.compile("\"text\":\"([\\d,.\\s]+)\\s*videos?\"");
    private static final Pattern LOCKUP_THUMBNAIL = Pattern.compile("\"url\":\"(https:[^\"]+)\"");
    private static final ExecutorService ENRICH_POOL = MemoryBudget.pool("metadata", 10, 4, 128);
    private static final Map RYD_MEMORY = Collections.synchronizedMap(new LinkedHashMap(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry entry) {
            return size() > MemoryBudget.entries(512);
        }
    });
    private static final Pattern COMPACT_COUNT = Pattern.compile("[0-9][0-9.,]*\\s*[kmb]?");
    private static final Pattern ISO_DURATION = Pattern.compile("(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?");
    private static final Pattern RELATIVE_AGE = Pattern.compile("(\\d+)\\s*(seconds?|minutes?|hours?|days?|weeks?|months?|years?|s|m|h|d|w|mo|y)\\s+ago", 2);
    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d{1,9}))?)?)?\\s*(Z|[+-]\\d{2}:?\\d{2})?");

    public static final class WatchPage {
        final Video video = new Video();
        String ownerAvatar = "";
        String subscribers = "";
        String dateText = "";
        String likeStatus = "";
        String commentCount = "";
        final List related = new ArrayList();
    }

    public InnertubeEndpoint(String str) {
        this.mode = str;
    }

    public static String hl(Config config) {
        String trim = config.getString("hl", "").trim();
        if (!trim.isEmpty()) {
            return trim;
        }
        String language = Locale.getDefault().getLanguage();
        return (language == null || language.isEmpty()) ? "en" : language;
    }

    public static JSONObject context(Config config) throws Exception {
        return context(config, null);
    }

    public static JSONObject context(Config config, String str) throws Exception {
        return new JSONObject().put("context", new JSONObject().put("client", new JSONObject().put("clientName", "WEB").put("clientVersion", YT2009_CLIENT_VERSION).put("hl", hl(config)).put("gl", popularRegion(str, config)).put("visitorData", config.getString("visitor_data", YT2009_VISITOR_DATA)).put("osName", "Windows").put("osVersion", "10.0").put("platform", "DESKTOP").put("clientFormFactor", "UNKNOWN_FORM_FACTOR").put("browserName", "Firefox").put("browserVersion", "102.0").put("originalUrl", "https://www.youtube.com/").put("userAgent", configuredUserAgent(config))));
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession iHTTPSession, String[] strArr, Config config, Context context) throws Exception {
        if ("search".equals(this.mode)) {
            String str = (String) iHTTPSession.getParms().get("q");
            if (str == null || str.trim().isEmpty()) {
                return text(NanoHTTPD.Response.Status.BAD_REQUEST, "Missing 'q' parameter");
            }
            String trim = str.trim();
            String str2 = (String) iHTTPSession.getParms().get("max-results");
            int parseLimit = parseLimit(str2 == null ? (String) iHTTPSession.getParms().get("limit") : str2);
            int parseStartIndex = parseStartIndex((String) iHTTPSession.getParms().get("start-index"));
            File cacheFile = HttpClient.cacheFile(context.getCacheDir(), "search", "v7_" + requestHost(iHTTPSession) + "_" + trim + "_" + parseStartIndex + "_" + parseLimit);
            if (HttpClient.isFresh(cacheFile, SEARCH_MAX_AGE_MS)) {
                return atom(HttpClient.readFile(cacheFile));
            }
            boolean[] zArr = {false};
            String searchFeed = searchFeed(trim, parseStartIndex, parseLimit, iHTTPSession, config, context, zArr);
            HttpClient.writeFeedCache(cacheFile, searchFeed, zArr[0], SEARCH_MAX_AGE_MS);
            return atom(searchFeed);
        }
        if ("suggestions".equals(this.mode)) {
            String str3 = (String) iHTTPSession.getParms().get("q");
            if (str3 == null || str3.trim().isEmpty()) {
                return text(NanoHTTPD.Response.Status.BAD_REQUEST, "Missing 'q' parameter");
            }
            return xml(suggestions(str3.trim(), config), "application/xml; charset=utf-8");
        }
        String str4 = strArr.length <= 0 ? "" : strArr[0];
        return !"related".equals(this.mode) ? !"comments".equals(this.mode) ? text(NanoHTTPD.Response.Status.NOT_FOUND, "not found") : atom(commentsFeed(str4, iHTTPSession, config, context)) : atom(relatedFeed(str4, iHTTPSession, config, context));
    }

    public static String fetchPopularFeed(String str, Config config, String str2, Context context) throws Exception {
        return fetchPopularFeed(str, "", config, str2, context);
    }

    public static String fetchPopularFeed(String str, String str2, Config config, String str3, Context context) throws Exception {
        return fetchPopularFeed(str, str2, 20, config, str3, context);
    }

    public static String fetchPopularFeed(String str, String str2, int i, Config config, String str3, Context context) throws Exception {
        String popularRegion = popularRegion(str, config);
        boolean z = (str2 == null || str2.isEmpty()) ? false : true;
        List popularVideos = popularVideos(popularRegion, str2, i, config);
        if (popularVideos.isEmpty()) {
            throw new IOException("YouTube returned no popular videos");
        }
        enrichVideos(popularVideos, config, context);
        return buildFeed(popularVideos, "YouTube Most Popular " + (!z ? "Videos" : str2) + " in " + popularRegion, str3 + "/feeds/api/standardfeeds/" + popularRegion + "/most_popular" + (!z ? "" : "?category=" + URLEncoder.encode(str2, "UTF-8")), str3);
    }

    public static String popularRegion(String str, Config config) {
        String trim = config.getString("gl", "").trim();
        if (trim.matches("[A-Za-z]{2}")) {
            return trim.toUpperCase(Locale.US);
        }
        if (str != null && str.matches("[A-Za-z]{2}")) {
            return str.toUpperCase(Locale.US);
        }
        String country = Locale.getDefault().getCountry();
        if (country != null && country.matches("[A-Za-z]{2}")) {
            return country.toUpperCase(Locale.US);
        }
        return "US";
    }

    public static List popularVideos(String str, String str2, int i, final Config config) throws Exception {
        final String popularRegion = popularRegion(str, config);
        boolean z = (str2 == null || str2.isEmpty()) ? false : true;
        boolean z2 = z && str2.toLowerCase(Locale.US).contains("music");
        ArrayList arrayList = new ArrayList();
        if ("Live".equals(str2)) {
            JSONObject put = context(config).put("query", "live").put("params", LIVE_NOW);
            put.getJSONObject("context").getJSONObject("client").put("gl", popularRegion);
            ArrayList<Video> arrayList2 = new ArrayList();
            collectVideoObjects(post("search", put, config), arrayList2, i);
            for (Video video : arrayList2) {
                if (isValidVideoId(video.id) && !containsVideo(arrayList, video.id)) {
                    arrayList.add(video);
                }
            }
            return arrayList;
        }
        if (z2) {
            arrayList.addAll(chartVideos(popularRegion, "Top 100 Music Videos", i, config));
        }
        final int i2 = (i / 5) + 1;
        Future submit = !z ? ENRICH_POOL.submit(new Callable() {
            @Override
            public List call() {
                return InnertubeEndpoint.chartVideos(popularRegion, "Trending 20", i2, config);
            }
        }) : null;
        if (arrayList.size() < i) {
            ArrayList<Video> arrayList3 = new ArrayList();
            collectPopular(!z ? "" : str2, !z ? POPULAR_THIS_WEEK : POPULAR_THIS_MONTH, popularRegion, i, config, arrayList3);
            if (arrayList3.size() < i && !z) {
                collectPopular("", POPULAR_THIS_MONTH, popularRegion, i, config, arrayList3);
            }
            if (z) {
                for (Video video2 : arrayList3) {
                    if (!containsVideo(arrayList, video2.id)) {
                        arrayList.add(video2);
                    }
                }
            } else {
                List awaitVideos = awaitVideos(submit, "Trending 20 chart");
                int i3 = 0;
                for (Video video3 : arrayList3) {
                    if (arrayList.size() % 5 == 4) {
                        while (i3 < awaitVideos.size() && containsVideo(arrayList, ((Video) awaitVideos.get(i3)).id)) {
                            i3++;
                        }
                        if (i3 < awaitVideos.size()) {
                            int i4 = i3;
                            i3++;
                            arrayList.add((Video) awaitVideos.get(i4));
                        }
                    }
                    if (!containsVideo(arrayList, video3.id)) {
                        arrayList.add(video3);
                    }
                }
                while (i3 < awaitVideos.size() && arrayList.size() < i) {
                    if (!containsVideo(arrayList, ((Video) awaitVideos.get(i3)).id)) {
                        arrayList.add((Video) awaitVideos.get(i3));
                    }
                    i3++;
                }
            }
        }
        if (arrayList.size() > i) {
            arrayList = new ArrayList(arrayList.subList(0, i));
        }
        if (z) {
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                ((Video) it.next()).category = str2;
            }
        }
        return arrayList;
    }

    private static List awaitVideos(Future future, String str) {
        if (future == null) {
            return new ArrayList();
        }
        try {
            return (List) future.get(15L, TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", str + " unavailable: " + e);
            return new ArrayList();
        }
    }

    public static List chartVideos(String str, String str2, int i, Config config) {
        ArrayList arrayList = new ArrayList();
        try {
            String musicChartPlaylist = musicChartPlaylist(str, str2, config);
            if (!musicChartPlaylist.isEmpty()) {
                for (Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) PlaylistEndpoint.fetchPlaylist(musicChartPlaylist, i, config).videos) {
                    if (isPopularCandidate(video, str)) {
                        arrayList.add(video);
                    }
                }
            }
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", str2 + " chart unavailable: " + e);
        }
        return arrayList;
    }

    public static synchronized List recentShorts(Config config) {
        synchronized (InnertubeEndpoint.class) {
            if (!recentShorts.isEmpty() && System.currentTimeMillis() - recentShortsAt < SEARCH_MAX_AGE_MS) {
                return recentShorts;
            }
            ArrayList arrayList = new ArrayList();
            for (String str : new String[]{"EgYIAxABGAE=", "EgYIBBABGAE="}) {
                try {
                    JSONObject post = post("search", context(config).put("query", "#shorts").put("params", str), config);
                    for (int i = 0; i < 4; i++) {
                        ArrayList<Video> arrayList2 = new ArrayList();
                        collectVideoObjects(post, arrayList2, Integer.MAX_VALUE);
                        for (Video video : arrayList2) {
                            int durationSecondsPublic = !video.duration.isEmpty() ? durationSecondsPublic(video.duration) : 0;
                            if (durationSecondsPublic > 0 && durationSecondsPublic <= 60 && !containsVideo(arrayList, video.id)) {
                                arrayList.add(video);
                            }
                        }
                        String findContinuation = PlaylistEndpoint.findContinuation(post);
                        if (findContinuation.isEmpty() || arrayList.size() >= 80) {
                            break;
                        }
                        post = post("search", context(config).put("continuation", findContinuation), config);
                    }
                } catch (Exception e) {
                    Log.w("InnertubeEndpoint", "Recent Shorts unavailable: " + e);
                }
            }
            if (!arrayList.isEmpty()) {
                recentShorts = arrayList;
                recentShortsAt = System.currentTimeMillis();
            }
            return recentShorts;
        }
    }

    private static void collectPopular(String str, String str2, String str3, int i, Config config, List list) throws Exception {
        JSONObject put = context(config).put("query", str).put("params", str2);
        put.getJSONObject("context").getJSONObject("client").put("gl", str3);
        JSONObject post = post("search", put, config);
        for (int i2 = 0; i2 < 3; i2++) {
            ArrayList<Video> arrayList = new ArrayList();
            collectVideoObjects(post, arrayList, Integer.MAX_VALUE);
            for (Video video : arrayList) {
                if (isPopularCandidate(video, str3) && !containsVideo(list, video.id)) {
                    list.add(video);
                }
            }
            String findContinuation = PlaylistEndpoint.findContinuation(post);
            if (list.size() < i && !findContinuation.isEmpty()) {
                JSONObject put2 = context(config).put("continuation", findContinuation);
                put2.getJSONObject("context").getJSONObject("client").put("gl", str3);
                post = post("search", put2, config);
            } else {
                return;
            }
        }
    }

    private static boolean isPopularCandidate(Video video, String str) {
        return isPopularCandidate(video) && fitsRegion(str, video.title);
    }

    private static Map regionScripts() {
        HashMap hashMap = new HashMap();
        for (String str : "SA AE EG MA DZ IQ JO KW LB LY OM QA SY TN YE BH PS SD".split(" ")) {
            hashMap.put(str, "arabic");
        }
        for (String str2 : "RU UA BY BG RS MK KZ KG MN".split(" ")) {
            hashMap.put(str2, "cyrillic");
        }
        for (String str3 : "JP CN TW HK MO KR SG".split(" ")) {
            hashMap.put(str3, "cjk");
        }
        for (String str4 : "IN PK BD LK NP".split(" ")) {
            hashMap.put(str4, "indic");
        }
        hashMap.put("TH", "thai");
        hashMap.put("IL", "hebrew");
        hashMap.put("GR", "greek");
        hashMap.put("CY", "greek");
        return hashMap;
    }

    static boolean fitsRegion(String str, String str2) {
        if (str2 == null || str2.isEmpty()) {
            return true;
        }
        String str3 = str != null ? (String) REGION_SCRIPTS.get(str.toUpperCase(Locale.US)) : "latin";
        if (str3 == null) {
            str3 = "latin";
        }
        int i = 0;
        int i2 = 0;
        for (int i3 = 0; i3 < str2.length(); i3++) {
            char charAt = str2.charAt(i3);
            if (Character.isLetter(charAt)) {
                i++;
                String scriptOf = scriptOf(charAt);
                if (!scriptOf.equals(str3) && !scriptOf.equals("latin")) {
                    i2++;
                }
            }
        }
        return i < 4 || (i2 * 100) / i < FOREIGN_LETTERS_PERCENT;
    }

    private static String scriptOf(char c) {
        return (c >= 1536 && c <= 1791) ? "arabic" : (c >= 1872 && c <= 1919) ? "arabic" : (c >= 64336 && c <= 65023) ? "arabic" : (c >= 65136 && c <= 65279) ? "arabic" : (c >= 1424 && c <= 1535) ? "hebrew" : (c >= 2304 && c <= 3583) ? "indic" : (c >= 3584 && c <= 3711) ? "thai" : (c >= 1024 && c <= 1327) ? "cyrillic" : (c >= 880 && c <= 1023) ? "greek" : (c >= 12352 && c <= 12543) ? "cjk" : (c >= 13312 && c <= 40959) ? "cjk" : (c >= 44032 && c <= 55215) ? "cjk" : "latin";
    }

    private static boolean isPopularCandidate(Video video) {
        if (!isValidVideoId(video.id) || video.duration.isEmpty()) {
            return false;
        }
        String lowerCase = video.views.toLowerCase(Locale.US);
        if (lowerCase.contains("watching") || lowerCase.contains("waiting")) {
            return false;
        }
        int durationSecondsPublic = durationSecondsPublic(video.duration);
        return durationSecondsPublic == 0 || durationSecondsPublic > 60;
    }

    private static String musicChartPlaylist(String str, String str2, Config config) throws Exception {
        String[] strArr = (String[]) MUSIC_CHARTS.get(str + "|" + str2);
        if (strArr != null && System.currentTimeMillis() - Long.parseLong(strArr[1]) < TimeUnit.DAYS.toMillis(1L)) {
            return strArr[0];
        }
        JSONObject put = new JSONObject().put("context", new JSONObject().put("client", new JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20260720.01.00").put("hl", hl(config)).put("gl", str))).put("browseId", "FEmusic_charts").put("formData", new JSONObject().put("selectedValues", new JSONArray().put(str)));
        HashMap hashMap = new HashMap();
        hashMap.put("Origin", "https://music.youtube.com");
        hashMap.put("X-YouTube-Client-Name", "67");
        hashMap.put("X-YouTube-Client-Version", "1.20260720.01.00");
        JSONObject jSONObject = new JSONObject(HttpClient.postJson("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false", put.toString(), DEFAULT_WEB_USER_AGENT, hashMap, 5000, 8000));
        String l = Long.toString(System.currentTimeMillis());
        for (String str3 : new String[]{"Top 100 Music Videos", "Trending 20"}) {
            MUSIC_CHARTS.put(str + "|" + str3, new String[]{findChartPlaylist(jSONObject, str3), l});
        }
        return ((String[]) MUSIC_CHARTS.get(str + "|" + str2))[0];
    }

    private static String findChartPlaylist(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findChartPlaylist = findChartPlaylist(jSONArray.opt(i), str);
                    if (!findChartPlaylist.isEmpty()) {
                        return findChartPlaylist;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        JSONObject optJSONObject = jSONObject.optJSONObject("musicTwoRowItemRenderer");
        if (optJSONObject != null && runs(optJSONObject.optJSONObject("title")).startsWith(str)) {
            String findFirst = findFirst(optJSONObject.optJSONObject("navigationEndpoint"), "browseId");
            if (findFirst.startsWith("VL")) {
                return findFirst.substring(2);
            }
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String findChartPlaylist2 = findChartPlaylist(jSONObject.opt(keys.next()), str);
            if (!findChartPlaylist2.isEmpty()) {
                return findChartPlaylist2;
            }
            i2++;
        }
        return "";
    }

    static String fetchLiveEventsFeed(int i, Config config, String str) throws Exception {
        return buildFeed(completeFeedVideos(collectVideos(post("search", context(config).put("query", "live").put("params", LIVE_NOW), config), i)), "Live now", str + "/feeds/api/charts/live/events/live_now", str);
    }

    public static final class SearchPlaylist {
        String id = "";
        String title = "";
        String author = "";
        String authorId = "";
        String count = "";
        String firstVideoId = "";
        String thumbnail = "";

        SearchPlaylist() {
        }
    }

    public static final class SearchChannel {
        String id = "";
        String name = "";
        String handle = "";
        String subscribers = "";
        String avatar = "";

        SearchChannel() {
        }
    }

    public static final class LoadedSearch {
        final List channels;
        String continuation;
        long estimatedResults;
        long loadedAt;
        final List playlists;
        final List videos;

        private LoadedSearch() {
            this.videos = new ArrayList();
            this.playlists = new ArrayList();
            this.channels = new ArrayList();
            this.continuation = "";
        }
    }

    private String searchFeed(String str, int i, int i2, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context, boolean[] zArr) throws Exception {
        SearchPage searchPage = searchPage(str, i, i2, config, context);
        List list = searchPage.videos;
        int size = list.size();
        zArr[0] = enrichVideos(list, config, context);
        String str2 = "http://" + requestHost(iHTTPSession);
        String str3 = str2 + "/feeds/api/videos?q=" + URLEncoder.encode(str, "UTF-8");
        return buildFeed(list, "Search results: " + str, str3, str2, i, !searchPage.hasMore ? "" : str3 + "&start-index=" + (i + size) + "&max-results=" + i2, "", (int) searchPage.total, false);
    }

    public static final class SearchPage {
        boolean hasMore;
        long total;
        List videos;
        List channels = new ArrayList();
        List playlists = new ArrayList();

        SearchPage() {
        }
    }

    public static SearchPage searchPage(String str, int i, int i2, Config config, Context context) throws Exception {
        LoadedSearch loadedSearch;
        int min;
        int min2;
        ArrayList arrayList;
        boolean z;
        int size;
        int i3 = (i + i2) - 1;
        synchronized (SEARCHES) {
            loadedSearch = (LoadedSearch) SEARCHES.get(str);
            if (loadedSearch == null || loadedSearch.loadedAt != 0
                    && System.currentTimeMillis() - loadedSearch.loadedAt > SEARCH_MAX_AGE_MS) {
                loadedSearch = new LoadedSearch();
                SEARCHES.put(str, loadedSearch);
            }
        }
        synchronized (loadedSearch) {
            loadSearchPages(str, loadedSearch, i3, config);
        }
        if (!loadedSearch.continuation.isEmpty()) {
            PREFETCH.execute(new SearchPrefetch(str, loadedSearch, i3, i2, config, context));
        }
        synchronized (loadedSearch) {
            min = Math.min(i - 1, loadedSearch.videos.size());
            min2 = Math.min(i2, loadedSearch.videos.size() - min);
            arrayList = new ArrayList(min2);
            for (int i4 = min; i4 < min + min2; i4++) {
                arrayList.add(((Video) loadedSearch.videos.get(i4)).copy());
            }
            z = !loadedSearch.continuation.isEmpty();
            size = loadedSearch.videos.size();
        }
        SearchPage searchPage = new SearchPage();
        searchPage.videos = arrayList;
        if (i <= 1) {
            synchronized (loadedSearch) {
                searchPage.channels = new ArrayList(loadedSearch.channels);
                searchPage.playlists = new ArrayList(loadedSearch.playlists);
            }
        }
        searchPage.hasMore = min2 > 0 && (z || size > min + min2);
        searchPage.total = z ? Math.max(size + (!z ? 0 : i2), Math.min(loadedSearch.estimatedResults, 1000L)) : size;
        return searchPage;
    }

    public static void loadSearchPages(String str, LoadedSearch loadedSearch, int i, Config config) throws Exception {
        if (loadedSearch.loadedAt == 0) {
            JSONObject post = post("search", context(config).put("query", str), config);
            loadedSearch.estimatedResults = parseLong(post.optString("estimatedResults", ""));
            addSearchPage(post, loadedSearch);
            loadedSearch.loadedAt = System.currentTimeMillis();
        }
        for (int i2 = 0; i2 < 10 && loadedSearch.videos.size() < i && !loadedSearch.continuation.isEmpty(); i2++) {
            JSONObject post2 = post("search", context(config).put("continuation", loadedSearch.continuation), config);
            int size = loadedSearch.videos.size();
            addSearchPage(post2, loadedSearch);
            if (loadedSearch.videos.size() == size) {
                loadedSearch.continuation = "";
            }
        }
    }

    public static final class SearchPrefetch implements Runnable {
        private final Config config;
        private final Context context;
        private final int limit;
        private final LoadedSearch loaded;
        private final String query;
        private final int shownEnd;

        SearchPrefetch(String str, LoadedSearch loadedSearch, int i, int i2, Config config, Context context) {
            this.query = str;
            this.loaded = loadedSearch;
            this.shownEnd = i;
            this.limit = i2;
            this.config = config;
            this.context = context;
        }

        @Override
        public void run() {
            ArrayList<Video> arrayList = new ArrayList();
            synchronized (this.loaded) {
                try {
                    InnertubeEndpoint.loadSearchPages(this.query, this.loaded, this.shownEnd + this.limit, this.config);
                } catch (Exception e) {
                    Log.w("InnertubeEndpoint", "Search prefetch failed: " + e);
                }
                for (int i = this.shownEnd; i < this.loaded.videos.size() && i < this.shownEnd + this.limit; i++) {
                    arrayList.add(((Video) this.loaded.videos.get(i)).copy());
                }
            }
            for (Video video : arrayList) {
                if (InnertubeEndpoint.isValidVideoId(video.id)) {
                    InnertubeEndpoint.ENRICH_POOL.submit(new MetadataTask(video, this.config, this.context));
                    if (this.config.getYouTubeApiKey().isEmpty()) {
                        InnertubeEndpoint.ENRICH_POOL.submit(new LikesTask(video, this.context, this.config.getBool("ryd_enabled", false)));
                    }
                }
            }
        }
    }

    private static void addSearchPage(JSONObject jSONObject, LoadedSearch loadedSearch) {
        ArrayList arrayList = new ArrayList(loadedSearch.videos);
        collectVideoObjects(jSONObject, arrayList, Integer.MAX_VALUE);
        for (int size = loadedSearch.videos.size(); size < arrayList.size(); size++) {
            loadedSearch.videos.add((Video) arrayList.get(size));
        }
        if (loadedSearch.loadedAt == 0) {
            collectSearchCards(jSONObject, loadedSearch);
        }
        loadedSearch.continuation = PlaylistEndpoint.findContinuation(jSONObject);
    }

    private static void collectSearchCards(Object obj, LoadedSearch loadedSearch) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    collectSearchCards(jSONArray.opt(i), loadedSearch);
                }
                return;
            }
            return;
        }
        JSONObject jSONObject = (JSONObject) obj;
        Iterator<String> keys = jSONObject.keys();
        if (keys != null) {
            while (keys.hasNext()) {
                String next = keys.next();
                Object opt = jSONObject.opt(next);
                if (opt instanceof JSONObject) {
                    JSONObject jSONObject2 = (JSONObject) opt;
                    if ("channelRenderer".equals(next) || "gridChannelRenderer".equals(next)) {
                        addSearchChannel(jSONObject2, loadedSearch);
                        continue;
                    } else if ("playlistRenderer".equals(next) || "gridPlaylistRenderer".equals(next) || "radioRenderer".equals(next)) {
                        addSearchPlaylist(parsePlaylistRenderer(jSONObject2), loadedSearch);
                        continue;
                    } else if ("lockupViewModel".equals(next) && "LOCKUP_CONTENT_TYPE_PLAYLIST".equals(jSONObject2.optString("contentType", ""))) {
                        addSearchPlaylist(parseLockupPlaylist(jSONObject2), loadedSearch);
                        continue;
                    }
                }
                collectSearchCards(opt, loadedSearch);
            }
        }
    }

    private static void addSearchChannel(JSONObject jSONObject, LoadedSearch loadedSearch) {
        SearchChannel searchChannel = new SearchChannel();
        searchChannel.id = jSONObject.optString("channelId", "");
        if (searchChannel.id.isEmpty()) {
            searchChannel.id = findFirst(jSONObject, "browseId");
        }
        if (searchChannel.id.matches("UC[A-Za-z0-9_-]{22}")) {
            Iterator it = loadedSearch.channels.iterator();
            while (it.hasNext()) {
                if (((SearchChannel) it.next()).id.equals(searchChannel.id)) {
                    return;
                }
            }
            searchChannel.name = text(jSONObject.optJSONObject("title"));
            if (searchChannel.name.isEmpty()) {
                searchChannel.name = runs(jSONObject.optJSONObject("title"));
            }
            for (String str : new String[]{"subscriberCountText", "videoCountText", "shortBylineText"}) {
                String trim = text(jSONObject.optJSONObject(str)).trim();
                if (trim.isEmpty()) {
                    trim = runs(jSONObject.optJSONObject(str)).trim();
                }
                if (!trim.isEmpty()) {
                    if (trim.startsWith("@")) {
                        if (searchChannel.handle.isEmpty()) {
                            searchChannel.handle = trim;
                        }
                    } else if (trim.toLowerCase(Locale.US).contains("subscriber") && searchChannel.subscribers.isEmpty()) {
                        searchChannel.subscribers = trim;
                    }
                }
            }
            searchChannel.avatar = absoluteUrl(thumbnail(jSONObject));
            if (searchChannel.name.isEmpty()) {
                return;
            }
            loadedSearch.channels.add(searchChannel);
        }
    }

    private static void addSearchPlaylist(SearchPlaylist searchPlaylist, LoadedSearch loadedSearch) {
        if (searchPlaylist == null || searchPlaylist.id.isEmpty() || searchPlaylist.title.isEmpty() || searchPlaylist.id.startsWith("RD")) {
            return;
        }
        Iterator it = loadedSearch.playlists.iterator();
        while (it.hasNext()) {
            if (((SearchPlaylist) it.next()).id.equals(searchPlaylist.id)) {
                return;
            }
        }
        loadedSearch.playlists.add(searchPlaylist);
    }

    private static SearchPlaylist parsePlaylistRenderer(JSONObject jSONObject) {
        SearchPlaylist searchPlaylist = new SearchPlaylist();
        searchPlaylist.id = jSONObject.optString("playlistId", "");
        searchPlaylist.title = text(jSONObject.optJSONObject("title"));
        if (searchPlaylist.title.isEmpty()) {
            searchPlaylist.title = runs(jSONObject.optJSONObject("title"));
        }
        searchPlaylist.author = runs(jSONObject.optJSONObject("shortBylineText"));
        if (searchPlaylist.author.isEmpty()) {
            searchPlaylist.author = runs(jSONObject.optJSONObject("longBylineText"));
        }
        searchPlaylist.authorId = findFirst(jSONObject.optJSONObject("shortBylineText"), "browseId");
        searchPlaylist.count = numericCount(text(jSONObject.optJSONObject("videoCountText")));
        if (searchPlaylist.count.isEmpty()) {
            searchPlaylist.count = jSONObject.optString("videoCount", "");
        }
        searchPlaylist.thumbnail = absoluteUrl(thumbnail(jSONObject));
        searchPlaylist.firstVideoId = findFirst(jSONObject.opt("navigationEndpoint"), "videoId");
        return searchPlaylist;
    }

    private static SearchPlaylist parseLockupPlaylist(JSONObject jSONObject) {
        JSONObject optJSONObject;
        SearchPlaylist searchPlaylist = new SearchPlaylist();
        searchPlaylist.id = jSONObject.optString("contentId", "");
        JSONObject optJSONObject2 = jSONObject.optJSONObject("metadata");
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("lockupMetadataViewModel") : null;
        JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("title") : null;
        searchPlaylist.title = optJSONObject4 != null ? optJSONObject4.optString("content", "") : "";
        JSONObject optJSONObject5 = optJSONObject3 != null ? optJSONObject3.optJSONObject("metadata") : null;
        JSONObject optJSONObject6 = optJSONObject5 != null ? optJSONObject5.optJSONObject("contentMetadataViewModel") : null;
        JSONArray optJSONArray = optJSONObject6 != null ? optJSONObject6.optJSONArray("metadataRows") : null;
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject7 = optJSONArray.optJSONObject(i);
                JSONArray optJSONArray2 = optJSONObject7 != null ? optJSONObject7.optJSONArray("metadataParts") : null;
                if (optJSONArray2 != null) {
                    for (int i2 = 0; i2 < optJSONArray2.length(); i2++) {
                        JSONObject optJSONObject8 = optJSONArray2.optJSONObject(i2);
                        JSONObject optJSONObject9 = optJSONObject8 != null ? optJSONObject8.optJSONObject("text") : null;
                        if (optJSONObject9 != null) {
                            String optString = optJSONObject9.optString("content", "");
                            if (!optString.isEmpty()) {
                                String findFirst = findFirst(optJSONObject9.opt("commandRuns"), "browseId");
                                if (searchPlaylist.author.isEmpty() && findFirst.startsWith("UC")) {
                                    searchPlaylist.author = optString;
                                    searchPlaylist.authorId = findFirst;
                                } else if (searchPlaylist.author.isEmpty() && !optString.equalsIgnoreCase("Playlist") && !optString.equalsIgnoreCase("Mix")) {
                                    searchPlaylist.author = optString;
                                }
                            }
                        }
                    }
                }
            }
        }
        searchPlaylist.firstVideoId = findFirst(jSONObject.opt("rendererContext"), "videoId");
        if (searchPlaylist.firstVideoId.isEmpty()) {
            searchPlaylist.firstVideoId = findFirst(jSONObject, "videoId");
        }
        JSONObject optJSONObject10 = jSONObject.optJSONObject("contentImage");
        JSONObject optJSONObject11 = optJSONObject10 != null ? optJSONObject10.optJSONObject("collectionThumbnailViewModel") : null;
        JSONObject optJSONObject12 = optJSONObject11 != null ? optJSONObject11.optJSONObject("primaryThumbnail") : null;
        JSONObject optJSONObject13 = optJSONObject12 != null ? optJSONObject12.optJSONObject("thumbnailViewModel") : null;
        if (optJSONObject13 == null && optJSONObject10 != null) {
            optJSONObject13 = optJSONObject10.optJSONObject("thumbnailViewModel");
        }
        JSONObject optJSONObject14 = optJSONObject13 != null ? optJSONObject13.optJSONObject("image") : null;
        JSONArray optJSONArray3 = optJSONObject14 != null ? optJSONObject14.optJSONArray("sources") : null;
        if (optJSONArray3 != null && optJSONArray3.length() > 0 && (optJSONObject = optJSONArray3.optJSONObject(optJSONArray3.length() - 1)) != null) {
            searchPlaylist.thumbnail = absoluteUrl(optJSONObject.optString("url", ""));
        }
        searchPlaylist.count = lockupBadgeCount(optJSONObject13);
        return searchPlaylist;
    }

    private static String lockupBadgeCount(JSONObject jSONObject) {
        JSONArray optJSONArray = jSONObject != null ? jSONObject.optJSONArray("overlays") : null;
        if (optJSONArray == null) {
            return "";
        }
        for (int i = 0; i < optJSONArray.length(); i++) {
            JSONObject optJSONObject = optJSONArray.optJSONObject(i);
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("thumbnailOverlayBadgeViewModel") : null;
            JSONArray optJSONArray2 = optJSONObject2 != null ? optJSONObject2.optJSONArray("thumbnailBadges") : null;
            if (optJSONArray2 != null) {
                for (int i2 = 0; i2 < optJSONArray2.length(); i2++) {
                    JSONObject optJSONObject3 = optJSONArray2.optJSONObject(i2);
                    JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("thumbnailBadgeViewModel") : null;
                    String optString = optJSONObject4 != null ? optJSONObject4.optString("text", "") : "";
                    if (optString.toLowerCase(Locale.US).contains("video")) {
                        String numericCount = numericCount(optString);
                        if (!numericCount.isEmpty() && !"0".equals(numericCount)) {
                            return numericCount;
                        }
                    }
                }
            }
        }
        return "";
    }

    private static long parseLong(String str) {
        try {
            return Long.parseLong(str.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static int parseStartIndex(String str) {
        try {
            int parseInt = Integer.parseInt(str.trim());
            if (parseInt >= 1) {
                return Math.min(parseInt, 1000);
            }
            return 1;
        } catch (Exception e) {
            return 1;
        }
    }

    private String relatedFeed(String str, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context) throws Exception {
        JSONObject put = context(config).put("videoId", str).put("autonavState", "STATE_OFF").put("captionsRequested", false).put("contentCheckOk", true).put("playbackContext", new JSONObject().put("vis", 0).put("lactMilliseconds", "1")).put("racyCheckOk", true);
        put.getJSONObject("context").getJSONObject("client").put("clientScreen", "WATCH").put("originalUrl", "https://www.youtube.com/watch?v=" + str);
        List<Video> collectVideos = collectVideos(post("next", put, config), 50);
        ArrayList arrayList = new ArrayList();
        for (Video video : collectVideos) {
            if (!str.equals(video.id)) {
                arrayList.add(video);
            }
        }
        if (arrayList.size() > 12) {
            arrayList = new ArrayList(arrayList.subList(0, 12));
        }
        enrichVideos(arrayList, config, context);
        String str2 = "http://" + requestHost(iHTTPSession);
        return buildFeed(arrayList, "Related videos", str2 + "/feeds/api/videos/" + str + "/related", str2);
    }

    public static WatchPage watchPage(String str, int i, Config config, Context context) throws Exception {
        WatchPage watchPage = new WatchPage();
        watchPage.video.id = str;
        Future submit = ENRICH_POOL.submit(new MetadataTask(watchPage.video, config, context));
        Future submit2 = !config.getYouTubeApiKey().isEmpty() ? null : ENRICH_POOL.submit(new LikesTask(watchPage.video, context, config.getBool("ryd_enabled", false)));
        JSONObject post = post("next", watchNextPayload(str, config), config);
        JSONObject firstObject = firstObject(post, "videoPrimaryInfoRenderer");
        if (firstObject != null) {
            watchPage.video.title = runs(firstObject.optJSONObject("title"));
            JSONObject optJSONObject = firstObject.optJSONObject("viewCount");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("videoViewCountRenderer") : null;
            if (optJSONObject2 != null) {
                String runs = runs(optJSONObject2.optJSONObject("viewCount"));
                if (!runs.isEmpty()) {
                    watchPage.video.views = numericCount(runs);
                }
            }
            watchPage.dateText = runs(firstObject.optJSONObject("dateText"));
        }
        if (YouTubeAuth.signedIn()) {
            watchPage.likeStatus = findFirst(post, "likeStatus");
        }
        JSONObject firstObject2 = firstObject(post, "commentsEntryPointHeaderRenderer");
        if (firstObject2 != null) {
            watchPage.commentCount = runs(firstObject2.optJSONObject("commentCount"));
        }
        JSONObject firstObject3 = firstObject(post, "videoOwnerRenderer");
        if (firstObject3 != null) {
            watchPage.video.channel = runs(firstObject3.optJSONObject("title"));
            watchPage.video.channelId = findFirst(firstObject3.optJSONObject("navigationEndpoint"), "browseId");
            watchPage.ownerAvatar = absoluteUrl(thumbnail(firstObject3));
            watchPage.subscribers = runs(firstObject3.optJSONObject("subscriberCountText"));
        }
        JSONObject firstObject4 = firstObject(post, "secondaryResults");
        for (Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) collectVideos(firstObject4 == null ? post : firstObject4, i + 1)) {
            if (!str.equals(video.id) && watchPage.related.size() < i) {
                watchPage.related.add(video);
            }
        }
        rememberRelated(str, firstObject4, watchPage.related);
        try {
            ((Runnable) submit.get(4L, TimeUnit.SECONDS)).run();
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", "Watch metadata unavailable for " + str + ": " + e);
        }
        if (submit2 != null) {
            try {
                ((Runnable) submit2.get(2L, TimeUnit.SECONDS)).run();
            } catch (Exception e2) {
                Log.w("InnertubeEndpoint", "Likes unavailable for " + str + ": " + e2);
            }
        }
        if (watchPage.video.thumbnail.isEmpty()) {
            watchPage.video.thumbnail = "https://i.ytimg.com/vi/" + str + "/hqdefault.jpg";
        }
        return watchPage;
    }

    private static JSONObject watchNextPayload(String str, Config config) throws Exception {
        JSONObject put = context(config).put("videoId", str).put("autonavState", "STATE_OFF").put("captionsRequested", false).put("contentCheckOk", true).put("racyCheckOk", true);
        put.getJSONObject("context").getJSONObject("client").put("clientScreen", "WATCH").put("originalUrl", "https://www.youtube.com/watch?v=" + str);
        return put;
    }

    public static final class LoadedRelated {
        String continuation;
        long loadedAt;
        final List videos;

        private LoadedRelated() {
            this.videos = new ArrayList();
            this.continuation = "";
        }
    }

    public static final class RelatedPage {
        boolean hasMore;
        List videos = new ArrayList();

        RelatedPage() {
        }
    }

    private static LoadedRelated relatedEntry(String str) {
        LoadedRelated loadedRelated;
        synchronized (RELATED) {
            LoadedRelated loadedRelated2 = (LoadedRelated) RELATED.get(str);
            if (loadedRelated2 == null || System.currentTimeMillis() - loadedRelated2.loadedAt > 900000) {
                loadedRelated2 = new LoadedRelated();
                RELATED.put(str, loadedRelated2);
            }
            loadedRelated = loadedRelated2;
        }
        return loadedRelated;
    }

    private static void rememberRelated(String str, JSONObject jSONObject, List list) {
        if (jSONObject != null) {
            rememberRelatedChips(str, jSONObject);
            LoadedRelated relatedEntry = relatedEntry(str);
            synchronized (relatedEntry) {
                if (relatedEntry.loadedAt == 0) {
                    Iterator it = list.iterator();
                    while (it.hasNext()) {
                        relatedEntry.videos.add(((Video) it.next()).copy());
                    }
                    relatedEntry.continuation = PlaylistEndpoint.findContinuation(jSONObject);
                    relatedEntry.loadedAt = System.currentTimeMillis();
                }
            }
        }
    }

    public static RelatedPage relatedPage(String str, int i, int i2, Config config) throws Exception {
        LoadedRelated relatedEntry = relatedEntry(str);
        RelatedPage relatedPage = new RelatedPage();
        synchronized (relatedEntry) {
            if (relatedEntry.loadedAt == 0) {
                JSONObject post = post("next", watchNextPayload(str, config), config);
                JSONObject firstObject = firstObject(post, "secondaryResults");
                JSONObject jSONObject = firstObject == null ? post : firstObject;
                rememberRelatedChips(str, jSONObject);
                for (Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) collectVideos(jSONObject, i2 + i + 1)) {
                    if (!str.equals(video.id)) {
                        relatedEntry.videos.add(video);
                    }
                }
                relatedEntry.continuation = PlaylistEndpoint.findContinuation(jSONObject);
                relatedEntry.loadedAt = System.currentTimeMillis();
            }
            for (int i3 = 0; i3 < 5 && relatedEntry.videos.size() < i + i2 && !relatedEntry.continuation.isEmpty(); i3++) {
                JSONObject post2 = post("next", context(config).put("continuation", relatedEntry.continuation), config);
                int size = relatedEntry.videos.size();
                for (Video video2 : (Iterable<InnertubeEndpoint.Video>) (Iterable) collectVideos(post2, i + i2 + 1)) {
                    if (!str.equals(video2.id) && !containsVideo(relatedEntry.videos, video2.id)) {
                        relatedEntry.videos.add(video2);
                    }
                }
                relatedEntry.continuation = PlaylistEndpoint.findContinuation(post2);
                if (relatedEntry.videos.size() == size) {
                    relatedEntry.continuation = "";
                }
            }
            int min = Math.min(i, relatedEntry.videos.size());
            int min2 = Math.min(i2, relatedEntry.videos.size() - min);
            for (int i4 = min; i4 < min + min2; i4++) {
                relatedPage.videos.add(((Video) relatedEntry.videos.get(i4)).copy());
            }
            relatedPage.hasMore = min2 > 0
                    && (!relatedEntry.continuation.isEmpty() || relatedEntry.videos.size() > min + min2);
        }
        return relatedPage;
    }

    private static JSONObject firstObject(Object obj, String str) {
        ArrayList arrayList = new ArrayList(1);
        collectObjects(obj, str, arrayList, 1);
        if (arrayList.isEmpty()) {
            return null;
        }
        return (JSONObject) arrayList.get(0);
    }

    public static String absoluteUrl(String str) {
        return str != null ? !str.startsWith("//") ? str : "https:" + str : "";
    }

    public static final class Comment {
        boolean renderMedia;
        String id = "";
        String author = "";
        String authorId = "";
        String avatar = "";
        String text = "";
        String published = "";
        String likeCount = "";
        String replyCount = "";
        String likeAction = "";
        String unlikeAction = "";
        String dislikeAction = "";
        String undislikeAction = "";
        String voteStatus = "";
        String likeCountLiked = "";
        final List imageSources = new ArrayList();
        String imageFormatHint = "";
        String imageFileName = "";

        Comment() {
        }
    }

    public static final class CommentImageSource {
        int height;
        String url = "";
        int width;

        CommentImageSource() {
        }
    }

    private static void attachToolbars(JSONObject jSONObject, List list) {
        String str;
        try {
            HashMap hashMap = new HashMap();
            JSONObject optJSONObject = jSONObject.optJSONObject("frameworkUpdates");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("entityBatchUpdate") : null;
            JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("mutations") : null;
            for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
                JSONObject optJSONObject3 = optJSONArray.optJSONObject(i);
                JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("payload") : null;
                if (optJSONObject4 != null) {
                    hashMap.put(optJSONObject3.optString("entityKey", ""), optJSONObject4);
                }
            }
            if (hashMap.isEmpty()) {
                return;
            }
            ArrayList<JSONObject> arrayList = new ArrayList();
            collectObjects(jSONObject, "commentViewModel", arrayList, 5000);
            HashMap hashMap2 = new HashMap();
            for (JSONObject jSONObject2 : arrayList) {
                JSONObject optJSONObject5 = jSONObject2.optJSONObject("commentViewModel");
                if (optJSONObject5 == null) {
                    optJSONObject5 = jSONObject2;
                }
                String optString = optJSONObject5.optString("commentId", "");
                if (!optString.isEmpty()) {
                    hashMap2.put(optString, optJSONObject5);
                }
            }
            Iterator it = list.iterator();
            while (it.hasNext()) {
                JSONObject jSONObject3 = (JSONObject) it.next();
                JSONObject jSONObject4 = (JSONObject) hashMap2.get(jSONObject3.optString("commentId", ""));
                if (jSONObject4 != null) {
                    JSONObject jSONObject5 = (JSONObject) hashMap.get(jSONObject4.optString("toolbarSurfaceKey", ""));
                    JSONObject optJSONObject6 = jSONObject5 != null ? jSONObject5.optJSONObject("engagementToolbarSurfaceEntityPayload") : null;
                    if (optJSONObject6 != null) {
                        jSONObject3.put("likeAction", commandAction(optJSONObject6, "likeCommand"));
                        jSONObject3.put("unlikeAction", commandAction(optJSONObject6, "unlikeCommand"));
                        jSONObject3.put("dislikeAction", commandAction(optJSONObject6, "dislikeCommand"));
                        jSONObject3.put("undislikeAction", commandAction(optJSONObject6, "undislikeCommand"));
                    }
                    JSONObject jSONObject6 = (JSONObject) hashMap.get(jSONObject4.optString("toolbarStateKey", ""));
                    JSONObject optJSONObject7 = jSONObject6 != null ? jSONObject6.optJSONObject("engagementToolbarStateEntityPayload") : null;
                    if (optJSONObject7 != null) {
                        String optString2 = optJSONObject7.optString("likeState", "");
                        if (optString2.endsWith("_LIKED")) {
                            str = "LIKE";
                        } else {
                            str = !optString2.endsWith("_DISLIKED") ? "INDIFFERENT" : "DISLIKE";
                        }
                        jSONObject3.put("voteStatus", str);
                    }
                    JSONObject jSONObject7 = (JSONObject) hashMap.get(jSONObject4.optString("commentSurfaceKey", ""));
                    JSONObject optJSONObject8 = jSONObject7 != null ? jSONObject7.optJSONObject("commentSurfaceEntityPayload") : null;
                    JSONObject optJSONObject9 = optJSONObject8 != null ? optJSONObject8.optJSONObject("imageAttachmentViewModel") : null;
                    JSONObject optJSONObject10 = optJSONObject9 != null ? optJSONObject9.optJSONObject("commentImageAttachmentViewModel") : null;
                    if (optJSONObject10 == null && optJSONObject9 != null && optJSONObject9.optJSONObject("image") != null) {
                        optJSONObject10 = optJSONObject9;
                    }
                    if (optJSONObject10 != null) {
                        jSONObject3.put("imageAttachment", optJSONObject10);
                    }
                }
            }
        } catch (JSONException e) {
        }
    }

    private static String commandAction(JSONObject jSONObject, String str) {
        JSONObject optJSONObject = jSONObject.optJSONObject(str);
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("innertubeCommand") : null;
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("performCommentActionEndpoint") : null;
        return optJSONObject3 != null ? optJSONObject3.optString("action", "") : "";
    }

    private static List loadCommentThreads(String str, int i, Config config) throws Exception {
        int i2 = i > 0 ? i : 20;
        ArrayList arrayList = new ArrayList();
        JSONObject commentRequestContext = commentRequestContext(config, str);
        JSONObject post = post("next", new JSONObject().put("context", commentRequestContext.getJSONObject("context")).put("continuation", initialCommentsContinuation(str, false)), config);
        collectCommentEntities(post, arrayList, i2);
        if (arrayList.isEmpty()) {
            collectObjects(post, "commentThreadRenderer", arrayList, i2);
        }
        if (arrayList.isEmpty()) {
            collectObjects(post, "commentViewModel", arrayList, i2);
        }
        String findCommentsContinuation = findCommentsContinuation(post);
        for (int i3 = 0; !findCommentsContinuation.isEmpty() && arrayList.size() < i2 && i3 < 2; i3++) {
            JSONObject post2 = post("next", new JSONObject().put("context", commentRequestContext.getJSONObject("context")).put("continuation", findCommentsContinuation), config);
            int size = arrayList.size();
            collectCommentEntities(post2, arrayList, i2);
            if (arrayList.isEmpty()) {
                collectObjects(post2, "commentThreadRenderer", arrayList, i2);
            }
            if (arrayList.isEmpty()) {
                collectObjects(post2, "commentViewModel", arrayList, i2);
            }
            String findCommentsContinuation2 = findCommentsContinuation(post2);
            if (arrayList.size() == size || findCommentsContinuation.equals(findCommentsContinuation2)) {
                break;
            }
            findCommentsContinuation = findCommentsContinuation2;
        }
        return arrayList;
    }

    private static void parseCommentImage(Comment comment, JSONObject jSONObject) {
        JSONObject optJSONObject;
        String str;
        if (jSONObject == null || (optJSONObject = jSONObject.optJSONObject("image")) == null) {
            return;
        }
        comment.imageFormatHint = optJSONObject.optString("imageFormatHint", jSONObject.optString("imageFormatHint", ""));
        JSONArray optJSONArray = optJSONObject.optJSONArray("sources");
        for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
            JSONObject optJSONObject2 = optJSONArray.optJSONObject(i);
            if (optJSONObject2 != null) {
                String absoluteUrl = absoluteUrl(optJSONObject2.optString("url", ""));
                if (!absoluteUrl.isEmpty()) {
                    CommentImageSource commentImageSource = new CommentImageSource();
                    commentImageSource.url = absoluteUrl;
                    commentImageSource.width = optJSONObject2.optInt("width", jSONObject.optInt("width", 0));
                    commentImageSource.height = optJSONObject2.optInt("height", jSONObject.optInt("height", 0));
                    comment.imageSources.add(commentImageSource);
                }
            }
        }
        String optString = jSONObject.optString("fileName", "");
        if (optString.isEmpty()) {
            optString = jSONObject.optString("filename", "");
        }
        if (optString.isEmpty()) {
            optString = jSONObject.optString("originalFileName", "");
        }
        if (optString.isEmpty() && !comment.imageSources.isEmpty()) {
            String str2 = ((CommentImageSource) comment.imageSources.get(0)).url;
            int indexOf = str2.indexOf(63);
            String substring = indexOf >= 0 ? str2.substring(0, indexOf) : str2;
            int lastIndexOf = substring.lastIndexOf(47);
            String substring2 = lastIndexOf >= 0 ? substring.substring(lastIndexOf + 1) : substring;
            if (substring2.matches("(?i).+\\.(gif|png|jpe?g|webp|avif)$")) {
                optString = substring2;
            }
        }
        if (optString.isEmpty()) {
            String lowerCase = comment.imageFormatHint.toLowerCase(Locale.US);
            if (lowerCase.contains("gif")) {
                str = "gif";
            } else if (lowerCase.contains("webp")) {
                str = "webp";
            } else if (lowerCase.contains("png")) {
                str = "png";
            } else {
                str = (lowerCase.contains("jpeg") || lowerCase.contains("jpg")) ? "jpg" : "png";
            }
            optString = "image." + str;
        }
        comment.imageFileName = optString;
    }

    private static Comment parseComment(JSONObject jSONObject) {
        Comment comment = new Comment();
        JSONObject optJSONObject = jSONObject.optJSONObject("comment");
        if (optJSONObject == null && jSONObject.has("commentId")) {
            optJSONObject = jSONObject;
        }
        if (optJSONObject == null) {
            optJSONObject = jSONObject.optJSONObject("commentViewModel");
        }
        if (optJSONObject == null) {
            return comment;
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("commentRenderer");
        if (optJSONObject2 != null) {
            optJSONObject = optJSONObject2;
        }
        JSONObject optJSONObject3 = optJSONObject.optJSONObject("commentViewModel");
        if (optJSONObject3 != null) {
            optJSONObject = optJSONObject3;
        }
        JSONObject optJSONObject4 = optJSONObject.optJSONObject("properties");
        String optString = optJSONObject.optString("commentId", "");
        if (optString.isEmpty() && optJSONObject4 != null) {
            optString = optJSONObject4.optString("commentId", "");
        }
        JSONObject optJSONObject5 = optJSONObject.optJSONObject("authorText");
        if (optJSONObject5 == null) {
            optJSONObject5 = optJSONObject.optJSONObject("authorName");
        }
        JSONObject optJSONObject6 = optJSONObject.optJSONObject("author");
        String runs = runs(optJSONObject5);
        if (runs.isEmpty() && optJSONObject6 != null) {
            runs = optJSONObject6.optString("displayName", "");
        }
        JSONObject optJSONObject7 = optJSONObject.optJSONObject("contentText");
        if (optJSONObject7 == null) {
            optJSONObject7 = optJSONObject.optJSONObject("content");
        }
        String runs2 = runs(optJSONObject7);
        if (runs2.isEmpty() && optJSONObject4 != null) {
            JSONObject optJSONObject8 = optJSONObject4.optJSONObject("content");
            runs2 = optJSONObject8 != null ? optJSONObject8.optString("content", "") : "";
        }
        JSONObject optJSONObject9 = optJSONObject.optJSONObject("publishedTimeText");
        if (optJSONObject9 == null) {
            optJSONObject9 = optJSONObject.optJSONObject("publishedTime");
        }
        JSONObject optJSONObject10 = optJSONObject.optJSONObject("authorEndpoint");
        JSONObject optJSONObject11 = optJSONObject10 != null ? optJSONObject10.optJSONObject("browseEndpoint") : null;
        String optString2 = optJSONObject11 != null ? optJSONObject11.optString("browseId", "") : "";
        if (optString2.isEmpty() && optJSONObject6 != null) {
            optString2 = optJSONObject6.optString("channelId", "");
        }
        String optString3 = optJSONObject.optString("publishedAt", "");
        if (optString3.isEmpty()) {
            optString3 = runs(optJSONObject9);
        }
        String atomDate = toAtomDate(optString3);
        if (optString.isEmpty()) {
            optString = optString2;
        }
        comment.id = optString;
        comment.author = runs;
        comment.authorId = optString2;
        comment.text = runs2;
        comment.published = atomDate;
        comment.avatar = absoluteUrl(thumbnail(optJSONObject));
        if (comment.avatar.isEmpty() && optJSONObject6 != null) {
            String optString4 = optJSONObject6.optString("avatarThumbnailUrl", "");
            comment.avatar = !optString4.isEmpty() ? absoluteUrl(optString4) : absoluteUrl(thumbnail(optJSONObject6));
        }
        if (comment.avatar.isEmpty()) {
            comment.avatar = absoluteUrl(thumbnailUrl(optJSONObject.optJSONObject("authorThumbnail")));
        }
        comment.likeCount = optJSONObject.optString("likeCount", "");
        if (comment.likeCount.isEmpty()) {
            comment.likeCount = runs(optJSONObject.optJSONObject("voteCount"));
        }
        comment.likeAction = optJSONObject.optString("likeAction", "");
        comment.unlikeAction = optJSONObject.optString("unlikeAction", "");
        comment.dislikeAction = optJSONObject.optString("dislikeAction", "");
        comment.undislikeAction = optJSONObject.optString("undislikeAction", "");
        comment.voteStatus = optJSONObject.optString("voteStatus", "");
        comment.likeCountLiked = optJSONObject.optString("likeCountLiked", "");
        comment.replyCount = optJSONObject.optString("replyCount", "");
        if (comment.replyCount.isEmpty()) {
            JSONObject optJSONObject12 = jSONObject.optJSONObject("replies");
            JSONObject optJSONObject13 = optJSONObject12 != null ? optJSONObject12.optJSONObject("commentRepliesRenderer") : null;
            if (optJSONObject13 != null) {
                comment.replyCount = runs(optJSONObject13.optJSONObject("moreText"));
            }
        }
        JSONObject optJSONObject14 = jSONObject.optJSONObject("imageAttachment");
        if (optJSONObject14 == null) {
            optJSONObject14 = optJSONObject.optJSONObject("imageAttachmentViewModel");
        }
        if (optJSONObject14 == null) {
            optJSONObject14 = optJSONObject.optJSONObject("imageAttachment");
        }
        if (optJSONObject14 != null && optJSONObject14.optJSONObject("commentImageAttachmentViewModel") != null) {
            optJSONObject14 = optJSONObject14.optJSONObject("commentImageAttachmentViewModel");
        }
        parseCommentImage(comment, optJSONObject14);
        return comment;
    }

    public static final class LoadedComments {
        final List comments;
        String continuation;
        volatile String count;
        long loadedAt;
        volatile String message;
        boolean started;

        private LoadedComments() {
            this.comments = new ArrayList();
            this.continuation = "";
            this.count = "";
            this.message = "";
        }
    }

    public static String checkCommentsOff(String str, Config config) {
        String str2 = (String) COMMENTS_OFF.get(str);
        if (str2 != null) {
            return str2;
        }
        String str3 = "";
        try {
            JSONObject post = post("next", watchNextPayload(str, config), config);
            ArrayList arrayList = new ArrayList(4);
            collectObjects(post, "itemSectionRenderer", arrayList, 8);
            Iterator it = arrayList.iterator();
            while (true) {
                if (!it.hasNext()) {
                    break;
                }
                JSONObject jSONObject = (JSONObject) it.next();
                if ("comment-item-section".equals(jSONObject.optString("sectionIdentifier", ""))) {
                    ArrayList arrayList2 = new ArrayList(1);
                    collectObjects(jSONObject, "messageRenderer", arrayList2, 1);
                    if (!arrayList2.isEmpty()) {
                        str3 = runs(((JSONObject) arrayList2.get(0)).optJSONObject("text"));
                        JSONArray optJSONArray = ((JSONObject) arrayList2.get(0)).optJSONObject("text") != null ? ((JSONObject) arrayList2.get(0)).optJSONObject("text").optJSONArray("runs") : null;
                        for (int i = 0; optJSONArray != null && i < optJSONArray.length(); i++) {
                            JSONObject optJSONObject = optJSONArray.optJSONObject(i).optJSONObject("navigationEndpoint");
                            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("urlEndpoint") : null;
                            if (optJSONObject2 != null && !optJSONObject2.optString("url", "").isEmpty()) {
                                COMMENTS_OFF_URL.put(str, optJSONObject2.optString("url"));
                                break;
                            }
                        }
                    }
                    break;
                }
            }
            COMMENTS_OFF.put(str, str3);
        } catch (Exception e) {
            Log.i("YoutubeLocalProxy", "Comments check of " + str + " failed: " + e);
        }
        return str3;
    }

    public static String commentsOffUrl(String str) {
        String str2 = (String) COMMENTS_OFF_URL.get(str);
        return (str2 == null || str2.isEmpty()) ? "https://support.google.com/youtube/answer/9706180" : str2;
    }

    public static String commentsMessage(String str) {
        String str2 = (String) COMMENTS_OFF.get(str);
        if (str2 != null && !str2.isEmpty()) {
            return str2;
        }
        LoadedComments commentsEntry = commentsEntry(str, false);
        return (commentsEntry.comments.isEmpty() && commentsEntry.count.isEmpty()) ? commentsEntry.message : "";
    }

    public static String commentsCount(String str) {
        return commentsEntry(str, false).count;
    }

    private static String commentsCountFromResponse(JSONObject jSONObject) {
        String[] strArr = {"commentsCount", "countText", "commentsCountText"};
        for (String str : new String[]{"commentsHeaderRenderer", "commentsEntryPointHeaderRenderer", "engagementPanelTitleHeaderRenderer"}) {
            ArrayList<JSONObject> arrayList = new ArrayList(2);
            collectObjects(jSONObject, str, arrayList, 8);
            for (JSONObject jSONObject2 : arrayList) {
                for (String str2 : strArr) {
                    JSONObject optJSONObject = jSONObject2.optJSONObject(str2);
                    String runs = runs(optJSONObject);
                    if (runs.isEmpty() && optJSONObject != null) {
                        runs = runs(optJSONObject.optJSONObject("text"));
                    }
                    if (runs.isEmpty()) {
                        runs = jSONObject2.optString(str2, "").trim();
                    }
                    if (!runs.isEmpty()) {
                        return runs;
                    }
                }
            }
        }
        for (String str3 : strArr) {
            ArrayList arrayList2 = new ArrayList(1);
            collectObjects(jSONObject, str3, arrayList2, 1);
            if (!arrayList2.isEmpty()) {
                String trim = runs((JSONObject) arrayList2.get(0)).trim();
                if (!trim.isEmpty()) {
                    return trim;
                }
            }
        }
        return "";
    }

    private static LoadedComments commentsEntry(String str, boolean z) {
        LoadedComments loadedComments;
        synchronized (COMMENTS) {
            String str2 = str + (!z ? "" : "_n") + (!YouTubeAuth.signedIn() ? "" : "_a");
            LoadedComments loadedComments2 = (LoadedComments) COMMENTS.get(str2);
            if (loadedComments2 == null || System.currentTimeMillis() - loadedComments2.loadedAt > 900000) {
                loadedComments2 = new LoadedComments();
                COMMENTS.put(str2, loadedComments2);
            }
            loadedComments = loadedComments2;
        }
        return loadedComments;
    }

    public static void invalidateComments(String str) {
        if (str == null || str.isEmpty()) {
            return;
        }
        synchronized (COMMENTS) {
            Iterator it = COMMENTS.entrySet().iterator();
            while (it.hasNext()) {
                String str2 = (String) ((Map.Entry) it.next()).getKey();
                if (str2.equals(str) || str2.startsWith(str + "_")) {
                    it.remove();
                }
            }
        }
        COMMENTS_OFF.remove(str);
        synchronized (CREATE_PARAMS) {
            CREATE_PARAMS.remove(str);
        }
    }

    public static String deleteCommentAction(String str, String str2, String str3) {
        if (!YouTubeAuth.signedIn() || str == null || !isValidVideoId(str) || str2 == null || str2.isEmpty() || str2.startsWith("local-") || str2.equals(str3) || str2.startsWith("UC") || str3 == null || str3.isEmpty() || !str3.equals(YouTubeAuth.ownChannel())) {
            return "";
        }
        try {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            writeProtoVarintField(byteArrayOutputStream, 1, 6L);
            writeProtoVarintField(byteArrayOutputStream, 2, 2L);
            writeProtoString(byteArrayOutputStream, 3, str2);
            writeProtoString(byteArrayOutputStream, 5, str);
            String encodeToString = Base64.encodeToString(byteArrayOutputStream.toByteArray(), 2);
            synchronized (DELETE_COMMENT_ACTIONS) {
                DELETE_COMMENT_ACTIONS.put(encodeToString, new DeleteCommentTarget(str, str2, str3));
            }
            return encodeToString;
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", "could not build own-comment delete action: " + e);
            return "";
        }
    }

    public static boolean isDeleteCommentAction(String str) {
        boolean containsKey;
        synchronized (DELETE_COMMENT_ACTIONS) {
            containsKey = DELETE_COMMENT_ACTIONS.containsKey(str);
        }
        return containsKey;
    }

    public static String deleteVideoForAction(String str) {
        synchronized (DELETE_COMMENT_ACTIONS) {
            DeleteCommentTarget deleteCommentTarget = (DeleteCommentTarget) DELETE_COMMENT_ACTIONS.get(str);
            if (deleteCommentTarget == null) {
                return null;
            }
            if (YouTubeAuth.signedIn() && deleteCommentTarget.authorId.equals(YouTubeAuth.ownChannel())) {
                return deleteCommentTarget.videoId;
            }
            return "";
        }
    }

    public static String completeDeleteAction(String str) {
        synchronized (DELETE_COMMENT_ACTIONS) {
            DeleteCommentTarget deleteCommentTarget = (DeleteCommentTarget) DELETE_COMMENT_ACTIONS.remove(str);
            if (deleteCommentTarget != null && YouTubeAuth.signedIn() && deleteCommentTarget.authorId.equals(YouTubeAuth.ownChannel())) {
                synchronized (SEEN_COMMENTS) {
                    SEEN_COMMENTS.remove(deleteCommentTarget.commentId);
                }
                return deleteCommentTarget.videoId;
            }
            return "";
        }
    }

    public static List comments(String str, int i, Config config) throws Exception {
        return comments(str, i, config, false);
    }

    public static List comments(String str, int i, Config config, boolean z) throws Exception {
        ArrayList arrayList;
        LoadedComments commentsEntry = commentsEntry(str, z);
        synchronized (commentsEntry) {
            JSONObject jSONObject = commentRequestContext(config, str).getJSONObject("context");
            HashSet hashSet = new HashSet();
            while (true) {
                if (commentsEntry.comments.size() >= i) {
                    break;
                }
                if (commentsEntry.started && commentsEntry.continuation.isEmpty()) {
                    break;
                }
                String initialCommentsContinuation = !commentsEntry.started ? initialCommentsContinuation(str, z) : commentsEntry.continuation;
                if (!hashSet.add(initialCommentsContinuation)) {
                    commentsEntry.continuation = "";
                    break;
                }
                JSONObject post = post("next", new JSONObject().put("context", jSONObject).put("continuation", initialCommentsContinuation), config);
                commentsEntry.started = true;
                commentsEntry.loadedAt = System.currentTimeMillis();
                captureCommentExtras(post, str);
                int size = commentsEntry.comments.size();
                if (commentsEntry.count.isEmpty()) {
                    commentsEntry.count = commentsCountFromResponse(post);
                }
                addComments(post, commentsEntry, i + 20);
                if (commentsEntry.comments.isEmpty() && commentsEntry.message.isEmpty()) {
                    ArrayList arrayList2 = new ArrayList(1);
                    collectObjects(post, "messageRenderer", arrayList2, 1);
                    if (!arrayList2.isEmpty()) {
                        commentsEntry.message = runs(((JSONObject) arrayList2.get(0)).optJSONObject("text"));
                    }
                }
                String findCommentsContinuation = findCommentsContinuation(post);
                if (!findCommentsContinuation.isEmpty() && !findCommentsContinuation.equals(initialCommentsContinuation) && !hashSet.contains(findCommentsContinuation) && commentsEntry.comments.size() != size) {
                    commentsEntry.continuation = findCommentsContinuation;
                } else {
                    commentsEntry.continuation = "";
                }
            }
            if (z) {
                Collections.sort(commentsEntry.comments, new NewestFirst());
            }
            arrayList = new ArrayList();
            boolean atLeast = AppVersion.current().atLeast(15, 33);
            for (int i2 = 0; i2 < commentsEntry.comments.size() && i2 < i; i2++) {
                Comment comment = (Comment) commentsEntry.comments.get(i2);
                comment.renderMedia = atLeast;
                arrayList.add(comment);
                if (!comment.id.isEmpty()) {
                    synchronized (SEEN_COMMENTS) {
                        SEEN_COMMENTS.put(comment.id, comment);
                    }
                }
            }
        }
        return arrayList;
    }

    public static boolean hasMoreComments(String str, int i, boolean z) {
        boolean z2;
        LoadedComments commentsEntry = commentsEntry(str, z);
        synchronized (commentsEntry) {
            z2 = commentsEntry.comments.size() > i || !commentsEntry.continuation.isEmpty();
        }
        return z2;
    }

    private static void addComments(JSONObject jSONObject, LoadedComments loadedComments, int i) throws Exception {
        ArrayList arrayList = new ArrayList();
        collectCommentEntities(jSONObject, arrayList, i);
        attachToolbars(jSONObject, arrayList);
        if (arrayList.isEmpty()) {
            collectObjects(jSONObject, "commentThreadRenderer", arrayList, i);
        }
        if (arrayList.isEmpty()) {
            collectObjects(jSONObject, "commentViewModel", arrayList, i);
        }
        Iterator it = arrayList.iterator();
        while (it.hasNext()) {
            Comment parseComment = parseComment((JSONObject) it.next());
            if (!parseComment.text.isEmpty() || !parseComment.author.isEmpty()) {
                boolean z = false;
                Iterator it2 = loadedComments.comments.iterator();
                while (true) {
                    if (!it2.hasNext()) {
                        break;
                    }
                    Comment comment = (Comment) it2.next();
                    if (!parseComment.id.isEmpty() && parseComment.id.equals(comment.id)) {
                        z = true;
                        break;
                    }
                }
                if (!z) {
                    loadedComments.comments.add(parseComment);
                }
            }
        }
    }

    private static boolean beginReplyPageHistory(String str, String str2) {
        synchronized (REPLY_PAGE_HISTORY) {
            LinkedHashSet linkedHashSet = new LinkedHashSet();
            linkedHashSet.add(str2);
            REPLY_PAGE_HISTORY.put(str, linkedHashSet);
        }
        return true;
    }

    private static boolean markReplyPageHistory(String str, String str2) {
        synchronized (REPLY_PAGE_HISTORY) {
            Set set = (Set) REPLY_PAGE_HISTORY.get(str);
            if (set == null) {
                set = new LinkedHashSet();
                REPLY_PAGE_HISTORY.put(str, set);
            }
            if (set.size() < MAX_REPLY_PAGES_PER_THREAD && !set.contains(str2)) {
                return set.add(str2);
            }
            return false;
        }
    }

    public static final class DeleteCommentTarget {
        final String authorId;
        final String commentId;
        final String videoId;

        DeleteCommentTarget(String str, String str2, String str3) {
            this.videoId = str;
            this.commentId = str2;
            this.authorId = str3;
        }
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
        String optString = jSONObject.optString(str, "");
        if (!optString.isEmpty() && (jSONObject.opt(str) instanceof String)) {
            return optString;
        }
        Iterator<String> keys = jSONObject.keys();
        while (keys != null && keys.hasNext()) {
            String findString2 = findString(jSONObject.opt(keys.next()), str);
            if (!findString2.isEmpty()) {
                return findString2;
            }
        }
        return "";
    }

    private static void captureCommentExtras(JSONObject jSONObject, String str) {
        try {
            String findString = findString(jSONObject, "createCommentParams");
            if (!findString.isEmpty()) {
                synchronized (CREATE_PARAMS) {
                    CREATE_PARAMS.put(str, findString);
                }
            }
            ArrayList<JSONObject> arrayList = new ArrayList();
            collectObjects(jSONObject, "commentThreadRenderer", arrayList, 5000);
            for (JSONObject jSONObject2 : arrayList) {
                String optString = jSONObject2.optString("commentId", "");
                JSONObject optJSONObject = jSONObject2.optJSONObject("commentViewModel");
                JSONObject optJSONObject2 = jSONObject2.optJSONObject("comment");
                if (optJSONObject == null && optJSONObject2 != null) {
                    optJSONObject = optJSONObject2.optJSONObject("commentViewModel");
                }
                if (optString.isEmpty() && optJSONObject != null) {
                    JSONObject optJSONObject3 = optJSONObject.optJSONObject("commentViewModel");
                    optString = (optJSONObject3 == null ? optJSONObject : optJSONObject3).optString("commentId", "");
                }
                if (optString.isEmpty() && optJSONObject2 != null) {
                    JSONObject optJSONObject4 = optJSONObject2 != null ? optJSONObject2.optJSONObject("commentRenderer") : null;
                    if (optJSONObject4 != null) {
                        optString = optJSONObject4.optString("commentId", "");
                    }
                    if (optString.isEmpty()) {
                        optString = optJSONObject2.optString("commentId", "");
                    }
                }
                String findString2 = findString(jSONObject2.optJSONObject("replies"), "token");
                if (findString2.isEmpty()) {
                    findString2 = findString(jSONObject2.optJSONObject("commentRepliesRenderer"), "token");
                }
                if (!optString.isEmpty() && !findString2.isEmpty()) {
                    synchronized (REPLY_TOKENS) {
                        REPLY_TOKENS.put(optString, findString2);
                    }
                }
            }
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", "comment extras: " + e);
        }
    }

    public static String createCommentParams(String str) {
        String str2;
        synchronized (CREATE_PARAMS) {
            String str3 = (String) CREATE_PARAMS.get(str);
            str2 = str3 != null ? str3 : "";
        }
        return str2;
    }

    public static final class ReplyPage {
        final List comments = new ArrayList();
        String continuation = "";

        ReplyPage() {
        }
    }

    public static ReplyPage firstRepliesPage(String str, String str2, Config config) throws Exception {
        String str3;
        synchronized (REPLY_TOKENS) {
            str3 = (String) REPLY_TOKENS.get(str2);
        }
        if ((str3 == null || str3.isEmpty()) && isValidVideoId(str)) {
            comments(str, 20, config);
            synchronized (REPLY_TOKENS) {
                str3 = (String) REPLY_TOKENS.get(str2);
            }
        }
        if (str3 == null || str3.isEmpty()) {
            return new ReplyPage();
        }
        beginReplyPageHistory(str2, str3);
        return loadRepliesPage(str, str3, config);
    }

    public static ReplyPage nextRepliesPage(String str, String str2, String str3, Config config) throws Exception {
        return (isValidVideoId(str) && str3 != null && !str3.isEmpty() && markReplyPageHistory(str2, str3)) ? loadRepliesPage(str, str3, config) : new ReplyPage();
    }

    private static ReplyPage loadRepliesPage(String str, String str2, Config config) throws Exception {
        JSONObject post = post("next", new JSONObject().put("context", commentRequestContext(config, str).getJSONObject("context")).put("continuation", str2), config);
        captureCommentExtras(post, str);
        LoadedComments loadedComments = new LoadedComments();
        addComments(post, loadedComments, 20);
        ReplyPage replyPage = new ReplyPage();
        boolean atLeast = AppVersion.current().atLeast(15, 33);
        for (Comment comment : (Iterable<Comment>) (Iterable) loadedComments.comments) {
            comment.renderMedia = atLeast;
            replyPage.comments.add(comment);
        }
        String findCommentsContinuation = findCommentsContinuation(post);
        replyPage.continuation = (findCommentsContinuation.isEmpty() || findCommentsContinuation.equals(str2) || replyPage.comments.isEmpty()) ? "" : findCommentsContinuation;
        return replyPage;
    }

    static Comment findComment(String str) {
        Comment comment;
        synchronized (SEEN_COMMENTS) {
            comment = (Comment) SEEN_COMMENTS.get(str);
        }
        return comment;
    }

    public static Comment findComment(String str, String str2, Config config) throws Exception {
        Comment findComment = findComment(str2);
        if (findComment != null || !isValidVideoId(str)) {
            return findComment;
        }
        int i = 0;
        while (i < 2) {
            for (int i2 = 1; i2 <= 5; i2++) {
                comments(str, i2 * 20, config, i == 1);
                Comment findComment2 = findComment(str2);
                if (findComment2 != null) {
                    return findComment2;
                }
                if (!hasMoreComments(str, i2 * 20, i == 1)) {
                    break;
                }
            }
            try {
                i++;
            } catch (Exception e) {
                Log.w("InnertubeEndpoint", "replies parent not reloaded: " + e);
                return null;
            }
        }
        return null;
    }

    public static void createComment(String str, String str2, Config config, Context context) {
        try {
            addPostedComment(str, str2, request("comment/create_comment", context(config).put("createCommentParams", str).put("commentText", str2), config), context);
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", "posted comment not added to the list: " + e);
        }
    }

    private static void addPostedComment(String str, String str2, JSONObject jSONObject, Context context) {
        String str3 = "";
        synchronized (CREATE_PARAMS) {
            Iterator it = CREATE_PARAMS.entrySet().iterator();
            while (true) {
                if (!it.hasNext()) {
                    break;
                }
                Map.Entry entry = (Map.Entry) it.next();
                if (str.equals(entry.getValue())) {
                    str3 = (String) entry.getKey();
                    break;
                }
            }
        }
        if (str3.isEmpty()) {
            return;
        }
        Comment comment = null;
        try {
            LoadedComments loadedComments = new LoadedComments();
            if (jSONObject != null) {
                addComments(jSONObject, loadedComments, 5);
            }
            if (!loadedComments.comments.isEmpty()) {
                comment = (Comment) loadedComments.comments.get(0);
            }
        } catch (Exception e) {
        }
        if (comment != null && (comment.id.isEmpty() || comment.id.startsWith("local-"))) {
            comment = null;
        }
        YoutubeiEndpoint.invalidateCommentAnswers(context, str3);
        if (comment != null) {
            if (comment.published.isEmpty()) {
                comment.published = utcNow();
            }
            for (boolean z : new boolean[]{false, true}) {
                LoadedComments commentsEntry = commentsEntry(str3, z);
                synchronized (commentsEntry) {
                    commentsEntry.comments.add(comment);
                    commentsEntry.loadedAt = System.currentTimeMillis();
                    commentsEntry.started = false;
                    commentsEntry.continuation = "";
                }
            }
        }
    }

    public static String createReplyParams(String str, String str2) {
        if (str == null || str.isEmpty() || str2 == null || str2.isEmpty()) {
            return "";
        }
        ProtoWriter protoWriter = new ProtoWriter();
        protoWriter.writeInt32(1, 0);
        ProtoWriter protoWriter2 = new ProtoWriter();
        protoWriter2.writeString(2, str);
        protoWriter2.writeString(4, str2);
        protoWriter2.writeBytes(5, protoWriter.toByteArray());
        protoWriter2.writeInt32(6, 7);
        String replace = Base64.encodeToString(protoWriter2.toByteArray(), 2).replace("=", "%3D");
        synchronized (REPLY_PARAM_VIDEOS) {
            REPLY_PARAM_VIDEOS.put(replace, str);
        }
        return replace;
    }

    public static void createReply(String str, String str2, Config config, Context context) throws Exception {
        String str3;
        request("comment/create_comment_reply", context(config).put("createReplyParams", str).put("commentText", str2), config);
        synchronized (REPLY_PARAM_VIDEOS) {
            str3 = (String) REPLY_PARAM_VIDEOS.remove(str);
        }
        if (str3 != null && !str3.isEmpty()) {
            YoutubeiEndpoint.invalidateCommentAnswers(context, str3);
        }
    }

    private String commentsFeed(String str, NanoHTTPD.IHTTPSession iHTTPSession, Config config, Context context) throws Exception {
        List loadCommentThreads = loadCommentThreads(str, 20, config);
        String str2 = "http://" + requestHost(iHTTPSession);
        StringBuilder append = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>").append("<feed xmlns='http://www.w3.org/2005/Atom'").append(" xmlns:yt='http://gdata.youtube.com/schemas/2007'").append(" xmlns:gd='http://schemas.google.com/g/2005'").append(" xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'>").append("<id>").append(XmlUtil.escape(str2 + "/feeds/api/videos/" + str)).append("/comments</id>").append("<updated>").append(utcNow()).append("</updated>").append("<title type='text'>Comments on Video</title>").append("<openSearch:totalResults>").append(loadCommentThreads.size()).append("</openSearch:totalResults>").append("<openSearch:startIndex>1</openSearch:startIndex>").append("<openSearch:itemsPerPage>25</openSearch:itemsPerPage>");
        Iterator it = loadCommentThreads.iterator();
        while (it.hasNext()) {
            Comment parseComment = parseComment((JSONObject) it.next());
            if (!parseComment.text.isEmpty() || !parseComment.author.isEmpty()) {
                String str3 = parseComment.id;
                String str4 = parseComment.text;
                String str5 = parseComment.authorId;
                String str6 = parseComment.published;
                String str7 = !parseComment.author.startsWith("@") ? "@" + parseComment.author : parseComment.author;
                append.append("<entry><id>tag:youtube.com,2008:comment:").append(XmlUtil.escape(str)).append(":").append(XmlUtil.escape(str3)).append("</id>").append("<published>").append(XmlUtil.escape(str6)).append("</published>").append("<updated>").append(XmlUtil.escape(str6)).append("</updated>").append("<title type='text'>Comment by ").append(XmlUtil.escape(str7)).append("</title>").append("<content type='text'>").append(XmlUtil.escape(str4)).append("</content>").append("<author><name>").append(XmlUtil.escape(str7)).append("</name>").append("<uri>").append(XmlUtil.escape(str2)).append("/feeds/api/users/").append(XmlUtil.escape(str5)).append("</uri></author>").append("<yt:videoid>").append(XmlUtil.escape(str)).append("</yt:videoid></entry>");
            }
        }
        return append.append("</feed>").toString();
    }

    public static final class NewestFirst implements Comparator<Comment> {
        private NewestFirst() {
        }

        @Override
        public int compare(Comment comment, Comment comment2) {
            if (comment.published.isEmpty()) {
                return !comment2.published.isEmpty() ? 1 : 0;
            }
            if (comment2.published.isEmpty()) {
                return -1;
            }
            return comment2.published.compareTo(comment.published);
        }
    }

    public static String utcNow() {
        return ((SimpleDateFormat) ATOM_DATE.get()).format(new Date());
    }

    private String suggestions(String str, Config config) throws Exception {
        List collectVideos = collectVideos(post("search", context(config).put("query", str), config), 8);
        StringBuilder sb = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?><toplevel><CompleteSuggestion>");
        Iterator it = collectVideos.iterator();
        while (it.hasNext()) {
            sb.append("<suggestion data='").append(XmlUtil.escape(((Video) it.next()).title)).append("'/>");
        }
        return sb.append("</CompleteSuggestion></toplevel>").toString();
    }

    private static JSONObject post(String str, JSONObject jSONObject, Config config) throws Exception {
        return post(str, jSONObject, config, null, 10000, 15000);
    }

    private static JSONObject post(String str, JSONObject jSONObject, Config config, String str2) throws Exception {
        return post(str, jSONObject, config, str2, 10000, 15000);
    }

    private static JSONObject post(String str, JSONObject jSONObject, Config config, String str2, int i, int i2) throws Exception {
        return post(str, jSONObject, config, str2, i, i2, null);
    }

    private static JSONObject post(String str, JSONObject jSONObject, Config config, String str2, Map map) throws Exception {
        return post(str, jSONObject, config, str2, 10000, 15000, map);
    }

    private static JSONObject post(String str, JSONObject jSONObject, Config config, String str2, int i, int i2, Map map) throws Exception {
        String str3;
        JSONObject optJSONObject = jSONObject.optJSONObject("context");
        JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("client") : null;
        String optString = optJSONObject2 != null ? optJSONObject2.optString("clientName", "") : "";
        String optString2 = optJSONObject2 != null ? optJSONObject2.optString("clientVersion", "") : "";
        if (optString2.isEmpty() && optJSONObject2 != null) {
            optString2 = YT2009_CLIENT_VERSION;
            optJSONObject2.put("clientVersion", optString2);
        }
        StringBuilder append = new StringBuilder(!"MWEB".equals(optString) ? YOUTUBEI : "https://m.youtube.com/youtubei/v1/").append(str).append("?alt=json&prettyPrint=false");
        String innertubeApiKey = config.getInnertubeApiKey();
        if (!innertubeApiKey.isEmpty()) {
            append.append("&key=").append(URLEncoder.encode(innertubeApiKey, "UTF-8"));
        }
        HashMap hashMap = new HashMap();
        hashMap.put("X-Goog-Api-Format-Version", "1");
        String clientId = clientId(optString);
        if (!clientId.isEmpty()) {
            hashMap.put("X-YouTube-Client-Name", clientId);
        }
        if (!optString2.isEmpty()) {
            hashMap.put("X-YouTube-Client-Version", optString2);
        }
        hashMap.put("Accept-Language", (optJSONObject2 != null ? optJSONObject2.optString("hl", "en") : "en") + ",en;q=0.9");
        hashMap.put("X-YouTube-Bootstrap-Logged-In", "false");
        String optString3 = optJSONObject2 != null ? optJSONObject2.optString("visitorData", "") : "";
        if (!optString3.isEmpty()) {
            hashMap.put("X-Goog-EOM-Visitor-Id", optString3);
        }
        String str4 = !"MWEB".equals(optString) ? "https://www.youtube.com/" : "https://m.youtube.com/";
        hashMap.put("Referer", optJSONObject2 != null ? optJSONObject2.optString("originalUrl", str4) : str4);
        hashMap.put("Accept", "*/*");
        if (YouTubeAuth.signedIn() && ("WEB".equals(optString) || "MWEB".equals(optString))) {
            YouTubeAuth.sign(hashMap, !"MWEB".equals(optString) ? "https://www.youtube.com" : "https://m.youtube.com");
            hashMap.put("X-YouTube-Bootstrap-Logged-In", "true");
        }
        if (map != null) {
            hashMap.putAll(map);
        }
        if (str2 == null || str2.trim().isEmpty()) {
            str2 = configuredUserAgent(config);
        }
        if ("Mozilla/5.0".equals(str2.trim())) {
            if ("ANDROID".equals(optString)) {
                str3 = "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
            } else {
                str3 = DEFAULT_WEB_USER_AGENT;
            }
            str2 = str3;
        }
        JSONObject jSONObject2 = new JSONObject(HttpClient.postJson(append.toString(), jSONObject.toString(), str2, hashMap, i, i2));
        if (jSONObject2.has("error")) {
            throw new IOException("YouTube Innertube " + str + " returned an error: " + jSONObject2.opt("error"));
        }
        return jSONObject2;
    }

    private static String configuredUserAgent(Config config) {
        String string = config.getString("user_agent", DEFAULT_WEB_USER_AGENT);
        return (string.trim().isEmpty() || "Mozilla/5.0".equals(string.trim()) || string.contains("Chrome/131.0.0.0")) ? DEFAULT_WEB_USER_AGENT : string;
    }

    private static String clientId(String str) {
        return !"WEB".equals(str) ? !"MWEB".equals(str) ? !"ANDROID".equals(str) ? "" : "3" : "2" : "1";
    }

    public static List onlyShorts(List list) {
        ArrayList arrayList = new ArrayList();
        if (list == null) {
            return arrayList;
        }
        Iterator it = list.iterator();
        while (it.hasNext()) {
            Video video = (Video) it.next();
            int durationSecondsPublic = (video.duration == null || video.duration.isEmpty()) ? 0 : durationSecondsPublic(video.duration);
            if (durationSecondsPublic > 0 && durationSecondsPublic <= 60) {
                arrayList.add(video);
            }
        }
        return arrayList;
    }

    public static List homeChips() {
        return sHomeChips;
    }

    private static void collectChips(Object obj, List list) {
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                collectChips(jSONArray.opt(i), list);
            }
            return;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject("chipCloudChipRenderer");
            if (optJSONObject != null) {
                JSONObject optJSONObject2 = optJSONObject.optJSONObject("text");
                JSONObject optJSONObject3 = optJSONObject.optJSONObject("navigationEndpoint");
                JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("continuationCommand") : null;
                if (optJSONObject2 != null && optJSONObject4 != null) {
                    String optString = optJSONObject2.optString("simpleText", "");
                    JSONArray optJSONArray = optJSONObject2.optJSONArray("runs");
                    if (optString.isEmpty() && optJSONArray != null && optJSONArray.length() > 0) {
                        optString = optJSONArray.optJSONObject(0).optString("text", "");
                    }
                    String optString2 = optJSONObject4.optString("token", "");
                    if (!optString.isEmpty() && !optString2.isEmpty()) {
                        list.add(new String[]{optString, optString2});
                        return;
                    }
                    return;
                }
                return;
            }
            Iterator<String> keys = jSONObject.keys();
            while (keys.hasNext()) {
                collectChips(jSONObject.opt(keys.next()), list);
            }
        }
    }

    private static void rememberChips(JSONObject jSONObject) {
        ArrayList arrayList = new ArrayList();
        collectChips(jSONObject, arrayList);
        Log.i("YouTubeAuth", "Home chips: " + arrayList.size());
        sHomeChips = arrayList;
    }

    public static List relatedChips(String str) {
        List list = (List) RELATED_CHIPS.get(str);
        return list != null ? list : new ArrayList();
    }

    private static void rememberRelatedChips(String str, JSONObject jSONObject) {
        ArrayList arrayList = new ArrayList();
        collectChips(jSONObject, arrayList);
        Log.i("YouTubeAuth", "Related chips of " + str + ": " + arrayList.size());
        if (arrayList.isEmpty()) {
            return;
        }
        RELATED_CHIPS.put(str, arrayList);
    }

    public static List chipFeed(String str, int i, Config config, String str2) {
        return chipFeed("browse", str, i, config, str2);
    }

    public static List chipFeed(String str, String str2, int i, Config config, String str3) {
        try {
            return completeFeedVideos(collectVideos(post(str, context(config, str3).put("continuation", str2), config), i));
        } catch (Exception e) {
            Log.w("YouTubeAuth", "Home chip unavailable: " + e);
            return new ArrayList();
        }
    }

    public static List accountFeed(String str, int i, Config config) {
        return accountFeed(str, i, config, null);
    }

    public static List accountFeed(String str, int i, Config config, String str2) {
        if (!YouTubeAuth.signedIn()) {
            return new ArrayList();
        }
        try {
            JSONObject post = post("browse", context(config, str2).put("browseId", str), config);
            if ("FEwhat_to_watch".equals(str)) {
                rememberChips(post);
                ChannelEndpoint.rememberHomePosts(post);
            }
            return completeFeedVideos(collectVideos(post, i));
        } catch (Exception e) {
            Log.w("YouTubeAuth", "feed " + str + " failed: " + e);
            return new ArrayList();
        }
    }

    static List homeRecommendations(int i, Config config) {
        return homeRecommendations(i, config, null);
    }

    public static List homeRecommendations(int i, Config config, String str) {
        try {
            JSONObject post = post("browse", context(config, str).put("browseId", "FEwhat_to_watch"), config);
            rememberChips(post);
            ChannelEndpoint.rememberHomePosts(post);
            List completeFeedVideos = completeFeedVideos(collectVideos(post, i));
            Log.i("YouTubeAuth", "Home recommendations: " + completeFeedVideos.size() + " valid video cards from FEwhat_to_watch");
            return completeFeedVideos;
        } catch (Exception e) {
            Log.w("YouTubeAuth", "Home recommendations unavailable: " + e);
            return new ArrayList();
        }
    }

    public static final class Notification {
        String id = "";
        String message = "";
        String time = "";
        String thumbnail = "";
        String avatar = "";
        String videoId = "";
        String browseId = "";
        String commentId = "";

        Notification() {
        }
    }

    public static synchronized int unseenNotificationCount(Config config) {
        synchronized (InnertubeEndpoint.class) {
            if (!YouTubeAuth.signedIn()) {
                return 0;
            }
            long currentTimeMillis = System.currentTimeMillis();
            if (currentTimeMillis - sUnseenAt < 30000) {
                return sUnseen;
            }
            try {
                sUnseen = Math.max(0, post("notification/get_unseen_count", context(config), config).optInt("unseenCount", 0));
                sUnseenAt = currentTimeMillis;
            } catch (Exception e) {
                Log.w("YouTubeAuth", "unseen count failed: " + e);
            }
            return sUnseen;
        }
    }

    public static synchronized void resetUnseenNotificationCount() {
        synchronized (InnertubeEndpoint.class) {
            sUnseenAt = 0L;
            sUnseen = 0;
        }
    }

    public static List notificationInbox(int i, Config config) {
        ArrayList arrayList = new ArrayList();
        if (!YouTubeAuth.signedIn()) {
            return arrayList;
        }
        try {
            collectNotifications(post("notification/get_notification_menu", context(config).put("notificationsMenuRequestType", "NOTIFICATIONS_MENU_REQUEST_TYPE_INBOX"), config), arrayList, i, new HashSet());
            if (arrayList.isEmpty()) {
                Log.i("YouTubeAuth", "notifications: none in the answer");
            }
        } catch (Exception e) {
            Log.w("YouTubeAuth", "notifications failed: " + e);
        }
        return arrayList;
    }

    private static String notificationText(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        String optString = jSONObject.optString("simpleText", "");
        if (!optString.isEmpty()) {
            return optString.trim();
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
        return sb.toString().trim();
    }

    private static String notificationVideoId(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("navigationEndpoint");
        if (optJSONObject == null) {
            return "";
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("watchEndpoint");
        String optString = optJSONObject2 != null ? optJSONObject2.optString("videoId", "") : "";
        if (optString.isEmpty()) {
            JSONObject optJSONObject3 = optJSONObject.optJSONObject("reelWatchEndpoint");
            optString = optJSONObject3 != null ? optJSONObject3.optString("videoId", "") : "";
        }
        if (optString.isEmpty()) {
            JSONObject optJSONObject4 = optJSONObject.optJSONObject("commandMetadata");
            JSONObject optJSONObject5 = optJSONObject4 != null ? optJSONObject4.optJSONObject("webCommandMetadata") : null;
            Matcher matcher = Pattern.compile("(?:[?&]v=|/shorts/)([A-Za-z0-9_-]{11})").matcher(optJSONObject5 != null ? optJSONObject5.optString("url", "") : "");
            if (matcher.find()) {
                optString = matcher.group(1);
            }
        }
        return !VIDEO_ID.matcher(optString).matches() ? "" : optString;
    }

    private static String notificationCommentId(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("navigationEndpoint");
        if (optJSONObject == null) {
            return "";
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("commandMetadata");
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("webCommandMetadata") : null;
        Matcher matcher = COMMENT_LINK.matcher(optJSONObject3 != null ? optJSONObject3.optString("url", "") : "");
        return !matcher.find() ? "" : matcher.group(1);
    }

    private static String notificationBrowseId(JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("navigationEndpoint");
        if (optJSONObject == null) {
            return "";
        }
        JSONObject optJSONObject2 = optJSONObject.optJSONObject("browseEndpoint");
        String optString = optJSONObject2 != null ? optJSONObject2.optString("browseId", "") : "";
        if (optString.isEmpty()) {
            JSONObject optJSONObject3 = optJSONObject.optJSONObject("commandMetadata");
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("webCommandMetadata") : null;
            Matcher matcher = Pattern.compile("/channel/(UC[A-Za-z0-9_-]{22})").matcher(optJSONObject4 != null ? optJSONObject4.optString("url", "") : "");
            if (matcher.find()) {
                optString = matcher.group(1);
            }
        }
        return optString;
    }

    private static void collectNotifications(Object obj, List list, int i, Set set) {
        if (list.size() < i) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                    collectNotifications(jSONArray.opt(i2), list, i, set);
                }
                return;
            }
            if (obj instanceof JSONObject) {
                JSONObject jSONObject = (JSONObject) obj;
                JSONObject optJSONObject = jSONObject.optJSONObject("notificationRenderer");
                if (optJSONObject != null) {
                    Notification notification = new Notification();
                    notification.id = optJSONObject.optString("notificationId", "");
                    notification.message = notificationText(optJSONObject.optJSONObject("shortMessage"));
                    notification.time = notificationText(optJSONObject.optJSONObject("sentTimeText"));
                    notification.thumbnail = lastThumbnail(optJSONObject.optJSONObject("videoThumbnail"));
                    notification.avatar = lastThumbnail(optJSONObject.optJSONObject("thumbnail"));
                    notification.videoId = notificationVideoId(optJSONObject);
                    if (notification.videoId.isEmpty()) {
                        notification.browseId = notificationBrowseId(optJSONObject);
                    }
                    notification.commentId = notificationCommentId(optJSONObject);
                    String str = !notification.id.isEmpty() ? notification.id : notification.message + "|" + notification.time;
                    if (!notification.message.isEmpty() && set.add(str)) {
                        list.add(notification);
                        return;
                    }
                    return;
                }
                Iterator<String> keys = jSONObject.keys();
                while (keys.hasNext() && list.size() < i) {
                    collectNotifications(jSONObject.opt(keys.next()), list, i, set);
                }
            }
        }
    }

    private static String lastThumbnail(JSONObject jSONObject) {
        JSONObject optJSONObject;
        JSONArray optJSONArray = jSONObject != null ? jSONObject.optJSONArray("thumbnails") : null;
        return (optJSONArray == null || optJSONArray.length() == 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? "" : optJSONObject.optString("url", "");
    }

    public static List subscribedChannels(Config config) {
        ArrayList arrayList = new ArrayList();
        if (!YouTubeAuth.signedIn()) {
            return arrayList;
        }
        List list = subscribedCache;
        if (list != null && System.currentTimeMillis() - subscribedAt < ACCOUNT_LISTS_TTL) {
            return new ArrayList(list);
        }
        try {
            collectGuideChannels(post("guide", context(config), config), arrayList, new HashSet());
            AccountActions.setSubscriptions(arrayList);
            if (!arrayList.isEmpty()) {
                subscribedCache = new ArrayList(arrayList);
                subscribedAt = System.currentTimeMillis();
            }
        } catch (Exception e) {
            Log.w("YouTubeAuth", "subscribed channels failed: " + e);
        }
        return arrayList;
    }

    public static void forgetAccountLists() {
        subscribedCache = null;
        playlistsCache = null;
        historyCache = null;
    }

    public static List watchHistory(int i, Config config) {
        ArrayList arrayList = new ArrayList();
        if (!YouTubeAuth.signedIn()) {
            return arrayList;
        }
        List list = historyCache;
        if (list != null && System.currentTimeMillis() - historyAt < ACCOUNT_LISTS_TTL) {
            return new ArrayList(list.subList(0, Math.min(i, list.size())));
        }
        try {
            for (Video video : (Iterable<InnertubeEndpoint.Video>) (Iterable) collectVideos(post("browse", context(config).put("browseId", "FEhistory"), config), 40)) {
                if (isValidVideoId(video.id) && !video.title.trim().isEmpty()) {
                    if (video.thumbnail.trim().isEmpty()) {
                        video.thumbnail = "https://i.ytimg.com/vi/" + video.id + "/hqdefault.jpg";
                    }
                    arrayList.add(video);
                }
            }
            if (!arrayList.isEmpty()) {
                historyCache = new ArrayList(arrayList);
                historyAt = System.currentTimeMillis();
            }
        } catch (Exception e) {
            Log.w("YouTubeAuth", "history failed: " + e);
        }
        return new ArrayList(arrayList.subList(0, Math.min(i, arrayList.size())));
    }

    private static void collectGuideChannels(Object obj, List list, Set set) {
        String optString;
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                collectGuideChannels(jSONArray.opt(i), list, set);
            }
            return;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject("guideEntryRenderer");
            if (optJSONObject != null) {
                if (optJSONObject.optJSONObject("navigationEndpoint") != null) {
                    optString = optJSONObject.optJSONObject("navigationEndpoint").optJSONObject("browseEndpoint") != null ? optJSONObject.optJSONObject("navigationEndpoint").optJSONObject("browseEndpoint").optString("browseId", "") : "";
                } else {
                    optString = "";
                }
                String str = optString;
                if (str.startsWith("UC") && set.add(str)) {
                    String optString2 = optJSONObject.optJSONObject("formattedTitle") == null ? "" : optJSONObject.optJSONObject("formattedTitle").optString("simpleText", "");
                    if (optString2.isEmpty()) {
                        optString2 = optJSONObject.optString("title", "");
                    }
                    String str2 = "";
                    JSONObject optJSONObject2 = optJSONObject.optJSONObject("thumbnail");
                    JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("thumbnails") : null;
                    if (optJSONArray != null && optJSONArray.length() > 0) {
                        str2 = optJSONArray.optJSONObject(optJSONArray.length() - 1).optString("url", "");
                        if (str2.startsWith("//")) {
                            str2 = "https:" + str2;
                        }
                    }
                    list.add(new String[]{str, optString2, str2});
                }
            }
            Iterator<String> keys = jSONObject.keys();
            while (keys.hasNext()) {
                collectGuideChannels(jSONObject.opt(keys.next()), list, set);
            }
        }
    }

    public static List accountPlaylists(Config config) {
        ArrayList arrayList = new ArrayList();
        if (!YouTubeAuth.signedIn()) {
            return arrayList;
        }
        List list = playlistsCache;
        if (list != null && System.currentTimeMillis() - playlistsAt < ACCOUNT_LISTS_TTL) {
            return new ArrayList(list);
        }
        try {
            JSONObject post = post("browse", context(config).put("browseId", "FEplaylist_aggregation"), config);
            ArrayList<JSONObject> arrayList2 = new ArrayList();
            collectKey(post, "lockupViewModel", arrayList2);
            for (JSONObject jSONObject : arrayList2) {
                String optString = jSONObject.optString("contentId", "");
                if (!optString.isEmpty() && "LOCKUP_CONTENT_TYPE_PLAYLIST".equals(jSONObject.optString("contentType"))) {
                    JSONObject optJSONObject = jSONObject.optJSONObject("metadata");
                    JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("lockupMetadataViewModel") : null;
                    JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("title") : null;
                    String valueOf = String.valueOf(jSONObject.optJSONObject("contentImage"));
                    Matcher matcher = LOCKUP_VIDEO_COUNT.matcher(valueOf);
                    Matcher matcher2 = LOCKUP_THUMBNAIL.matcher(valueOf);
                    String[] strArr = new String[4];
                    strArr[0] = optString;
                    strArr[1] = optJSONObject3 != null ? optJSONObject3.optString("content", optString) : optString;
                    strArr[2] = !matcher.find() ? "" : matcher.group(1).replaceAll("[^0-9]", "");
                    strArr[3] = !matcher2.find() ? "" : matcher2.group(1).replace("\\/", "/");
                    if (!optString.equals("WL") && !optString.equals("LL")) {
                        arrayList.add(strArr);
                    } else {
                        arrayList.add(!optString.equals("WL") ? Math.min(1, arrayList.size()) : 0, strArr);
                    }
                }
            }
            if (!arrayList.isEmpty()) {
                playlistsCache = new ArrayList(arrayList);
                playlistsAt = System.currentTimeMillis();
            }
        } catch (Exception e) {
            Log.w("YouTubeAuth", "playlists failed: " + e);
        }
        return arrayList;
    }

    private static void collectKey(Object obj, String str, List list) {
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            for (int i = 0; i < jSONArray.length(); i++) {
                collectKey(jSONArray.opt(i), str, list);
            }
            return;
        }
        if (obj instanceof JSONObject) {
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject(str);
            if (optJSONObject != null) {
                list.add(optJSONObject);
            }
            Iterator<String> keys = jSONObject.keys();
            while (keys.hasNext()) {
                String next = keys.next();
                if (!next.equals(str)) {
                    collectKey(jSONObject.opt(next), str, list);
                }
            }
        }
    }

    public static JSONObject request(String str, JSONObject jSONObject, Config config) throws Exception {
        return post(str, jSONObject, config);
    }

    static JSONObject request(String str, JSONObject jSONObject, Config config, String str2) throws Exception {
        return post(str, jSONObject, config, str2);
    }

    static JSONObject request(String str, JSONObject jSONObject, Config config, String str2, Map map) throws Exception {
        return post(str, jSONObject, config, str2, map);
    }

    public static JSONObject requestFast(String str, JSONObject jSONObject, Config config) throws Exception {
        return post(str, jSONObject, config, null, 1200, 2500);
    }

    public static String browseContinuation(String str, String str2) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        writeProtoString(byteArrayOutputStream, 2, str);
        writeProtoString(byteArrayOutputStream, 3, str2);
        ByteArrayOutputStream byteArrayOutputStream2 = new ByteArrayOutputStream();
        writeProtoMessage(byteArrayOutputStream2, 80226972, byteArrayOutputStream.toByteArray());
        return URLEncoder.encode(Base64.encodeToString(byteArrayOutputStream2.toByteArray(), 2), "UTF-8");
    }

    private static JSONObject commentRequestContext(Config config, String str) throws Exception {
        JSONObject context = context(config);
        context.getJSONObject("context").getJSONObject("client").put("clientScreen", "WATCH").put("originalUrl", "https://www.youtube.com/watch?v=" + str);
        return context;
    }

    private static String initialCommentsContinuation(String str, boolean z) throws IOException {
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        ByteArrayOutputStream byteArrayOutputStream2 = new ByteArrayOutputStream();
        writeProtoString(byteArrayOutputStream2, 2, str);
        writeProtoMessage(byteArrayOutputStream, 2, byteArrayOutputStream2.toByteArray());
        writeProtoVarintField(byteArrayOutputStream, 3, 6L);
        ByteArrayOutputStream byteArrayOutputStream3 = new ByteArrayOutputStream();
        writeProtoString(byteArrayOutputStream3, 4, str);
        if (z) {
            writeProtoVarintField(byteArrayOutputStream3, 6, 1L);
        }
        writeProtoVarintField(byteArrayOutputStream3, 15, 2L);
        ByteArrayOutputStream byteArrayOutputStream4 = new ByteArrayOutputStream();
        writeProtoMessage(byteArrayOutputStream4, 4, byteArrayOutputStream3.toByteArray());
        writeProtoString(byteArrayOutputStream4, 8, "comments-section");
        writeProtoMessage(byteArrayOutputStream, 6, byteArrayOutputStream4.toByteArray());
        return URLEncoder.encode(Base64.encodeToString(byteArrayOutputStream.toByteArray(), 2), "UTF-8");
    }

    private static void writeProtoString(ByteArrayOutputStream byteArrayOutputStream, int i, String str) throws IOException {
        writeProtoMessage(byteArrayOutputStream, i, str.getBytes("UTF-8"));
    }

    private static void writeProtoMessage(ByteArrayOutputStream byteArrayOutputStream, int i, byte[] bArr) throws IOException {
        writeProtoVarint(byteArrayOutputStream, (i << 3) | 2);
        writeProtoVarint(byteArrayOutputStream, bArr.length);
        byteArrayOutputStream.write(bArr);
    }

    private static void writeProtoVarintField(ByteArrayOutputStream byteArrayOutputStream, int i, long j) {
        writeProtoVarint(byteArrayOutputStream, i << 3);
        writeProtoVarint(byteArrayOutputStream, j);
    }

    private static void writeProtoVarint(ByteArrayOutputStream byteArrayOutputStream, long j) {
        while ((j & (-128)) != 0) {
            byteArrayOutputStream.write((int) ((j & 127) | 128));
            j >>>= 7;
        }
        byteArrayOutputStream.write((int) j);
    }

    private static String findCommentsContinuation(JSONObject jSONObject) {
        JSONArray optJSONArray = jSONObject.optJSONArray("onResponseReceivedEndpoints");
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                if (optJSONObject != null) {
                    JSONObject optJSONObject2 = optJSONObject.optJSONObject("reloadContinuationItemsCommand");
                    if (optJSONObject2 == null) {
                        optJSONObject2 = optJSONObject.optJSONObject("appendContinuationItemsAction");
                    }
                    String continuationFromItems = continuationFromItems(optJSONObject2 != null ? optJSONObject2.optJSONArray("continuationItems") : null);
                    if (!continuationFromItems.isEmpty()) {
                        return continuationFromItems;
                    }
                }
            }
        }
        return findCommentContinuation(jSONObject, "");
    }

    private static String continuationFromItems(JSONArray jSONArray) {
        if (jSONArray == null) {
            return "";
        }
        for (int i = 0; i < jSONArray.length(); i++) {
            JSONObject optJSONObject = jSONArray.optJSONObject(i);
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("continuationItemRenderer") : null;
            JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("continuationEndpoint") : null;
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("continuationCommand") : null;
            if (optJSONObject4 != null) {
                String optString = optJSONObject4.optString("token", "");
                if (!optString.isEmpty()) {
                    return optString;
                }
            }
        }
        return "";
    }

    public static boolean enrichVideos(List list, Config config, Context context) {
        Future poll;
        if (list.isEmpty()) {
            return true;
        }
        String youTubeApiKey = config.getYouTubeApiKey();
        if (!youTubeApiKey.isEmpty()) {
            enrichVideosFromDataApi(list, config, youTubeApiKey);
        }
        boolean isEmpty = youTubeApiKey.isEmpty();
        long nanoTime = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ENRICH_BUDGET_MS);
        ExecutorCompletionService executorCompletionService = new ExecutorCompletionService(ENRICH_POOL);
        ArrayList arrayList = new ArrayList();
        int i = 0;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            Video video = (Video) it.next();
            if (isValidVideoId(video.id)) {
                if (isEmpty || video.description.isEmpty() || "0".equals(numericCount(video.views)) || video.channel.isEmpty()) {
                    arrayList.add(executorCompletionService.submit(new MetadataTask(video, config, context)));
                    i++;
                }
                boolean bool = config.getBool("ryd_enabled", false);
                if (isEmpty || bool) {
                    arrayList.add(executorCompletionService.submit(new LikesTask(video, context, bool, isEmpty)));
                    i++;
                }
            }
        }
        int i2 = 0;
        try {
            for (; i2 < i; i2++) {
                long nanoTime2 = nanoTime - System.nanoTime();
                if (nanoTime2 <= 0) {
                    break;
                }
                poll = executorCompletionService.poll(nanoTime2, TimeUnit.NANOSECONDS);
                if (poll == null) {
                    break;
                }
                try {
                    ((Runnable) poll.get()).run();
                } catch (ExecutionException e) {
                    Log.w("InnertubeEndpoint", "Could not load video metadata: " + e.getCause());
                }
            }
        } catch (InterruptedException e2) {
            Thread.currentThread().interrupt();
        }
        Iterator it2 = arrayList.iterator();
        while (it2.hasNext()) {
            ((Future) it2.next()).cancel(false);
        }
        return i2 >= i;
    }

    private static void enrichVideosFromDataApi(List list, Config config, String str) {
        JSONArray optJSONArray;
        try {
            StringBuilder sb = new StringBuilder();
            Iterator it = list.iterator();
            while (it.hasNext()) {
                Video video = (Video) it.next();
                if (!video.id.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(video.id);
                }
            }
            if (sb.length() == 0 || (optJSONArray = new JSONObject(HttpClient.getUrl("https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics&id=" + URLEncoder.encode(sb.toString(), "UTF-8") + "&key=" + URLEncoder.encode(str, "UTF-8"), DEFAULT_WEB_USER_AGENT, 1000, 1500)).optJSONArray("items")) == null) {
                return;
            }
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                if (optJSONObject != null) {
                    String optString = optJSONObject.optString("id", "");
                    JSONObject optJSONObject2 = optJSONObject.optJSONObject("snippet");
                    JSONObject optJSONObject3 = optJSONObject.optJSONObject("statistics");
                    Iterator it2 = list.iterator();
                    while (true) {
                        if (!it2.hasNext()) {
                            break;
                        }
                        Video video2 = (Video) it2.next();
                        if (optString.equals(video2.id)) {
                            if (optJSONObject2 != null) {
                                video2.title = optJSONObject2.optString("title", video2.title);
                                video2.description = optJSONObject2.optString("description", video2.description);
                                video2.channel = optJSONObject2.optString("channelTitle", video2.channel);
                                video2.channelId = optJSONObject2.optString("channelId", video2.channelId);
                                video2.published = optJSONObject2.optString("publishedAt", video2.published);
                            }
                            if (optJSONObject3 != null) {
                                video2.views = optJSONObject3.optString("viewCount", video2.views);
                                video2.likes = optJSONObject3.optString("likeCount", video2.likes);
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w("InnertubeEndpoint", "Could not enrich videos with YouTube Data API", e);
        }
    }

    public static void applyPlayerMetadata(Video video, JSONObject jSONObject) {
        JSONObject optJSONObject = jSONObject.optJSONObject("videoDetails");
        if (optJSONObject != null) {
            String optString = optJSONObject.optString("title", "");
            if (!optString.isEmpty()) {
                video.title = optString;
            }
            String optString2 = optJSONObject.optString("shortDescription", "");
            JSONObject optJSONObject2 = jSONObject.optJSONObject("microformat");
            JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("playerMicroformatRenderer") : null;
            if (optString2.isEmpty() && optJSONObject3 != null) {
                optString2 = text(optJSONObject3.optJSONObject("description"));
            }
            if (!optString2.isEmpty()) {
                video.description = optString2;
            }
            String optString3 = optJSONObject.optString("viewCount", "");
            if (!optString3.isEmpty()) {
                video.views = optString3;
            }
            String optString4 = optJSONObject.optString("lengthSeconds", "");
            if (!optString4.isEmpty()) {
                video.duration = optString4;
            }
            video.channel = optJSONObject.optString("author", video.channel);
            video.channelId = optJSONObject.optString("channelId", video.channelId);
            if (optJSONObject3 != null && video.category.isEmpty()) {
                video.category = optJSONObject3.optString("category", "");
            }
            if (optJSONObject3 != null && !hasAbsoluteDate(video.published)) {
                String optString5 = optJSONObject3.optString("publishDate", optJSONObject3.optString("uploadDate", ""));
                if (optString5.isEmpty()) {
                    return;
                }
                video.published = optString5;
            }
        }
    }

    private static boolean hasAbsoluteDate(String str) {
        return str != null && str.matches("\\d{4}-\\d{2}-\\d{2}.*");
    }

    public static final class MetadataTask implements Callable {
        private final Config config;
        private final Context context;
        private final Video video;

        MetadataTask(Video video, Config config, Context context) {
            this.video = video;
            this.config = config;
            this.context = context;
        }

        @Override
        public Runnable call() throws Exception {
            return new ApplyMetadata(this.video, Modern.uploadMetadata(this.video.id));
        }
    }

    public static final class ApplyMetadata implements Runnable {
        private final JSONObject metadata;
        private final Video video;

        ApplyMetadata(Video video, JSONObject jSONObject) {
            this.video = video;
            this.metadata = jSONObject;
        }

        @Override
        public void run() {
            InnertubeEndpoint.applyPlayerMetadata(this.video, this.metadata);
        }
    }

    public static final class LikesTask implements Callable {
        private final Context context;
        private final boolean likes;
        private final boolean ryd;
        private final Video video;

        LikesTask(Video video, Context context, boolean z) {
            this(video, context, z, true);
        }

        LikesTask(Video video, Context context, boolean z, boolean z2) {
            this.video = video;
            this.context = context;
            this.ryd = z;
            this.likes = z2;
        }

        @Override
        public Runnable call() throws Exception {
            return new ApplyLikes(this.video, InnertubeEndpoint.fetchRydLikes(this.video.id, this.context), this.ryd, this.likes);
        }
    }

    public static final class ApplyLikes implements Runnable {
        private final String counts;
        private final boolean likes;
        private final boolean ryd;
        private final Video video;

        ApplyLikes(Video video, String str, boolean z, boolean z2) {
            this.video = video;
            this.counts = str;
            this.ryd = z;
            this.likes = z2;
        }

        @Override
        public void run() {
            if (this.counts.isEmpty()) {
                return;
            }
            String[] split = this.counts.split("\t", -1);
            if (this.likes && !split[0].isEmpty()) {
                this.video.likes = split[0];
            }
            if (this.ryd && split.length > 1 && !split[1].isEmpty()) {
                this.video.dislikes = split[1];
            }
        }
    }

    static String gdRating(String str, String str2) {
        long j = 0;
        long j2 = 0;
        try {
            j = Long.parseLong(numericCount(str));
        } catch (NumberFormatException e) {
        }
        try {
            j2 = Long.parseLong(numericCount(str2));
        } catch (NumberFormatException e2) {
        }
        long j3 = j + j2;
        return "<gd:rating average='" + String.format(Locale.US, "%.2f", Double.valueOf(j3 != 0 ? 1.0d + ((4.0d * j) / j3) : 5.0d)) + "' max='5' min='1' numRaters='" + j3 + "' rel='http://schemas.google.com/g/2005#overall'/>";
    }

    static Map rydDislikes(List list, Context context, long j) {
        HashMap hashMap = new HashMap();
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            String str = (String) it.next();
            if (isValidVideoId(str) && !linkedHashMap.containsKey(str)) {
                linkedHashMap.put(str, ENRICH_POOL.submit(new RydTask(str, context)));
            }
        }
        long nanoTime = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(j);
        for (Map.Entry entry : (Iterable<Map.Entry>) (Iterable) linkedHashMap.entrySet()) {
            try {
                String[] split = ((String) ((Future) entry.getValue()).get(Math.max(1L, TimeUnit.NANOSECONDS.toMillis(nanoTime - System.nanoTime())), TimeUnit.MILLISECONDS)).split("\t", -1);
                if (split.length > 1 && !split[1].isEmpty()) {
                    hashMap.put((String) entry.getKey(), split[1]);
                }
            } catch (Exception e) {
            }
        }
        return hashMap;
    }

    static final class RydTask implements Callable {
        private final Context context;
        private final String videoId;

        RydTask(String str, Context context) {
            this.videoId = str;
            this.context = context;
        }

        @Override
        public String call() throws Exception {
            return InnertubeEndpoint.fetchRydLikes(this.videoId, this.context);
        }
    }

    public static String fetchRydLikes(String str, Context context) throws Exception {
        String str2 = (String) RYD_MEMORY.get(str);
        if (str2 != null) {
            return str2;
        }
        String fetchRydLikesUncached = fetchRydLikesUncached(str, context);
        RYD_MEMORY.put(str, fetchRydLikesUncached);
        return fetchRydLikesUncached;
    }

    private static String fetchRydLikesUncached(String str, Context context) throws Exception {
        File cacheFile = HttpClient.cacheFile(context.getCacheDir(), "ryd_likes_v1", str);
        if (HttpClient.isFresh(cacheFile, TimeUnit.HOURS.toMillis(24L))) {
            JSONObject jSONObject = new JSONObject(HttpClient.readFile(cacheFile));
            return jSONObject.optString("likes", "") + "\t" + jSONObject.optString("dislikes", "");
        }
        JSONObject jSONObject2 = new JSONObject(HttpClient.getUrl("https://returnyoutubedislikeapi.com/votes?videoId=" + URLEncoder.encode(str, "UTF-8"), "ViitubeProxy/1.0", 1000, 1500));
        if (!jSONObject2.has("likes") || jSONObject2.isNull("likes")) {
            return "";
        }
        String optString = jSONObject2.optString("likes", "");
        String optString2 = !jSONObject2.isNull("dislikes") ? jSONObject2.optString("dislikes", "") : "";
        HttpClient.writeFile(cacheFile, new JSONObject().put("likes", optString).put("dislikes", optString2).toString());
        return optString + "\t" + optString2;
    }

    private static boolean isTruncated(String str) {
        if (str == null) {
            return false;
        }
        String trim = str.trim();
        return trim.endsWith("...") || trim.endsWith("…");
    }

    private static List collectVideos(JSONObject jSONObject, int i) {
        ArrayList arrayList = new ArrayList();
        collectVideoObjects(jSONObject, arrayList, i);
        return arrayList;
    }

    private static void collectVideoObjects(Object obj, List list, int i) {
        if (list.size() < i) {
            if (!(obj instanceof JSONObject)) {
                if (obj instanceof JSONArray) {
                    JSONArray jSONArray = (JSONArray) obj;
                    for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                        collectVideoObjects(jSONArray.opt(i2), list, i);
                    }
                    return;
                }
                return;
            }
            JSONObject jSONObject = (JSONObject) obj;
            for (String str : new String[]{"videoRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer", "lockupViewModel"}) {
                JSONObject optJSONObject = jSONObject.optJSONObject(str);
                if (optJSONObject != null) {
                    String optString = optJSONObject.optString("videoId", optJSONObject.optString("contentId", ""));
                    if (isValidVideoId(optString) && !containsVideo(list, optString)) {
                        list.add(parseVideo(optJSONObject));
                    }
                }
            }
            Iterator<String> keys = jSONObject.keys();
            if (keys != null) {
                int i3 = 0;
                while (keys.hasNext() && list.size() < i) {
                    collectVideoObjects(jSONObject.opt(keys.next()), list, i);
                    i3++;
                }
            }
        }
    }

    public static void clearMemory() {
        synchronized (SEARCHES) {
            SEARCHES.clear();
        }
        synchronized (RELATED) {
            RELATED.clear();
        }
        synchronized (COMMENTS) {
            COMMENTS.clear();
        }
        synchronized (SEEN_COMMENTS) {
            SEEN_COMMENTS.clear();
        }
        MUSIC_CHARTS.clear();
        RYD_MEMORY.clear();
    }

    public static Video parseVideo(JSONObject jSONObject) {
        Video video = new Video();
        JSONObject optJSONObject = jSONObject.optJSONObject("lockupViewModel");
        if (optJSONObject == null && "LOCKUP_CONTENT_TYPE_VIDEO".equals(jSONObject.optString("contentType", ""))) {
            optJSONObject = jSONObject;
        }
        if (optJSONObject != null) {
            Video parseLockupVideo = parseLockupVideo(optJSONObject);
            parseLockupVideo.percentWatched = watchedPercent(optJSONObject);
            return parseLockupVideo;
        }
        video.id = jSONObject.optString("videoId", jSONObject.optString("contentId", ""));
        video.title = text(jSONObject.optJSONObject("title"));
        if (video.title.isEmpty()) {
            video.title = runs(jSONObject.optJSONObject("title"));
        }
        video.description = runs(jSONObject.optJSONObject("descriptionSnippet"));
        if (video.description.isEmpty()) {
            video.description = jSONObject.optString("description", "");
        }
        if (isTruncated(video.description)) {
            video.description = "";
        }
        video.channel = runs(jSONObject.optJSONObject("ownerText"));
        if (video.channel.isEmpty()) {
            video.channel = runs(jSONObject.optJSONObject("shortBylineText"));
        }
        video.channelId = findFirst(jSONObject, "browseId");
        video.views = text(jSONObject.optJSONObject("viewCountText"));
        if (video.views.isEmpty()) {
            video.views = text(jSONObject.optJSONObject("shortViewCountText"));
        }
        video.duration = text(jSONObject.optJSONObject("lengthText"));
        if (video.duration.isEmpty()) {
            video.duration = jSONObject.optString("lengthSeconds", "");
        }
        video.published = text(jSONObject.optJSONObject("publishedTimeText"));
        JSONArray optJSONArray = jSONObject.optJSONObject("videoInfo") != null ? jSONObject.optJSONObject("videoInfo").optJSONArray("runs") : null;
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject2 = optJSONArray.optJSONObject(i);
                String trim = optJSONObject2 != null ? optJSONObject2.optString("text", "").trim() : "";
                String lowerCase = trim.toLowerCase(Locale.US);
                if (video.views.isEmpty() && lowerCase.contains("view")) {
                    video.views = trim;
                } else if (video.published.isEmpty() && lowerCase.endsWith(" ago")) {
                    video.published = trim;
                }
            }
        }
        if (video.views.isEmpty()) {
            video.views = "0";
        }
        video.channelAvatar = channelAvatar(jSONObject);
        video.thumbnail = thumbnail(jSONObject);
        video.description = video.description.replace("\n", " ");
        video.percentWatched = watchedPercent(jSONObject);
        return video;
    }

    private static int watchedPercent(JSONObject jSONObject) {
        String findFirst = findFirst(jSONObject, "percentDurationWatched");
        if (findFirst.isEmpty()) {
            findFirst = findFirst(jSONObject, "startPercent");
        }
        if (findFirst.isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Math.min(100, (int) Math.round(Double.parseDouble(findFirst.trim()))));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String channelAvatar(JSONObject jSONObject) {
        JSONObject optJSONObject;
        JSONObject firstObject = firstObject(jSONObject, "channelThumbnailWithLinkRenderer");
        String thumbnailUrl = thumbnailUrl(firstObject == null ? jSONObject.optJSONObject("channelThumbnail") : firstObject.optJSONObject("thumbnail"));
        if (!thumbnailUrl.isEmpty()) {
            return thumbnailUrl;
        }
        JSONObject firstObject2 = firstObject(jSONObject, "avatarViewModel");
        JSONObject optJSONObject2 = firstObject2 != null ? firstObject2.optJSONObject("image") : null;
        JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("sources") : null;
        return (optJSONArray == null || optJSONArray.length() <= 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? "" : absoluteUrl(optJSONObject.optString("url", ""));
    }

    private static String thumbnailUrl(JSONObject jSONObject) {
        JSONObject optJSONObject;
        JSONArray optJSONArray = jSONObject != null ? jSONObject.optJSONArray("thumbnails") : null;
        return (optJSONArray == null || optJSONArray.length() == 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? "" : absoluteUrl(optJSONObject.optString("url", ""));
    }

    public static boolean isValidVideoId(String str) {
        return str != null && str.matches("[A-Za-z0-9_-]{11}");
    }

    public static List completeFeedVideos(List list) {
        ArrayList arrayList = new ArrayList(list.size());
        int i = 0;
        Iterator it = list.iterator();
        while (it.hasNext()) {
            Video video = (Video) it.next();
            if (video == null || !isValidVideoId(video.id) || video.title.trim().isEmpty() || video.channel.trim().isEmpty() || video.channelId.trim().isEmpty() || video.channel.trim().equals(video.channelId.trim())) {
                i++;
            } else {
                if (video.thumbnail.trim().isEmpty()) {
                    video.thumbnail = "https://i.ytimg.com/vi/" + video.id + "/hqdefault.jpg";
                }
                arrayList.add(video);
            }
        }
        if (i > 0) {
            Log.w("InnertubeEndpoint", "Dropped " + i + " incomplete or malformed video feed entr" + (i != 1 ? "ies" : "y"));
        }
        return arrayList;
    }

    private static Video parseLockupVideo(JSONObject jSONObject) {
        JSONObject optJSONObject;
        Video video = new Video();
        video.id = jSONObject.optString("contentId", "");
        JSONObject optJSONObject2 = jSONObject.optJSONObject("metadata");
        JSONObject optJSONObject3 = optJSONObject2 != null ? optJSONObject2.optJSONObject("lockupMetadataViewModel") : null;
        JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("title") : null;
        video.title = optJSONObject4 != null ? optJSONObject4.optString("content", "") : "";
        JSONObject optJSONObject5 = optJSONObject3 != null ? optJSONObject3.optJSONObject("metadata") : null;
        JSONObject optJSONObject6 = optJSONObject5 != null ? optJSONObject5.optJSONObject("contentMetadataViewModel") : null;
        JSONArray optJSONArray = optJSONObject6 != null ? optJSONObject6.optJSONArray("metadataRows") : null;
        ArrayList<String> arrayList = new ArrayList();
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject7 = optJSONArray.optJSONObject(i);
                JSONArray optJSONArray2 = optJSONObject7 != null ? optJSONObject7.optJSONArray("metadataParts") : null;
                if (optJSONArray2 != null) {
                    for (int i2 = 0; i2 < optJSONArray2.length(); i2++) {
                        JSONObject optJSONObject8 = optJSONArray2.optJSONObject(i2);
                        JSONObject optJSONObject9 = optJSONObject8 != null ? optJSONObject8.optJSONObject("text") : null;
                        if (optJSONObject9 != null) {
                            String optString = optJSONObject9.optString("content", "");
                            String findFirst = findFirst(optJSONObject9.opt("commandRuns"), "browseId");
                            if (video.channel.isEmpty() && !optString.isEmpty() && findFirst.startsWith("UC")) {
                                video.channel = optString;
                                video.channelId = findFirst;
                            } else if (!optString.isEmpty()) {
                                arrayList.add(optString);
                            }
                        }
                    }
                }
            }
        }
        if (video.channel.isEmpty() && !arrayList.isEmpty()) {
            String lowerCase = ((String) arrayList.get(0)).toLowerCase(Locale.US);
            if (!lowerCase.contains(" view") && !lowerCase.contains(" ago")) {
                video.channel = (String) arrayList.get(0);
            }
        }
        for (String str : arrayList) {
            String lowerCase2 = str.toLowerCase(Locale.US);
            if (lowerCase2.contains(" view") || COMPACT_COUNT.matcher(lowerCase2).matches()) {
                video.views = numericCount(str);
            } else if (lowerCase2.contains(" ago")) {
                video.published = str;
            }
        }
        if (video.channelId.isEmpty()) {
            video.channelId = findFirst(jSONObject, "browseId");
        }
        video.channelAvatar = channelAvatar(jSONObject);
        video.description = "";
        JSONObject optJSONObject10 = jSONObject.optJSONObject("contentImage");
        JSONObject optJSONObject11 = optJSONObject10 != null ? optJSONObject10.optJSONObject("thumbnailViewModel") : null;
        JSONObject optJSONObject12 = optJSONObject11 != null ? optJSONObject11.optJSONObject("image") : null;
        JSONArray optJSONArray3 = optJSONObject12 != null ? optJSONObject12.optJSONArray("sources") : null;
        if (optJSONArray3 != null && optJSONArray3.length() > 0 && (optJSONObject = optJSONArray3.optJSONObject(optJSONArray3.length() - 1)) != null) {
            video.thumbnail = optJSONObject.optString("url", "");
        }
        JSONArray optJSONArray4 = optJSONObject11 != null ? optJSONObject11.optJSONArray("overlays") : null;
        if (optJSONArray4 != null && optJSONArray4.length() > 0) {
            int i3 = 0;
            while (true) {
                if (i3 >= optJSONArray4.length()) {
                    break;
                }
                JSONObject optJSONObject13 = optJSONArray4.optJSONObject(i3);
                if (optJSONObject13 != null) {
                    JSONObject optJSONObject14 = optJSONObject13.optJSONObject("thumbnailOverlayBadgeViewModel");
                    if (optJSONObject14 == null) {
                        JSONObject optJSONObject15 = optJSONObject13.optJSONObject("thumbnailBottomOverlayViewModel");
                        JSONArray optJSONArray5 = optJSONObject15 != null ? optJSONObject15.optJSONArray("badges") : null;
                        optJSONObject14 = optJSONArray5 != null ? optJSONArray5.optJSONObject(0) : null;
                    }
                    JSONArray optJSONArray6 = optJSONObject14 != null ? optJSONObject14.optJSONArray("thumbnailBadges") : null;
                    JSONObject optJSONObject16 = optJSONArray6 != null ? optJSONArray6.optJSONObject(0) : null;
                    JSONObject optJSONObject17 = optJSONObject16 != null ? optJSONObject16.optJSONObject("thumbnailBadgeViewModel") : null;
                    if (optJSONObject17 == null && optJSONObject14 != null) {
                        optJSONObject17 = optJSONObject14.optJSONObject("thumbnailBadgeViewModel");
                    }
                    if (optJSONObject17 == null && optJSONObject13.optJSONObject("thumbnailBottomOverlayViewModel") != null) {
                        JSONArray optJSONArray7 = optJSONObject13.optJSONObject("thumbnailBottomOverlayViewModel").optJSONArray("badges");
                        JSONObject optJSONObject18 = optJSONArray7 != null ? optJSONArray7.optJSONObject(0) : null;
                        optJSONObject17 = optJSONObject18 != null ? optJSONObject18.optJSONObject("thumbnailBadgeViewModel") : null;
                    }
                    if (optJSONObject17 != null) {
                        video.duration = optJSONObject17.optString("text", "");
                        break;
                    }
                }
                i3++;
            }
        }
        return video;
    }

    private static void collectCommentEntities(Object obj, List list, int i) throws Exception {
        if (obj instanceof JSONObject) {
            JSONObject optJSONObject = ((JSONObject) obj).optJSONObject("frameworkUpdates");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("entityBatchUpdate") : null;
            JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("mutations") : null;
            if (optJSONArray != null) {
                for (int i2 = 0; i2 < optJSONArray.length() && list.size() < i; i2++) {
                    JSONObject optJSONObject3 = optJSONArray.optJSONObject(i2);
                    JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("payload") : null;
                    if (optJSONObject4 != null && optJSONObject4.has("commentEntityPayload")) {
                        walkCommentEntities(optJSONObject4, list, i);
                    }
                }
                if (!list.isEmpty()) {
                    return;
                }
            }
        }
        walkCommentEntities(obj, list, i);
    }

    private static void walkCommentEntities(Object obj, List list, int i) throws Exception {
        JSONObject jSONObject;
        if (list.size() < i) {
            if (!(obj instanceof JSONObject)) {
                if (obj instanceof JSONArray) {
                    JSONArray jSONArray = (JSONArray) obj;
                    for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                        walkCommentEntities(jSONArray.opt(i2), list, i);
                    }
                    return;
                }
                return;
            }
            JSONObject jSONObject2 = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject2.optJSONObject("commentEntityPayload");
            if (optJSONObject != null) {
                JSONObject optJSONObject2 = optJSONObject.optJSONObject("properties");
                JSONObject optJSONObject3 = optJSONObject.optJSONObject("author");
                JSONObject optJSONObject4 = optJSONObject.optJSONObject("toolbar");
                JSONObject optJSONObject5 = optJSONObject2 != null ? optJSONObject2.optJSONObject("content") : null;
                String optString = optJSONObject2 != null ? optJSONObject2.optString("commentId", "") : "";
                if (!optString.isEmpty() && !containsComment(list, optString)) {
                    JSONObject put = new JSONObject().put("commentId", optString).put("authorText", new JSONObject().put("simpleText", optJSONObject3 != null ? optJSONObject3.optString("displayName", "") : "")).put("contentText", new JSONObject().put("simpleText", optJSONObject5 != null ? optJSONObject5.optString("content", "") : "")).put("publishedAt", optJSONObject2.optString("publishedTime", ""));
                    if (optJSONObject3 != null) {
                        jSONObject = optJSONObject3;
                    } else {
                        jSONObject = new JSONObject();
                    }
                    list.add(put.put("author", jSONObject).put("likeCountA11y", optJSONObject4 != null ? optJSONObject4.optString("likeCountA11y", "") : "").put("likeCount", optJSONObject4 != null ? optJSONObject4.optString("likeCountNotliked", "") : "").put("likeCountLiked", optJSONObject4 != null ? optJSONObject4.optString("likeCountLiked", "") : "").put("replyCount", optJSONObject4 != null ? optJSONObject4.optString("replyCount", "") : ""));
                }
            }
            Iterator<String> keys = jSONObject2.keys();
            if (keys != null) {
                int i3 = 0;
                while (keys.hasNext() && list.size() < i) {
                    walkCommentEntities(jSONObject2.opt(keys.next()), list, i);
                    i3++;
                }
            }
        }
    }

    private static boolean containsComment(List list, String str) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            if (str.equals(((JSONObject) it.next()).optString("commentId", ""))) {
                return true;
            }
        }
        return false;
    }

    static String buildFeed(List list, String str, String str2, String str3) {
        return buildFeed(list, str, str2, str3, 1, "");
    }

    public static String buildFeed(List list, String str, String str2, String str3, int i, String str4) {
        return buildFeed(list, str, str2, str3, i, str4, "", -1, false);
    }

    public static String buildFeed(List list, String str, String str2, String str3, int i, String str4, String str5, int i2, boolean z) {
        String str6;
        int i3;
        List<Video> completeFeedVideos = completeFeedVideos(list);
        StringBuilder feedStart = feedStart(str, str2);
        if (str2.contains("/feeds/api/videos")) {
            str6 = str2.substring(0, str2.indexOf("/feeds/api/videos")) + "/feeds/api/videos";
        } else {
            str6 = str2;
        }
        String str7 = str6;
        feedStart.append("<category scheme='http://schemas.google.com/g/2005#kind' term='http://gdata.youtube.com/schemas/2007#video'/>").append("<logo>http://www.youtube.com/img/pic_youtubelogo_123x63.gif</logo>").append("<link rel='alternate' type='text/html' href='http://www.youtube.com'/>").append("<link rel='http://schemas.google.com/g/2005#feed' type='application/atom+xml' href='").append(XmlUtil.escape(str7)).append("'/>").append("<link rel='http://schemas.google.com/g/2005#batch' type='application/atom+xml' href='").append(XmlUtil.escape(str7 + "/batch")).append("'/>").append("<author><name>YouTube/yt2009</name><uri>http://www.youtube.com/</uri></author>").append("<generator version='2.0' uri='").append(XmlUtil.escape(str3)).append("'>YouTube data API</generator>");
        feedStart.append("<openSearch:totalResults>").append(i2 < 0 ? completeFeedVideos.size() : i2).append("</openSearch:totalResults>").append("<openSearch:startIndex>").append(i).append("</openSearch:startIndex>").append("<openSearch:itemsPerPage>").append(completeFeedVideos.size()).append("</openSearch:itemsPerPage>");
        if (!str4.isEmpty()) {
            feedStart.append("<link rel='next' type='application/atom+xml' href='").append(XmlUtil.escape(str4)).append("'/>");
        }
        feedStart.append(str5);
        int i4 = i;
        for (Video video : completeFeedVideos) {
            if (z) {
                i3 = i4;
                i4++;
            } else {
                i3 = 0;
            }
            appendVideoEntry(feedStart, video, str3, i3);
        }
        return feedStart.append("</feed>").toString();
    }

    public static String videoEntry(Video video, String str) {
        StringBuilder sb = new StringBuilder();
        appendVideoEntry(sb, video, str, 0);
        return sb.toString();
    }

    private static void appendVideoEntry(StringBuilder sb, Video video, String str, int i) {
        String str2 = str + "/feeds/api/videos/" + video.id;
        String escape = XmlUtil.escape(video.id);
        String escape2 = XmlUtil.escape(video.channelId);
        String escape3 = XmlUtil.escape(video.title);
        String escape4 = XmlUtil.escape(video.description);
        String escape5 = XmlUtil.escape(video.channel);
        String escape6 = XmlUtil.escape(video.category);
        sb.append("<entry><id>").append(XmlUtil.escape(str2)).append("</id>").append("<youTubeId id='").append(escape).append("'>").append(escape).append("</youTubeId>").append("<published>").append(XmlUtil.escape(toAtomDate(video.published))).append("</published>").append("<updated>").append(XmlUtil.escape(toAtomDate(video.published))).append("</updated>").append("<title type='text'>").append(escape3).append("</title>").append("<content type='text'>").append(escape4).append("</content>").append("<link rel='http://gdata.youtube.com/schemas/2007#video.related' href='").append(XmlUtil.escape(str2)).append("/related'/>").append("<author><name>").append(escape5).append("</name><uri>").append(XmlUtil.escape(str)).append("/feeds/api/users/").append(escape2).append("</uri><yt:userId>").append(escape2).append("</yt:userId></author>").append("<gd:comments><gd:feedLink href='").append(XmlUtil.escape(str2)).append("/comments' countHint='0'/></gd:comments><media:group>").append("<media:title>").append(escape3).append("</media:title>").append(!escape6.isEmpty() ? "<category scheme='http://gdata.youtube.com/schemas/2007/categories.cat' label='" + escape6 + "' term='" + escape6 + "'/>" : "").append(!escape6.isEmpty() ? "<media:category label='" + escape6 + "' scheme='http://gdata.youtube.com/schemas/2007/categories.cat'>" + escape6 + "</media:category>" : "").append("<media:content url='").append(XmlUtil.escape(str)).append("/video/").append(escape).append("' type='video/3gpp' medium='video' expression='full' duration='").append(durationSecondsPublic(video.duration)).append("' yt:format='3'/>").append("<media:description type='plain'>").append(escape4).append("</media:description>").append("<media:keywords>").append(escape3).append("</media:keywords>").append("<media:player url='http://www.youtube.com/watch?v=").append(escape).append("'/>").append("<media:thumbnail yt:name='hqdefault' url='").append(XmlUtil.escape(video.thumbnail)).append("' height='240' width='320' time='00:00:00'/>").append("<media:thumbnail yt:name='poster' url='http://i.ytimg.com/vi/").append(escape).append("/0.jpg' height='240' width='320' time='00:00:00'/>").append("<media:thumbnail yt:name='default' url='http://i.ytimg.com/vi/").append(escape).append("/0.jpg' height='240' width='320' time='00:00:00'/>").append("<yt:duration seconds='").append(durationSecondsPublic(video.duration)).append("'/>").append("<yt:uploaded>").append(XmlUtil.escape(toAtomDate(video.published))).append("</yt:uploaded>").append("<yt:uploaderId>").append(escape2).append("</yt:uploaderId>").append("<yt:videoid id='").append(escape).append("'>").append(escape).append("</yt:videoid>").append("<youTubeId id='").append(escape).append("'>").append(escape).append("</youTubeId>").append("<media:credit role='uploader' yt:display='").append(escape5).append("' name='").append(escape2).append("'>").append(escape2).append("</media:credit></media:group>").append(gdRating(video.likes, video.dislikes)).append("<yt:statistics favoriteCount='0' viewCount='").append(numericCount(video.views)).append("'/>").append("<yt:rating numLikes='").append(numericCount(video.likes)).append("' numDislikes='").append(numericCount(video.dislikes)).append("'/>");
        if (i > 0) {
            sb.append("<yt:position>").append(i).append("</yt:position>");
        }
        sb.append("</entry>");
    }

    private static StringBuilder feedStart(String str, String str2) {
        return new StringBuilder("<?xml version='1.0' encoding='UTF-8'?><feed xmlns='http://www.w3.org/2005/Atom'").append(" xmlns:openSearch='http://a9.com/-/spec/opensearch/1.1/'").append(" xmlns:media='http://search.yahoo.com/mrss/' xmlns:gd='http://schemas.google.com/g/2005'").append(" xmlns:yt='http://gdata.youtube.com/schemas/2007'>").append("<id>").append(XmlUtil.escape(str2)).append("</id><title type='text'>").append(XmlUtil.escape(str)).append("</title>");
    }

    public static String numericCount(String str) {
        if (str == null) {
            return "0";
        }
        Matcher matcher = Pattern.compile("([0-9]+(?:[.,][0-9]+)?)\\s*([kmb]?)", 2).matcher(str.replace(",", ""));
        if (!matcher.find()) {
            return "0";
        }
        try {
            double parseDouble = Double.parseDouble(matcher.group(1));
            String lowerCase = matcher.group(2).toLowerCase(Locale.US);
            if ("k".equals(lowerCase)) {
                parseDouble *= 1000.0d;
            } else if ("m".equals(lowerCase)) {
                parseDouble *= 1000000.0d;
            } else if ("b".equals(lowerCase)) {
                parseDouble *= 1.0E9d;
            }
            return Long.toString(Math.round(parseDouble));
        } catch (NumberFormatException e) {
            return "0";
        }
    }

    private static long viewCount(String str) {
        try {
            return Long.parseLong(numericCount(str));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static String requestHost(NanoHTTPD.IHTTPSession iHTTPSession) {
        String str = (String) iHTTPSession.getHeaders().get("host");
        return (str == null || str.isEmpty()) ? "127.0.0.1" : str;
    }

    private static void collectObjects(Object obj, String str, List list, int i) {
        if (list.size() < i) {
            if (!(obj instanceof JSONObject)) {
                if (obj instanceof JSONArray) {
                    JSONArray jSONArray = (JSONArray) obj;
                    for (int i2 = 0; i2 < jSONArray.length() && list.size() < i; i2++) {
                        collectObjects(jSONArray.opt(i2), str, list, i);
                    }
                    return;
                }
                return;
            }
            JSONObject jSONObject = (JSONObject) obj;
            JSONObject optJSONObject = jSONObject.optJSONObject(str);
            if (optJSONObject != null) {
                list.add(optJSONObject);
            }
            Iterator<String> keys = jSONObject.keys();
            if (keys == null) {
                return;
            }
            int i3 = 0;
            while (keys.hasNext() && list.size() < i) {
                collectObjects(jSONObject.opt(keys.next()), str, list, i);
                i3++;
            }
        }
    }

    private static boolean containsVideo(List list, String str) {
        Iterator it = list.iterator();
        while (it.hasNext()) {
            if (str.equals(((Video) it.next()).id)) {
                return true;
            }
        }
        return false;
    }

    private static String text(JSONObject jSONObject) {
        return runs(jSONObject);
    }

    private static String runs(JSONObject jSONObject) {
        if (jSONObject == null) {
            return "";
        }
        JSONArray optJSONArray = jSONObject.optJSONArray("runs");
        if (optJSONArray == null) {
            return jSONObject.optString("simpleText", "");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < optJSONArray.length(); i++) {
            sb.append(optJSONArray.optJSONObject(i) != null ? optJSONArray.optJSONObject(i).optString("text", "") : "");
        }
        return sb.toString();
    }

    private static String thumbnail(JSONObject jSONObject) {
        JSONObject optJSONObject;
        JSONObject optJSONObject2 = jSONObject.optJSONObject("thumbnail");
        JSONArray optJSONArray = optJSONObject2 != null ? optJSONObject2.optJSONArray("thumbnails") : null;
        return (optJSONArray == null || optJSONArray.length() == 0 || (optJSONObject = optJSONArray.optJSONObject(optJSONArray.length() - 1)) == null) ? "" : optJSONObject.optString("url", "");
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

    public static int durationSecondsPublic(String str) {
        if (str == null || str.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException e) {
            int i = 0;
            Matcher matcher = ISO_DURATION.matcher(str);
            if (str.startsWith("PT") && matcher.matches()) {
                try {
                    i += Integer.parseInt(matcher.group(1)) * 3600;
                } catch (Exception e2) {
                }
                try {
                    i += Integer.parseInt(matcher.group(2)) * 60;
                } catch (Exception e3) {
                }
                try {
                    i += Integer.parseInt(matcher.group(3));
                } catch (Exception e4) {
                }
                if (i > 0) {
                    return i;
                }
            }
            String[] split = str.split(":");
            try {
                if (split.length == 3) {
                    return (Integer.parseInt(split[0]) * 3600) + (Integer.parseInt(split[1]) * 60) + Integer.parseInt(split[2]);
                }
                if (split.length != 2) {
                    return 0;
                }
                return (Integer.parseInt(split[0]) * 60) + Integer.parseInt(split[1]);
            } catch (NumberFormatException e5) {
                return 0;
            }
        }
    }

    private static NanoHTTPD.Response atom(String str) {
        return xml(str, "application/atom+xml; charset=utf-8");
    }

    private static NanoHTTPD.Response xml(String str, String str2) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, str2, str);
    }

    private static NanoHTTPD.Response text(NanoHTTPD.Response.IStatus iStatus, String str) {
        return NanoHTTPD.newFixedLengthResponse(iStatus, "text/plain; charset=utf-8", str);
    }

    private static int parseLimit(String str) {
        try {
            int parseInt = Integer.parseInt(str);
            if (parseInt >= 1 && parseInt <= 50) {
                return parseInt;
            }
            return 20;
        } catch (Exception e) {
            return 20;
        }
    }

    private static String findCommentContinuation(Object obj, String str) {
        if (!(obj instanceof JSONObject)) {
            if (obj instanceof JSONArray) {
                JSONArray jSONArray = (JSONArray) obj;
                for (int i = 0; i < jSONArray.length(); i++) {
                    String findCommentContinuation = findCommentContinuation(jSONArray.opt(i), str);
                    if (!findCommentContinuation.isEmpty()) {
                        return findCommentContinuation;
                    }
                }
                return "";
            }
            return "";
        }
        JSONObject jSONObject = (JSONObject) obj;
        if ((str != null && str.toLowerCase(Locale.US).contains("comment")) || jSONObject.has("commentSectionRenderer") || jSONObject.has("commentThreadRenderer") || jSONObject.optString("panelIdentifier", "").toLowerCase(Locale.US).contains("comment")) {
            String optString = jSONObject.optString("continuation", "");
            JSONObject optJSONObject = jSONObject.optJSONObject("continuationEndpoint");
            JSONObject optJSONObject2 = optJSONObject != null ? optJSONObject.optJSONObject("continuationCommand") : null;
            if (optString.isEmpty() && optJSONObject2 != null) {
                optString = optJSONObject2.optString("token", "");
            }
            JSONObject optJSONObject3 = jSONObject.optJSONObject("button");
            JSONObject optJSONObject4 = optJSONObject3 != null ? optJSONObject3.optJSONObject("buttonRenderer") : null;
            JSONObject optJSONObject5 = optJSONObject4 != null ? optJSONObject4.optJSONObject("command") : null;
            JSONObject optJSONObject6 = optJSONObject5 != null ? optJSONObject5.optJSONObject("continuationCommand") : null;
            if (optString.isEmpty() && optJSONObject6 != null) {
                optString = optJSONObject6.optString("token", "");
            }
            if (optString.isEmpty()) {
                optString = findFirst(jSONObject, "token");
            }
            if (!optString.isEmpty()) {
                return optString;
            }
        }
        Iterator<String> keys = jSONObject.keys();
        if (keys == null) {
            return "";
        }
        int i2 = 0;
        while (keys.hasNext()) {
            String next = keys.next();
            String findCommentContinuation2 = findCommentContinuation(jSONObject.opt(next), next);
            if (!findCommentContinuation2.isEmpty()) {
                return findCommentContinuation2;
            }
            i2++;
        }
        return "";
    }

    public static String toAtomDate(String str) {
        Matcher matcher = ISO_DATE.matcher(str != null ? str.trim() : "");
        if (matcher.matches()) {
            Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
            calendar.clear();
            calendar.set(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)) - 1, Integer.parseInt(matcher.group(3)), matcher.group(4) != null ? Integer.parseInt(matcher.group(4)) : 0, matcher.group(5) != null ? Integer.parseInt(matcher.group(5)) : 0, matcher.group(6) != null ? Integer.parseInt(matcher.group(6)) : 0);
            String group = matcher.group(7);
            if (group != null) {
                calendar.set(14, Integer.parseInt((group + "00").substring(0, 3)));
            }
            long timeInMillis = calendar.getTimeInMillis();
            String group2 = matcher.group(8);
            if (group2 != null && !"Z".equals(group2)) {
                String replace = group2.substring(1).replace(":", "");
                long parseInt = ((Integer.parseInt(replace.substring(0, 2)) * 60) + Integer.parseInt(replace.substring(2, 4))) * 60000;
                timeInMillis -= group2.charAt(0) != '-' ? parseInt : -parseInt;
            }
            return ((SimpleDateFormat) ATOM_DATE.get()).format(new Date(timeInMillis));
        }
        long j = 0;
        Matcher matcher2 = RELATIVE_AGE.matcher(str != null ? str : "");
        if (matcher2.find()) {
            long parseLong = Long.parseLong(matcher2.group(1));
            String lowerCase = matcher2.group(2).toLowerCase(Locale.US);
            if (lowerCase.startsWith("second") || "s".equals(lowerCase)) {
                j = parseLong * 1000;
            } else if (lowerCase.startsWith("minute") || "m".equals(lowerCase)) {
                j = parseLong * 60000;
            } else if (lowerCase.startsWith("hour") || "h".equals(lowerCase)) {
                j = parseLong * 3600000;
            } else if (lowerCase.startsWith("day") || "d".equals(lowerCase)) {
                j = parseLong * 86400000;
            } else if (lowerCase.startsWith("week") || "w".equals(lowerCase)) {
                j = parseLong * 604800000;
            } else if (lowerCase.startsWith("month") || "mo".equals(lowerCase)) {
                j = parseLong * 2592000000L;
            } else if (lowerCase.startsWith("year") || "y".equals(lowerCase)) {
                j = parseLong * 31536000000L;
            }
        }
        return ((SimpleDateFormat) ATOM_DATE.get()).format(new Date(System.currentTimeMillis() - j));
    }

    public static class Video {
        int percentWatched;
        String id = "";
        String title = "";
        String description = "";
        String channel = "";
        String channelId = "";
        String views = "0";
        String likes = "0";
        String dislikes = "0";
        String duration = "";
        String published = "";
        String thumbnail = "";
        String category = "";
        String channelAvatar = "";

        public Video copy() {
            Video video = new Video();
            video.id = this.id;
            video.title = this.title;
            video.description = this.description;
            video.channel = this.channel;
            video.channelId = this.channelId;
            video.views = this.views;
            video.channelAvatar = this.channelAvatar;
            video.likes = this.likes;
            video.dislikes = this.dislikes;
            video.duration = this.duration;
            video.published = this.published;
            video.thumbnail = this.thumbnail;
            video.category = this.category;
            video.percentWatched = this.percentWatched;
            return video;
        }
    }
}
