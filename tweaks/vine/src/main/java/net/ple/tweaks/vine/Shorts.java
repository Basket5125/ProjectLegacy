package net.ple.tweaks.vine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.Logger;
import net.ple.sdk.UpstreamClient;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** YouTube Shorts in the words of diVine's API, so that {@link Shape} needs to know only one of them. */
final class Shorts {
    static final String LINK = "https://www.youtube.com/shorts/";
    /** Shorts in one page of a list: each costs a request for its author and likes. */
    static final int PAGE = 8;
    /** Longer ones (up to 3 minutes) are left out: Vine loads a whole video before it plays it. */
    private static final int LONGEST = 90;
    private static final String API = "https://www.youtube.com/youtubei/v1/";
    private static final String WEB_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
    private static final String SEARCH_SHORTS = "EgIQCQ==";
    private static final String SEARCH_CHANNELS = "EgIQAg==";
    private static final String TAB_SHORTS = "EgZzaG9ydHPyBgUKA5oBAA==";
    private static final String ABOUT = "playerResponse(videoDetails(title,author,channelId,lengthSeconds,viewCount),"
            + "microformat(playerMicroformatRenderer(likeCount,publishDate))),overlay(reelPlayerOverlayRenderer("
            + "playerOverlay(reelPlayerOverlayViewModel(metapanel,actionBar(reelActionBarViewModel(buttonViewModels("
            + "buttonViewModel(accessibilityText))))))))";
    private static final Pattern VIDEO = Pattern.compile("\"reelWatchEndpoint\":\\s*\\{\"videoId\":\\s*\"([\\w-]{11})\"");
    private static final Pattern MORE = Pattern.compile("\"continuationCommand\":\\s*\\{\"token\":\\s*\"([^\"]+)\"");
    /** On a page with buttons, which have such a token too, only the one at the end of the list goes on. */
    private static final Pattern MORE_ITEMS = Pattern.compile("\"continuationItemRenderer\".{0,900}?" + MORE, Pattern.DOTALL);
    private static final Pattern FACE = Pattern.compile("https://yt3\\.[^\"\\\\]+");
    private static final Pattern COMMENTS = Pattern.compile("([\\d,.]+) comment");
    private static final Pattern COUNT = Pattern.compile("([\\d.,]+)\\s*([KMB]?)");
    private static final Pattern AGO = Pattern.compile("(\\d+) (second|minute|hour|day|week|month|year)");
    private static final long FRESH_MS = 5 * 60 * 1000L;
    private static final long PAUSE_MS = 10 * 60 * 1000L;
    private static final int FILES = 40;
    private static final long MOST_BYTES = 9000000;
    /** Of a picture of 480 points; a larger file gives way to one of 360. */
    private static final long USUAL_BYTES = 5000000;

    /** A list that YouTube gives in pieces. */
    private static final class Feed {
        final long at = System.currentTimeMillis();
        final List<String> ids = new ArrayList<String>();
        String token;
        boolean begun;
    }

    private final UpstreamClient upstream;
    private final Logger log;
    private final File dir;
    private final String region;
    private final Map<String, Feed> feeds = lru(30);
    private final Map<String, JSONObject> videos = lru(400);
    private final Map<String, JSONObject> channels = lru(60);
    private final Map<String, String> commentPages = lru(60);
    private final Map<String, Future<File>> loading = new HashMap<String, Future<File>>();
    private final ExecutorService asks = pool("vine-shorts", 4);
    private final ExecutorService loads = pool("vine-shorts-file", 3);
    private final ExecutorService halves = pool("vine-shorts-sound", 3);
    private volatile long pausedUntil;
    private String visitor = "";
    private long visitorAt;

    Shorts(UpstreamClient upstream, Logger log, File dir, String region) {
        this.upstream = upstream;
        this.log = log;
        this.dir = dir;
        this.region = region;
    }

    private static ExecutorService pool(final String name, int threads) {
        return Executors.newFixedThreadPool(threads, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name);
                t.setDaemon(true);
                return t;
            }
        });
    }

    private static <V> Map<String, V> lru(final int max) {
        return new LinkedHashMap<String, V>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        };
    }

    void stop() {
        asks.shutdownNow();
        loads.shutdownNow();
        halves.shutdownNow();
    }

    // ------------------------------------------------------------------ lists

    /** What YouTube shows somebody it does not know. {@code list} keeps the lists of several screens apart. */
    List<JSONObject> feed(String list, int page) throws IOException {
        return page("feed:" + list, page);
    }

    List<JSONObject> search(String words, int page) throws IOException {
        return page("search:" + words, page);
    }

    /** The Shorts of a channel, latest first. */
    List<JSONObject> by(String channel, int page) throws IOException {
        return page("channel:" + channel, page);
    }

    /** The Shorts of several channels in turn. */
    List<JSONObject> by(Collection<String> people, int page) throws IOException {
        List<String> all = new ArrayList<String>(people);
        List<List<JSONObject>> lists = new ArrayList<List<JSONObject>>();
        // Two channels a page: each one costs a request, and one for every video.
        int of = (all.size() + 1) / 2;
        int from = (page - 1) % of * 2;
        for (String c : all.subList(from, Math.min(all.size(), from + 2))) {
            lists.add(by(c, (page - 1) / of + 1));
        }
        return inTurn(lists);
    }

    static List<JSONObject> inTurn(List<List<JSONObject>> lists) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        boolean any = true;
        for (int i = 0; any; i++) {
            any = false;
            for (List<JSONObject> l : lists) {
                if (i < l.size()) {
                    out.add(l.get(i));
                    any = true;
                }
            }
        }
        return out;
    }

    private List<JSONObject> page(String key, int page) throws IOException {
        Feed f;
        synchronized (feeds) {
            f = feeds.get(key);
            if (f == null || page == 1 && System.currentTimeMillis() - f.at > FRESH_MS) {
                f = new Feed();
                feeds.put(key, f);
            }
        }
        List<String> ids;
        synchronized (f) {
            int end = page * PAGE;
            for (int i = 0; i < 6 && f.ids.size() < end && (!f.begun || f.token != null); i++) {
                more(key, f);
            }
            int from = Math.min(f.ids.size(), end - PAGE);
            ids = new ArrayList<String>(f.ids.subList(from, Math.min(f.ids.size(), end)));
        }
        List<Future<JSONObject>> running = new ArrayList<Future<JSONObject>>();
        for (final String id : ids) {
            running.add(asks.submit(new Callable<JSONObject>() {
                @Override
                public JSONObject call() throws IOException {
                    return byId(id);
                }
            }));
        }
        List<JSONObject> out = new ArrayList<JSONObject>();
        IOException problem = null;
        for (Future<JSONObject> r : running) {
            try {
                JSONObject v = r.get(20, TimeUnit.SECONDS);
                if (v != null && v.optInt("seconds") <= LONGEST) {
                    out.add(v);
                }
            } catch (ExecutionException e) {
                problem = new IOException(String.valueOf(e.getCause().getMessage()));
            } catch (TimeoutException e) {
                problem = new IOException("YouTube is slow");
            } catch (InterruptedException e) {
                throw new IOException("stopped");
            }
        }
        if (out.isEmpty() && problem != null) {
            throw problem;
        }
        return out;
    }

    private void more(String key, Feed f) throws IOException {
        String what = key.substring(key.indexOf(':') + 1);
        String text;
        if (key.startsWith("feed:")) {
            if (f.token == null) {
                f.token = object(post("reel/reel_item_watch", body("inputType", "REEL_WATCH_INPUT_TYPE_SEEDLESS",
                        "params", "CA8%3D"), "sequenceContinuation")).optString("sequenceContinuation", "");
            }
            f.begun = true;
            if (f.token.length() == 0) {
                f.token = null;
                return;
            }
            text = post("reel/reel_watch_sequence", body("sequenceParams", f.token),
                    "entries(command(reelWatchEndpoint(videoId))),continuationEndpoint(continuationCommand(token))");
        } else if (f.token != null) {
            text = post(key.startsWith("search:") ? "search" : "browse", body("continuation", f.token), null);
        } else if (key.startsWith("search:")) {
            text = post("search", body("query", what, "params", SEARCH_SHORTS), null);
        } else {
            text = post("browse", body("browseId", what, "params", TAB_SHORTS), null);
        }
        f.begun = true;
        Set<String> found = new LinkedHashSet<String>(f.ids);
        int before = found.size();
        Matcher m = VIDEO.matcher(text);
        while (m.find()) {
            found.add(m.group(1));
        }
        f.ids.clear();
        f.ids.addAll(found);
        f.token = null;
        m = (key.startsWith("feed:") ? MORE : MORE_ITEMS).matcher(text);
        while (m.find() && found.size() > before) {
            f.token = m.group(1);
        }
    }

    // ------------------------------------------------------------------ one video, one person

    /** A video by YouTube's id, or null. */
    JSONObject byId(String id) throws IOException {
        synchronized (videos) {
            JSONObject v = videos.get(id);
            if (v != null) {
                return v;
            }
        }
        JSONObject v;
        try {
            v = video(id, object(post("reel/reel_item_watch", body("params", "CAUwAg%3D%3D")
                    .put("playerRequest", new JSONObject().put("videoId", id)), ABOUT)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        if (v != null) {
            synchronized (videos) {
                videos.put(id, v);
            }
        }
        return v;
    }

    static JSONObject video(String id, JSONObject answer) throws JSONException {
        JSONObject player = child(answer, "playerResponse");
        JSONObject d = child(player, "videoDetails");
        JSONObject m = child(child(player, "microformat"), "playerMicroformatRenderer");
        if (d.optString("channelId").length() == 0) {
            return null;
        }
        String rest = String.valueOf(answer.opt("overlay")).replace("\\/", "/");
        Matcher face = FACE.matcher(rest);
        Matcher comments = COMMENTS.matcher(rest);
        return new JSONObject().put("id", Ids.fromYouTube(id)).put("pubkey", Ids.fromYouTube(d.optString("channelId")))
                .put("title", d.optString("title")).put("author_name", d.optString("author"))
                .put("author_avatar", face.find() ? face.group().replaceAll("=s\\d+", "=s160") : "")
                .put("video_url", LINK + id).put("thumbnail", "https://i.ytimg.com/vi/" + id + "/frame0.jpg")
                .put("published_at", day(m.optString("publishDate"))).put("loops", d.optLong("viewCount"))
                .put("reactions", m.optLong("likeCount")).put("seconds", d.optInt("lengthSeconds"))
                .put("comments", comments.find() ? count(comments.group(1)) : 0);
    }

    /** A channel as diVine describes a person. */
    JSONObject person(String channel) throws IOException {
        synchronized (channels) {
            JSONObject u = channels.get(channel);
            if (u != null) {
                return u;
            }
        }
        String text = post("browse", body("browseId", channel, "params", TAB_SHORTS),
                "header,metadata(channelMetadataRenderer(title,description,avatar))");
        JSONObject o = child(child(object(text), "metadata"), "channelMetadataRenderer");
        JSONArray faces = child(o, "avatar").optJSONArray("thumbnails");
        JSONObject u = person(channel, o.optString("title"), o.optString("description"),
                faces == null || faces.length() == 0 ? "" : faces.optJSONObject(0).optString("url").replaceAll("=s\\d+", "=s160"),
                before(text, " subscriber"), before(text, " video"));
        synchronized (channels) {
            channels.put(channel, u);
        }
        return u;
    }

    List<JSONObject> searchPeople(String name) throws IOException {
        List<JSONObject> out = new ArrayList<JSONObject>();
        collect(object(post("search", body("query", name, "params", SEARCH_CHANNELS), null)), out);
        return out;
    }

    private static void collect(Object o, List<JSONObject> out) {
        if (o instanceof JSONArray) {
            for (int i = 0; i < ((JSONArray) o).length(); i++) {
                collect(((JSONArray) o).opt(i), out);
            }
        } else if (o instanceof JSONObject) {
            JSONObject c = ((JSONObject) o).optJSONObject("channelRenderer");
            if (c != null) {
                JSONArray faces = child(c, "thumbnail").optJSONArray("thumbnails");
                String face = faces == null || faces.length() == 0 ? "" : faces.optJSONObject(0).optString("url");
                out.add(person(c.optString("channelId"), child(c, "title").optString("simpleText"), "",
                        face.startsWith("//") ? "https:" + face : face, before(c.toString(), " subscriber"), 1));
                return;
            }
            java.util.Iterator<?> keys = ((JSONObject) o).keys();
            while (keys.hasNext()) {
                collect(((JSONObject) o).opt((String) keys.next()), out);
            }
        }
    }

    private static JSONObject person(String channel, String name, String about, String face, long fans, long videos) {
        try {
            return new JSONObject().put("pubkey", Ids.fromYouTube(channel))
                    .put("profile", new JSONObject().put("display_name", name).put("about", about).put("picture", face))
                    .put("social", new JSONObject().put("follower_count", fans))
                    .put("stats", new JSONObject().put("video_count", videos)).put("video_count", videos);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ comments

    /** Comments with the field "person": who wrote it. */
    List<JSONObject> comments(String id, int page) throws IOException {
        String token;
        synchronized (commentPages) {
            token = commentPages.get(id + "/" + page);
        }
        if (token == null) {
            if (page > 1) {
                return new ArrayList<JSONObject>();
            }
            String first = post("next", body("videoId", id), "contents(twoColumnWatchNextResults(results(results("
                    + "contents(itemSectionRenderer(contents(continuationItemRenderer)))))))");
            Matcher m = MORE.matcher(first);
            if (!m.find()) {
                return new ArrayList<JSONObject>(); // Turned off.
            }
            token = m.group(1);
        }
        String text = post("next", body("continuation", token), "frameworkUpdates(entityBatchUpdate("
                + "mutations(payload(commentEntityPayload(properties(commentId,content(content),publishedTime),author("
                + "channelId,displayName,avatarThumbnailUrl)))))),onResponseReceivedEndpoints");
        JSONArray all = child(child(object(text), "frameworkUpdates"), "entityBatchUpdate").optJSONArray("mutations");
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject c = child(child(all.optJSONObject(i), "payload"), "commentEntityPayload");
            JSONObject who = child(c, "author");
            JSONObject what = child(c, "properties");
            String number = what.optString("commentId");
            if (number.length() < 11 || who.optString("channelId").length() == 0) {
                continue;
            }
            try {
                out.add(new JSONObject().put("id", Ids.fromYouTube(number.substring(0, Math.min(24, number.length()))))
                        .put("pubkey", Ids.fromYouTube(who.optString("channelId")))
                        .put("content", child(what, "content").optString("content"))
                        .put("created_at", ago(what.optString("publishedTime"), System.currentTimeMillis() / 1000))
                        .put("person", person(who.optString("channelId"), who.optString("displayName"), "",
                                who.optString("avatarThumbnailUrl"), 0, 0)));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
        String next = nextComments(object(text));
        if (next != null && !out.isEmpty()) {
            synchronized (commentPages) {
                commentPages.put(id + "/" + (page + 1), next);
            }
        }
        return out;
    }

    /** Whether there is a page of comments after this one, which has been loaded. */
    boolean moreComments(String id, int page) {
        synchronized (commentPages) {
            return commentPages.containsKey(id + "/" + (page + 1));
        }
    }

    /** What asks for the next page of comments, or null. The answers to a comment have such a thing too, deeper inside. */
    static String nextComments(JSONObject answer) {
        String next = null;
        JSONArray parts = answer.optJSONArray("onResponseReceivedEndpoints");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            for (String kind : new String[] {"reloadContinuationItemsCommand", "appendContinuationItemsAction"}) {
                JSONArray items = child(part == null ? new JSONObject() : part, kind).optJSONArray("continuationItems");
                JSONObject last = items == null ? null : items.optJSONObject(items.length() - 1);
                if (last != null && last.has("continuationItemRenderer")) {
                    Matcher m = MORE.matcher(last.toString());
                    next = m.find() ? m.group(1) : next;
                }
            }
        }
        return next;
    }

    // ------------------------------------------------------------------ files

    /** The video as one MP4. Takes a few seconds the first time. */
    File file(final String id) throws IOException {
        final File f = new File(dir, id + ".mp4");
        Future<File> r;
        synchronized (loading) {
            if (f.length() > 0) {
                f.setLastModified(System.currentTimeMillis());
                return f;
            }
            r = loading.get(id);
            if (r == null) {
                r = loads.submit(new Callable<File>() {
                    @Override
                    public File call() throws IOException {
                        try {
                            load(id, f);
                            return f;
                        } finally {
                            synchronized (loading) {
                                loading.remove(id);
                            }
                        }
                    }
                });
                // It may be over already.
                if (!r.isDone()) {
                    loading.put(id, r);
                }
            }
        }
        try {
            return r.get(27, TimeUnit.SECONDS); // PLE gives an answer 30 seconds; the next try finds the file.
        } catch (ExecutionException e) {
            throw new IOException(String.valueOf(e.getCause()));
        } catch (TimeoutException e) {
            throw new IOException("the video is still on its way");
        } catch (InterruptedException e) {
            throw new IOException("stopped");
        }
    }

    private void load(String id, File to) throws IOException {
        long start = System.currentTimeMillis();
        JSONObject data = child(player(id), "streamingData");
        JSONArray formats = data.optJSONArray("adaptiveFormats");
        JSONObject sharp = pick(formats, USUAL_BYTES, 135);
        final JSONObject video = sharp != null ? sharp : pick(formats, MOST_BYTES, 134, 133, 160);
        final JSONObject audio = pick(formats, MOST_BYTES, 140, 139);
        if (video == null || audio == null) {
            throw new IOException("YouTube has no file of " + id + " that fits");
        }
        dir.mkdirs();
        final File picture = new File(dir, id + ".v");
        final File sound = new File(dir, id + ".a");
        File made = new File(dir, id + ".new");
        try {
            Future<Void> other = halves.submit(new Callable<Void>() {
                @Override
                public Void call() throws IOException {
                    save(audio.optString("url"), sound);
                    return null;
                }
            });
            save(video.optString("url"), picture);
            try {
                other.get();
            } catch (ExecutionException e) {
                throw new IOException(String.valueOf(e.getCause()));
            } catch (InterruptedException e) {
                throw new IOException("stopped");
            }
            Remux.join(picture, sound, made);
            if (!made.renameTo(to)) {
                throw new IOException("cannot keep the video");
            }
        } finally {
            picture.delete();
            sound.delete();
            made.delete();
        }
        log.debug("Short " + id + ": " + to.length() / 1024 + " KB in " + (System.currentTimeMillis() - start) + " ms");
        tidy();
    }

    private void tidy() {
        File[] all = dir.listFiles();
        if (all == null || all.length <= FILES) {
            return;
        }
        final Map<File, Long> used = new HashMap<File, Long>();
        for (File f : all) {
            used.put(f, f.lastModified());
        }
        Arrays.sort(all, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return used.get(b).compareTo(used.get(a));
            }
        });
        for (int i = FILES; i < all.length; i++) {
            if (all[i].getName().endsWith(".mp4")) {
                all[i].delete();
            }
        }
    }

    /** The first of the wanted formats that is not too large. */
    static JSONObject pick(JSONArray formats, long most, int... wanted) {
        for (int itag : wanted) {
            JSONObject best = null;
            for (int i = 0; formats != null && i < formats.length(); i++) {
                JSONObject f = formats.optJSONObject(i);
                JSONObject track = f.optJSONObject("audioTrack");
                if (f.optInt("itag") == itag && f.optString("url").length() > 0 && f.optLong("contentLength") <= most
                        && (best == null || track != null && track.optBoolean("audioIsDefault"))) {
                    best = f; // Not a dubbed voice, if there are several.
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    private void save(String url, File to) throws IOException {
        UpstreamResponse r = upstream.execute(UpstreamRequest.get(url).header("User-Agent", "Mozilla/5.0")
                .header("Range", "bytes=0-"));
        try {
            if (r.statusCode() != 200 && r.statusCode() != 206) {
                throw new IOException("YouTube's file: " + r.statusCode());
            }
            FileOutputStream o = new FileOutputStream(to);
            try {
                InputStream in = r.body();
                byte[] b = new byte[32768];
                for (int n = in.read(b); n >= 0; n = in.read(b)) {
                    o.write(b, 0, n);
                }
            } finally {
                o.close();
            }
        } finally {
            r.close();
        }
    }

    /** The VISIONOS client gets addresses that work to the end without a token. */
    private JSONObject player(String id) throws IOException {
        JSONObject a = null;
        for (int i = 0; i < 2; i++) {
            String v = visitor(i > 0);
            try {
                JSONObject client = new JSONObject().put("clientName", "VISIONOS").put("clientVersion", "0.1")
                        .put("hl", "en").put("gl", region).put("visitorData", v);
                a = object(call("player", body("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true), client,
                        "Mozilla/5.0", "playabilityStatus(status,reason),streamingData(adaptiveFormats(itag,url,contentLength,"
                        + "audioTrack(audioIsDefault)))"));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            if ("OK".equals(child(a, "playabilityStatus").optString("status"))) {
                return a;
            }
        }
        JSONObject why = child(a, "playabilityStatus");
        if (why.optString("reason").contains("not a bot")) {
            pausedUntil = System.currentTimeMillis() + PAUSE_MS;
        }
        throw new IOException("YouTube: " + why.optString("reason", why.optString("status")));
    }

    private synchronized String visitor(boolean fresh) throws IOException {
        if (fresh || visitor.length() == 0 || System.currentTimeMillis() - visitorAt > 24 * 3600 * 1000L) {
            visitor = child(object(post("visitor_id", new JSONObject(), null)), "responseContext").optString("visitorData");
            visitorAt = System.currentTimeMillis();
        }
        return visitor;
    }

    // ------------------------------------------------------------------ YouTube

    private String post(String endpoint, JSONObject body, String fields) throws IOException {
        try {
            return call(endpoint, body, new JSONObject().put("clientName", "WEB").put("clientVersion", "2.20260620.01.00")
                    .put("hl", "en").put("gl", region), WEB_AGENT, fields);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private String call(String endpoint, JSONObject body, JSONObject client, String agent, String fields)
            throws IOException, JSONException {
        if (System.currentTimeMillis() < pausedUntil) {
            throw new IOException("YouTube asked for a pause");
        }
        body.put("context", new JSONObject().put("client", client));
        UpstreamRequest q = UpstreamRequest.postJson(API + endpoint + "?prettyPrint=false"
                + (fields == null ? "" : "&fields=" + Divine.encode(fields)), body.toString()).header("User-Agent", agent);
        if (client.optString("visitorData").length() > 0) {
            q.header("X-Goog-Visitor-Id", client.optString("visitorData"));
        }
        UpstreamResponse r = upstream.execute(q);
        try {
            if (r.statusCode() == 403 || r.statusCode() == 429) {
                pausedUntil = System.currentTimeMillis() + PAUSE_MS;
            }
            if (r.statusCode() != 200) {
                throw new IOException("YouTube answers " + r.statusCode() + " to " + endpoint);
            }
            return r.bodyAsString();
        } finally {
            r.close();
        }
    }

    private static JSONObject body(String... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) {
                o.put(pairs[i], pairs[i + 1]);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    private static JSONObject object(String text) throws IOException {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException("YouTube's answer is not JSON");
        }
    }

    private static JSONObject child(JSONObject o, String name) {
        JSONObject c = o == null ? null : o.optJSONObject(name);
        return c == null ? new JSONObject() : c;
    }

    // ------------------------------------------------------------------ numbers in words

    /** The number in front of a word: 90900 for "90.9K subscribers". */
    static long before(String text, String word) {
        Matcher m = Pattern.compile("\"([\\d.,]+[KMB]?)" + word).matcher(text);
        return m.find() ? count(m.group(1)) : 0;
    }

    static long count(String s) {
        Matcher m = COUNT.matcher(s);
        if (!m.find()) {
            return 0;
        }
        String unit = m.group(2);
        try {
            return Math.round(Double.parseDouble(m.group(1).replace(",", ""))
                    * ("K".equals(unit) ? 1e3 : "M".equals(unit) ? 1e6 : "B".equals(unit) ? 1e9 : 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Seconds of a date such as 2026-11-27T02:01:22-08:00; the hours do not matter. */
    static long day(String date) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(date).getTime() / 1000;
        } catch (java.text.ParseException e) {
            return 0;
        }
    }

    static long ago(String words, long now) {
        Matcher m = AGO.matcher(words);
        if (!m.find()) {
            return now;
        }
        String unit = m.group(2);
        long one = "second".equals(unit) ? 1 : "minute".equals(unit) ? 60 : "hour".equals(unit) ? 3600
                : "day".equals(unit) ? 86400 : "week".equals(unit) ? 604800 : "month".equals(unit) ? 2592000 : 31536000;
        return now - Long.parseLong(m.group(1)) * one;
    }
}
