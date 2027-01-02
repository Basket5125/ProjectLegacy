package net.ple.tweaks.playmusic;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** YouTube Music's InnerTube API (WEB_REMIX client), without an account. */
final class YouTube {
    static final String ALL = "";
    static final String SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA==";
    static final String ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA==";
    static final String ARTISTS = "EgWKAQIgAWoKEAkQChAFEAMQBA==";
    /** Playlists made by YouTube Music itself. */
    static final String PLAYLISTS = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ=";
    private static final String BASE = "https://music.youtube.com/youtubei/v1/";
    private static final String VERSION = "1.20250101.01.00";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    // What the parser reads. YouTube leaves out the rest (mostly menus), which is 80 to 90 % of an answer and of the
    // time an old phone needs for it.
    private static final String TARGETS = "navigationEndpoint(browseEndpoint(browseId,params,"
            + "browseEndpointContextSupportedConfigs),watchEndpoint(videoId,watchEndpointMusicSupportedConfigs))";
    private static final String TEXT = "(runs(text," + TARGETS + "))";
    private static final String ROW = "musicResponsiveListItemRenderer(playlistItemData," + TARGETS
            + ",flexColumns(musicResponsiveListItemFlexColumnRenderer(text" + TEXT + "))"
            + ",fixedColumns(musicResponsiveListItemFixedColumnRenderer(text" + TEXT + "))"
            + ",thumbnail(musicThumbnailRenderer(thumbnail(thumbnails(url))))"
            + ",overlay(musicItemThumbnailOverlayRenderer(content(musicPlayButtonRenderer(playNavigationEndpoint("
            + "watchEndpoint(videoId,watchEndpointMusicSupportedConfigs)))))))";
    private static final String SEARCH_FIELDS = "&fields=contents(tabbedSearchResultsRenderer(tabs(tabRenderer(content("
            + "sectionListRenderer(contents(musicShelfRenderer(title(runs(text)),continuations,contents(" + ROW
            + ")),itemSectionRenderer(contents(" + ROW + ")),musicCardShelfRenderer(header,title,subtitle,thumbnail,"
            + "onTap,contents(" + ROW + ")))))))))";
    private static final String SONG = "playlistPanelVideoRenderer(videoId,title(runs(text)),lengthText(runs(text)),"
            + "longBylineText" + TEXT + ",thumbnail(thumbnails(url))," + TARGETS + ")";
    private static final String NEXT_FIELDS = "&fields=contents(singleColumnMusicWatchNextResultsRenderer(tabbedRenderer("
            + "watchNextTabbedResultsRenderer(tabs(tabRenderer(content(musicQueueRenderer(content(playlistPanelRenderer("
            + "playlistId,contents(" + SONG + ",playlistPanelVideoWrapperRenderer(primaryRenderer(" + SONG
            + ")))))))))))))";
    private static final String CARD = "musicTwoRowItemRenderer(title" + TEXT + ",subtitle" + TEXT + ",navigationEndpoint("
            + "browseEndpoint(browseId,params,browseEndpointContextSupportedConfigs),watchEndpoint(videoId,"
            + "watchEndpointMusicSupportedConfigs),watchPlaylistEndpoint(playlistId,params))"
            + ",thumbnailRenderer(musicThumbnailRenderer(thumbnail(thumbnails(url)))))";
    private static final String TILE = "musicNavigationButtonRenderer(buttonText(runs(text)),clickCommand(browseEndpoint("
            + "browseId,params)),solid)";
    private static final String ENTRIES = "(" + CARD + "," + ROW + "," + TILE + ")";
    private static final String SHELVES = "musicCarouselShelfRenderer(header(musicCarouselShelfBasicHeaderRenderer(title"
            + TEXT + ",moreContentButton(buttonRenderer(" + TARGETS + ")))),contents" + ENTRIES + "),gridRenderer(header("
            + "gridHeaderRenderer(title(runs(text)))),items(" + CARD + "," + TILE + ")),musicShelfRenderer(title(runs(text)),"
            + "contents(" + ROW + "))";
    private static final String LIST_FIELDS = "&fields=contents(singleColumnBrowseResultsRenderer(tabs(tabRenderer(content("
            + "sectionListRenderer(contents(" + SHELVES + ")))))))";
    private final Web web;
    private final String language;
    private final String region;
    private String visitor = "";
    private long visitorAt;
    /** YouTube refuses an address that asks too often; asking on would only make that last longer. */
    private static final long PAUSE_MS = 60000;
    private volatile long pausedUntil;

    YouTube(Web web, String language, String region) {
        this.web = web;
        this.language = language;
        this.region = region;
    }

    /** One kind of results, or the best of every kind when {@code filter} is {@link #ALL}. */
    Page search(String query, String filter) throws IOException {
        return Parser.page(post("search", body("query", query, "params", filter), SEARCH_FIELDS), ALL.equals(filter));
    }

    Page browse(String browseId, String params) throws IOException {
        return Parser.page(post("browse", body("browseId", browseId, "params", params)), false);
    }

    /** A page with nothing but lists, such as that of a genre. The whole answer has up to 3 MB. */
    Page lists(String browseId, String params) throws IOException {
        return Parser.page(post("browse", body("browseId", browseId, "params", params), LIST_FIELDS), false);
    }

    /** The next part of a list that {@link Page.Section#continuation} ended. */
    Page.Section more(Page.Section s, boolean search) throws IOException {
        String endpoint = search ? "search" : "browse";
        JSONObject root = s.legacyContinuation
                ? post(endpoint, new JSONObject(), "&ctoken=" + s.continuation + "&continuation=" + s.continuation
                        + "&type=next")
                : post(endpoint, body("continuation", s.continuation));
        return Parser.continuationSection(root, false);
    }

    /** The queue YouTube would play: a song alone, its radio (playlist RDAMVM + id) or a playlist. */
    Parser.Watch next(String videoId, String playlistId) throws IOException {
        JSONObject b = body("videoId", videoId, "playlistId", playlistId);
        try {
            b.put("isAudioOnly", true).put("enablePersistentPlaylistPanel", true);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return Parser.watch(post("next", b, NEXT_FIELDS));
    }

    private static JSONObject body(String... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) {
                if (pairs[i + 1] != null && pairs[i + 1].length() > 0) {
                    o.put(pairs[i], pairs[i + 1]);
                }
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    private JSONObject post(String endpoint, JSONObject body) throws IOException {
        return post(endpoint, body, "");
    }

    private JSONObject post(String endpoint, JSONObject body, String query) throws IOException {
        if (System.currentTimeMillis() < pausedUntil) {
            throw new IOException("YouTube asked for a pause");
        }
        String v = visitor(false);
        Map<String, String> h = new HashMap<String, String>();
        h.put("User-Agent", UA);
        h.put("Origin", "https://music.youtube.com");
        h.put("X-YouTube-Client-Name", "67");
        h.put("X-YouTube-Client-Version", VERSION);
        if (v.length() > 0) {
            h.put("X-Goog-Visitor-Id", v);
        }
        try {
            return call(BASE + endpoint + "?prettyPrint=false" + query, body, h, v, new JSONObject());
        } catch (Web.Refused e) {
            pausedUntil = System.currentTimeMillis() + PAUSE_MS;
            throw e;
        }
    }

    /** Adds the client context and posts. */
    private JSONObject call(String url, JSONObject body, Map<String, String> headers, String visitorData,
            JSONObject client) throws IOException {
        try {
            if (!client.has("clientName")) {
                client.put("clientName", "WEB_REMIX").put("clientVersion", VERSION);
            }
            client.put("hl", language).put("gl", region);
            if (visitorData.length() > 0) {
                client.put("visitorData", visitorData);
            }
            body.put("context", new JSONObject().put("client", client));
            return new JSONObject(web.postJson(url, body.toString(), headers));
        } catch (JSONException e) {
            throw new IOException("bad JSON from YouTube");
        }
    }

    /** The anonymous id YouTube wants with player requests; asked for once a day, or anew when {@code fresh}. */
    synchronized String visitor(boolean fresh) {
        if (!fresh && visitor.length() > 0 && System.currentTimeMillis() - visitorAt < 24L * 3600 * 1000) {
            return visitor;
        }
        try {
            Map<String, String> h = new HashMap<String, String>();
            h.put("User-Agent", UA);
            h.put("Origin", "https://music.youtube.com");
            JSONObject c = call(BASE + "visitor_id?prettyPrint=false", new JSONObject(), h, "", new JSONObject())
                    .optJSONObject("responseContext");
            if (c != null && c.optString("visitorData").length() > 0) {
                visitor = c.optString("visitorData");
                visitorAt = System.currentTimeMillis();
            }
        } catch (IOException e) {
            // the music requests work without it
        }
        return visitor;
    }

    /** A "player" answer for one of the app clients: {name, id, version, user agent}. */
    JSONObject player(String videoId, String[] app, JSONObject client, boolean freshVisitor) throws IOException {
        String v = visitor(freshVisitor);
        Map<String, String> h = new HashMap<String, String>();
        h.put("User-Agent", app[3]);
        h.put("X-YouTube-Client-Name", app[1]);
        h.put("X-YouTube-Client-Version", app[2]);
        if (v.length() > 0) {
            h.put("X-Goog-Visitor-Id", v);
        }
        JSONObject b = body("videoId", videoId);
        try {
            b.put("contentCheckOk", true).put("racyCheckOk", true);
            client.put("clientName", app[0]).put("clientVersion", app[2]);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return call("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false", b, h, v, client);
    }
}
