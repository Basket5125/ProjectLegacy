package net.ple.tweaks.ytgdata;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.Iterator;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The account of the phone itself, for a backend that runs inside the YouTube app (YouTubeFix): the token the app
 * got from Play services. YouTube's web client does not take such a token, its TV client does, so the account's
 * requests go out as the TV client, and the lists in the answers are put into the web client's shape.
 */
final class PhoneAccount {

    private static final String TV_VERSION = "7.20260722.16.00";
    /** Marks a continuation that the TV client gave and only it can go on with. */
    private static final String TV_PAGE = "tv:";
    private static final Pattern CHANNEL = Pattern.compile("UC[A-Za-z0-9_-]{22}");

    private PhoneAccount() {
    }

    /** Whether the TV client has to send this request; the others need no account. */
    static boolean takes(String endpoint, JSONObject payload) {
        if (endpoint.equals("browse")) {
            String id = payload.optString("browseId", "");
            return payload.optString("continuation", "").startsWith(TV_PAGE)
                    || id.matches("FE(what_to_watch|subscriptions|history|playlist_aggregation)")
                    || id.startsWith("VL") && InnertubeEndpoint.isAccountPlaylist(id.substring(2));
        }
        return endpoint.equals("guide") || endpoint.startsWith("like/") || endpoint.startsWith("subscription/")
                || endpoint.startsWith("comment/create_comment")
                || endpoint.startsWith("playlist/") || endpoint.equals("browse/edit_playlist")
                || endpoint.equals("account/accounts_list");
    }

    static JSONObject request(String endpoint, JSONObject payload, Config config)
            throws IOException, JSONException {
        String token = YouTubeAuth.phoneToken();
        boolean guide = endpoint.equals("guide");
        JSONObject tv = new JSONObject(payload.toString());
        JSONObject client = InnertubeEndpoint.context(config).getJSONObject("context").getJSONObject("client");
        tv.put("context", new JSONObject().put("client", new JSONObject().put("clientName", "TVHTML5")
                .put("clientVersion", TV_VERSION).put("hl", client.optString("hl", "en"))
                .put("gl", client.optString("gl", "US"))));
        String page = tv.optString("continuation", "");
        if (page.startsWith(TV_PAGE)) tv.put("continuation", page.substring(TV_PAGE.length()));
        if (guide) tv.put("browseId", "FEsubscriptions");
        JSONObject answer = InnertubeEndpoint.request(guide ? "browse" : endpoint, tv, config, null,
                Collections.singletonMap("Authorization", token));
        return guide ? channels(answer) : endpoint.equals("browse") ? lists(answer) : answer;
    }

    /** The account's rating of a video, which the web client only tells a signed-in browser. */
    static final class LikeStatus implements Callable<String> {
        private final String videoId;
        private final Config config;

        LikeStatus(String videoId, Config config) {
            this.videoId = videoId;
            this.config = config;
        }

        @Override
        public String call() {
            try {
                Matcher status = Pattern.compile("\"likeStatus\":\"([A-Z]+)\"").matcher(PhoneAccount.request("next",
                        new JSONObject().put("videoId", videoId), config).toString());
                return status.find() ? status.group(1) : "";
            } catch (Exception e) {
                Log.w("YouTubeAuth", "like status failed: " + e);
                return "";
            }
        }
    }

    /** The TV's subscriptions page has a tab for each channel: the web guide's Subscriptions section. */
    static JSONObject channels(JSONObject tv) throws JSONException {
        JSONArray items = new JSONArray();
        collectTabs(tv, items);
        return new JSONObject().put("guideSubscriptionsSectionRenderer", new JSONObject().put("items", items));
    }

    private static void collectTabs(Object node, JSONArray items) throws JSONException {
        if (node instanceof JSONArray) {
            for (int i = 0; i < ((JSONArray) node).length(); i++) collectTabs(((JSONArray) node).opt(i), items);
        } else if (node instanceof JSONObject) {
            JSONObject tab = ((JSONObject) node).optJSONObject("tabRenderer");
            if (tab != null) {
                String id = channel(tab);
                if (!id.isEmpty()) {
                    items.put(new JSONObject().put("guideEntryRenderer", new JSONObject()
                            .put("title", tab.optString("title", ""))
                            .put("thumbnail", tab.opt("thumbnail"))
                            .put("hasNewContent", tab.has("presentationStyle"))
                            .put("navigationEndpoint", browse(id))));
                }
                return;
            }
            for (Iterator<String> keys = ((JSONObject) node).keys(); keys.hasNext();) {
                collectTabs(((JSONObject) node).opt(keys.next()), items);
            }
        }
    }

    /** The channel id inside a tab's params, "" for a tab that is not a channel. */
    private static String channel(JSONObject tab) {
        JSONObject endpoint = tab.optJSONObject("endpoint");
        JSONObject browse = endpoint == null ? null : endpoint.optJSONObject("browseEndpoint");
        try {
            Matcher id = CHANNEL.matcher(new String(Base64.decode(URLDecoder.decode(
                    browse == null ? "" : browse.optString("params", ""), "UTF-8"), Base64.URL_SAFE), "ISO-8859-1"));
            return id.find() ? id.group() : "";
        } catch (Exception unreadable) {
            return "";
        }
    }

    private static JSONObject browse(String id) throws JSONException {
        return new JSONObject().put("browseEndpoint", new JSONObject().put("browseId", id));
    }

    /** The videos and playlists of a TV page in order, its heading, and the token of its next page. */
    static JSONObject lists(JSONObject tv) throws JSONException {
        JSONArray contents = new JSONArray();
        JSONObject out = new JSONObject();
        collect(tv, "", contents, out);
        return out.put("contents", contents);
    }

    private static void collect(Object node, String name, JSONArray contents, JSONObject out) throws JSONException {
        if (node instanceof JSONArray) {
            for (int i = 0; i < ((JSONArray) node).length(); i++) {
                collect(((JSONArray) node).opt(i), name, contents, out);
            }
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject object = (JSONObject) node;
        if (name.equals("tileRenderer")) {
            JSONObject item = tile(object);
            if (item != null) contents.put(item);
            return;
        }
        if (name.equals("entityMetadataRenderer")) {
            JSONObject owner = new JSONObject();
            String[] texts = texts(object.opt("bylines"));
            out.put("playlistHeaderRenderer", new JSONObject().put("title", object.opt("title"))
                    .put("ownerText", owner.put("simpleText", texts[0])).put("bylines", object.opt("bylines")));
            return;
        }
        for (Iterator<String> keys = object.keys(); keys.hasNext();) {
            String key = keys.next();
            if (!key.equals("continuations")) collect(object.opt(key), key, contents, out);
        }
        JSONArray next = object.optJSONArray("continuations");
        // A row's own token only makes that row longer; the page's is the one the apps scroll with.
        if (next == null || name.startsWith("horizontalList")) return;
        JSONObject data = next.optJSONObject(0) == null ? null : next.optJSONObject(0).optJSONObject("nextContinuationData");
        if (data != null) {
            contents.put(new JSONObject().put("continuationItemRenderer", new JSONObject().put("continuationEndpoint",
                    new JSONObject().put("continuationCommand", new JSONObject()
                            .put("token", TV_PAGE + data.optString("continuation", ""))))));
        }
    }

    /** One TV tile as the web's renderer; null for what the old apps have no place for (Shorts, ads). */
    private static JSONObject tile(JSONObject tile) throws JSONException {
        String type = tile.optString("contentType", "");
        JSONObject metadata = child(child(tile, "metadata"), "tileMetadataRenderer");
        JSONObject header = child(child(tile, "header"), "tileHeaderRenderer");
        String id = tile.optString("contentId", "");
        if (id.isEmpty()) return null;
        if (type.equals("TILE_CONTENT_TYPE_PLAYLIST")) {
            return new JSONObject().put("lockupViewModel", new JSONObject().put("contentId", id)
                    .put("contentType", "LOCKUP_CONTENT_TYPE_PLAYLIST")
                    .put("metadata", new JSONObject().put("lockupMetadataViewModel", new JSONObject()
                            .put("title", new JSONObject().put("content",
                                    InnertubeEndpoint.text(metadata.optJSONObject("title"))))))
                    .put("contentImage", new JSONObject().put("thumbnail", header.opt("thumbnail"))
                            .put("count", new JSONObject().put("text", count(header)))));
        }
        if (!type.equals("TILE_CONTENT_TYPE_VIDEO")) return null;
        String[] texts = texts(metadata.opt("lines"));
        JSONObject video = new JSONObject().put("videoId", id).put("title", metadata.opt("title"))
                .put("thumbnail", header.opt("thumbnail")).put("thumbnailOverlays", header.opt("thumbnailOverlays"))
                .put("shortBylineText", runs(texts[0])).put("viewCountText", runs(texts[1]))
                .put("publishedTimeText", runs(texts[2]));
        JSONArray overlays = header.optJSONArray("thumbnailOverlays");
        for (int i = 0; overlays != null && i < overlays.length(); i++) {
            JSONObject time = child(overlays.optJSONObject(i), "thumbnailOverlayTimeStatusRenderer");
            if ("DEFAULT".equals(time.optString("style"))) video.put("lengthText", time.opt("text"));
        }
        Matcher channel = Pattern.compile("\"browseId\":\"(" + CHANNEL + ")\"").matcher(tile.toString());
        if (channel.find()) video.put("navigationEndpoint", browse(channel.group(1)));
        return new JSONObject().put("playlistVideoRenderer", video);
    }

    private static String count(JSONObject header) {
        JSONArray overlays = header.optJSONArray("thumbnailOverlays");
        for (int i = 0; overlays != null && i < overlays.length(); i++) {
            String text = InnertubeEndpoint.runs(child(child(overlays.optJSONObject(i),
                    "thumbnailOverlayTimeStatusRenderer"), "text"));
            if (!text.isEmpty()) return text;
        }
        return "";
    }

    /** {channel, views, age} of a tile's lines: the views are the text after the play icon. */
    private static String[] texts(Object lines) {
        String[] found = {"", "", ""};
        boolean views = false;
        JSONArray rows = lines instanceof JSONArray ? (JSONArray) lines : new JSONArray();
        for (int i = 0; i < rows.length(); i++) {
            JSONArray items = child(rows.optJSONObject(i), "lineRenderer").optJSONArray("items");
            for (int j = 0; items != null && j < items.length(); j++) {
                JSONObject item = child(items.optJSONObject(j), "lineItemRenderer");
                if (item.has("icon")) views = true;
                String text = InnertubeEndpoint.runs(item.optJSONObject("text")).replace('\u00a0', ' ').trim();
                if (text.isEmpty() || text.equals("•")) continue;
                int place = views ? 1 : found[0].isEmpty() ? 0 : 2;
                views = false;
                if (found[place].isEmpty()) found[place] = text;
            }
        }
        return found;
    }

    private static JSONObject runs(String text) throws JSONException {
        return new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", text)));
    }

    private static JSONObject child(JSONObject parent, String name) {
        JSONObject found = parent == null ? null : parent.optJSONObject(name);
        return found == null ? new JSONObject() : found;
    }
}
