package net.ple.tweaks.musically;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * musical.ly 1.1.2 (2015) revival. The app talks JSON over plain http to {@code www.musical.ly/rest/}. That server is
 * gone, so every call is answered here from public TikTok pages (see {@link TikTok}). The account, follows and likes
 * exist only on the phone. Passwords the app sends are not read, kept or logged.
 */
public final class MusicallyTweak extends AbstractTweak {
    static final String HOST = "www.musical.ly";
    private static final int MAX_DEPTH = 5;
    private static final int MAX_BODY = 64 * 1024;
    private static final int FOLLOWED_PER_PAGE = 3;
    /** A home page with this many videos needs no explore list. */
    private static final int ENOUGH = 5;
    private static final String[] TAGS = {"fyp", "dance", "lipsync", "comedy", "music", "cover", "duet", "transition",
        "pets", "cat", "art", "food", "sports", "football", "gaming", "makeup", "travel", "retro"};

    private static final Pattern TAG = Pattern.compile("#([\\p{L}\\p{N}_]+)");
    private static final int DETAIL_THREADS = 4;
    private static final long DETAIL_WAIT_MS = 6000L;

    private TikTok tiktok;
    private ExecutorService details;
    private Local local;
    private final Object accountLock = new Object();
    private String accountSession;
    private TikTok.Account account;
    private final Object forYouLock = new Object();
    private final Set<String> forYouSeen = new HashSet<String>();
    private final Object followingLock = new Object();
    /** Where the next page of the TikTok following list starts; null when there is none. */
    private String followingCursor = "0";
    private final Set<String> followingSeen = new HashSet<String>();

    @Override
    public void onLoad(final TweakContext ctx) throws Exception {
        super.onLoad(ctx);
        tiktok = new TikTok(ctx.upstream());
        local = new Local(ctx.storage(), ctx.log());
        details = Executors.newFixedThreadPool(DETAIL_THREADS, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable run) {
                Thread t = new Thread(run, "ple-musically-details");
                t.setDaemon(true);
                return t;
            }
        });
        Handler api = new Handler() {
            @Override
            public Response handle(Request r) throws Exception {
                return answer(ctx, r);
            }
        };
        for (String m : new String[] {"GET", "POST", "PUT", "DELETE"}) {
            StringBuilder p = new StringBuilder("/rest");
            for (int i = 1; i <= MAX_DEPTH; i++) {
                p.append("/{s").append(i).append('}');
                ctx.router().route(m, HOST, p.toString(), api);
                ctx.router().route(m, HOST, p + "/", api);
            }
            ctx.router().route(m, HOST, "/login.do", api);
            ctx.router().route(m, HOST, "/logout.do", api);
        }
        ctx.router().get(HOST, "/ple/v/{name}", new Handler() {
            @Override
            public Response handle(Request r) throws Exception {
                return video(ctx, r);
            }
        });
        ctx.router().get(HOST, "/ple/f/{name}", new Handler() {
            @Override
            public Response handle(Request r) throws Exception {
                String url = Media.target(r.pathParam("name"));
                return url == null ? Response.status(404) : stream(tiktok.media(url, r.header("Range")));
            }
        });
        ctx.log().info("musical.ly routes registered");
    }

    @Override
    public void onUnload() throws Exception {
        if (details != null) {
            details.shutdownNow();
        }
        super.onUnload();
    }

    // ---- media ----

    private Response video(TweakContext ctx, Request r) throws Exception {
        String name = r.pathParam("name");
        String id = name.endsWith(".mp4") ? name.substring(0, name.length() - 4) : name;
        if (!isNumber(id)) {
            return Response.status(404);
        }
        String url = local.playUrl(id);
        if (url != null) {
            UpstreamResponse u = tiktok.media(url, r.header("Range"));
            if (u.statusCode() / 100 == 2) {
                return stream(u);
            }
            ctx.log().info("video " + id + ": the link expired (" + u.statusCode() + "), asking for a new one");
            u.close();
            local.forgetPlayUrl(id);
        }
        JSONObject item = tiktok.video(id);
        JSONObject v = item == null ? null : item.optJSONObject("video");
        url = v == null ? null : Translate.playUrl(v);
        if (url == null) {
            ctx.log().info("video " + id + " is gone or has no H.264 file");
            return Response.status(404);
        }
        local.keepPlayUrl(id, url);
        return stream(tiktok.media(url, r.header("Range")));
    }

    private static Response stream(final UpstreamResponse u) throws IOException {
        InputStream body;
        try {
            body = u.body();
        } catch (IOException e) {
            u.close();
            throw e;
        }
        String type = u.header("Content-Type");
        Response r = Response.stream(u.statusCode(), type == null ? "application/octet-stream" : type,
                new FilterInputStream(body) {
                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            u.close();
                        }
                    }
                }, u.contentLength());
        if (u.header("Content-Range") != null) {
            r.header("Content-Range", u.header("Content-Range"));
        }
        return r.header("Accept-Ranges", "bytes").header("Cache-Control", "max-age=86400");
    }

    // ---- API ----

    private Response answer(TweakContext ctx, Request r) {
        String path = r.path();
        try {
            JSONObject out = api(ctx, r, path);
            local.flush();
            Response res = Response.json(200, out.toString());
            if (path.equals("/login.do") || path.equals("/rest/users/register")) {
                // The app keeps this cookie as its proof of being signed in.
                res.header("Set-Cookie", "SLIDER_SHOW_COOKIE=ple; Max-Age=315360000; Path=/");
            }
            return res;
        } catch (Exception e) {
            ctx.log().warn(r.method() + " " + path + " failed", e);
            try {
                return Response.json(200, Translate.fail("PLE", "Could not load this from TikTok. Try again.")
                        .toString());
            } catch (JSONException impossible) {
                return Response.status(500);
            }
        }
    }

    private JSONObject api(TweakContext ctx, Request r, String path) throws Exception {
        if (path.equals("/logout.do")) {
            return Translate.ok("ok");
        }
        if (path.equals("/login.do")) {
            String user = form(r, "username");
            if (user != null) {
                int at = user.indexOf('@');
                local.setMe(cleanHandle(at > 0 ? user.substring(0, at) : user), null);
            }
            return Translate.ok(me(ctx));
        }
        String[] s = path.substring("/rest/".length()).split("/");
        String a = s[0];
        String b = s.length > 1 ? s[1] : "";
        String c = s.length > 2 ? s[2] : "";
        if (a.equals("musicals")) {
            return musicals(ctx, r, b, c);
        }
        if (a.equals("users")) {
            return users(ctx, r, b, c);
        }
        if (a.equals("comments")) {
            if (!"GET".equals(r.method())) {
                return Translate.fail("Comments", "Comments are read-only: they come from TikTok.");
            }
            return comments(r);
        }
        if (a.equals("tags")) {
            if (b.equals("promoted")) {
                JSONArray tags = new JSONArray();
                for (int i = 0; number(r, "pageNo", 1) <= 1 && i < TAGS.length; i++) {
                    tags.put(Translate.tag(TAGS[i]));
                }
                return Translate.ok(Translate.page(tags, 1, TAGS.length, false));
            }
            String tag = r.queryParam("tag");
            return tag == null ? Translate.fail("Tag", "No tag was given.") : Translate.ok(Translate.tag(tag));
        }
        if (a.equals("tracks")) {
            if (b.equals("tags")) {
                return Translate.ok(new JSONArray());
            }
            if (b.equals("find")) {
                String id = r.queryParam("foreignId");
                List<JSONObject> with = isNumber(id) ? local.withTrack(Long.parseLong(id))
                        : Collections.<JSONObject>emptyList();
                return with.isEmpty() ? Translate.fail("Sound", "This sound is not available.")
                        : Translate.ok(with.get(0).getJSONObject("track"));
            }
            return Translate.ok(Translate.page(new JSONArray(), 1, 20, false));
        }
        if (a.equals("config")) {
            String key = String.valueOf(r.queryParam("key"));
            return Translate.ok(new JSONObject().put("itemId", 0).put("itemKey", key)
                    .put("content", key.equals("banners") ? banners(ctx) : key.equals("topUser")
                            ? leaders(explore(ctx, 2, System.currentTimeMillis())) : "").put("regionCode", 0));
        }
        ctx.log().info("not carried: " + r.method() + " " + path);
        return Translate.fail("PLE", "This feature is not available any more.");
    }

    /** The big picture on the search page: the most liked explore video that has a tag. */
    private String banners(TweakContext ctx) throws Exception {
        JSONObject best = null;
        String tag = null;
        JSONArray l = explore(ctx, 1, System.currentTimeMillis());
        for (int i = 0; i < l.length(); i++) {
            JSONObject m = l.getJSONObject(i);
            Matcher t = TAG.matcher(m.optString("caption"));
            if (t.find() && (best == null || m.optLong("likedNum") > best.optLong("likedNum"))) {
                best = m;
                tag = t.group(1);
            }
        }
        JSONArray out = new JSONArray();
        if (best != null) {
            out.put(new JSONObject().put("imageUri", best.optString("thumbnailUri")).put("tag", tag)
                    .put("displayType", 1));
        }
        return out.toString();
    }

    /** The leaderboard: the makers of these videos, ordered by the likes of their best one here. */
    static String leaders(JSONArray videos) throws JSONException {
        List<JSONObject> l = new ArrayList<>(TikTok.objects(videos));
        Collections.sort(l, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject x, JSONObject y) {
                long a = x.optLong("likedNum");
                long b = y.optLong("likedNum");
                return a < b ? 1 : a > b ? -1 : 0;
            }
        });
        Set<String> seen = new HashSet<>();
        JSONArray out = new JSONArray();
        for (JSONObject m : l) {
            JSONObject u = m.getJSONObject("author");
            if (seen.add(u.getString("handle"))) {
                // The app casts the number to Integer, so it has to fit.
                out.put(new JSONObject().put("userId", u.getLong("userId")).put("nickName", u.optString("nickName"))
                        .put("bid", u.getString("handle")).put("icon", u.optString("icon"))
                        .put("musicalLikedNum", (int) Math.min(Integer.MAX_VALUE, m.optLong("likedNum"))));
            }
        }
        return out.toString();
    }

    private JSONObject musicals(TweakContext ctx, Request r, String b, String c) throws Exception {
        String method = r.method();
        int page = number(r, "pageNo", 1);
        int size = number(r, "pageSize", 20);
        if (b.length() == 0) {
            if ("GET".equals(method)) {
                return home(ctx, r.queryParam("indexTime"), size);
            }
            return Translate.fail("Upload", "Uploading is not available.");
        }
        if (b.equals("top")) {
            JSONArray l = explore(ctx, 1, System.currentTimeMillis());
            return Translate.ok(Translate.page(l, 1, Math.max(size, l.length()), false));
        }
        if (b.equals("recent")) {
            return Translate.ok(explore(ctx, 2, System.currentTimeMillis()));
        }
        if (b.equals("unreadCount")) {
            return Translate.ok(0);
        }
        if (b.equals("bytag")) {
            String tag = r.queryParam("tag");
            JSONArray l = tag == null || page > 1 ? new JSONArray()
                    : embedded(tiktok.tagVideos(tag.startsWith("#") ? tag.substring(1) : tag), ctx);
            return Translate.ok(Translate.page(l, page, size, false));
        }
        if (b.equals("bytrack")) {
            String id = r.queryParam("trackId");
            JSONArray l = page > 1 || !isNumber(id) ? new JSONArray()
                    : new JSONArray(local.withTrack(Long.parseLong(id)));
            return Translate.ok(Translate.page(l, page, size, false));
        }
        if (b.equals("liked") || b.equals("owned")) {
            String h = userParam(r);
            boolean mine = h == null || h.equals(local.me());
            JSONArray l = new JSONArray();
            if (page <= 1 && b.equals("liked") && mine) {
                l = local.liked();
            } else if (page <= 1 && b.equals("owned")) {
                TikTok.Account own = mine ? account(ctx) : null;
                String of = own != null ? own.name : mine ? null : h;
                l = of == null ? l : embedded(tiktok.creatorVideos(of), ctx);
            }
            return Translate.ok(Translate.page(l, page, Math.max(size, l.length()), false));
        }
        if (isNumber(b)) {
            if (c.equals("like")) {
                boolean on = !"DELETE".equals(method);
                boolean was = local.likes(b);
                local.like(b, on);
                JSONObject m = local.video(b);
                long n = m == null ? 0 : m.optLong("likedNum");
                if (m != null && on != was) {
                    n = Math.max(0, n + (on ? 1 : -1));
                    m.put("likedNum", n);
                }
                return Translate.ok(n);
            }
            if (c.length() == 0 && "GET".equals(method)) {
                JSONObject m = local.video(b);
                if (m == null || m.optLong("likedNum") == 0) {
                    JSONObject item = tiktok.video(b);
                    JSONObject fresh = item == null ? null : keep(item, System.currentTimeMillis());
                    m = fresh != null ? fresh : m;
                }
                return m == null ? Translate.fail("Video", "This video is gone.") : Translate.ok(m);
            }
        }
        ctx.log().info("not carried: " + method + " " + r.path());
        return "GET".equals(method) ? Translate.ok(Translate.page(new JSONArray(), page, size, false))
                : Translate.fail("PLE", "This feature is not available any more.");
    }

    /** The home feed: newest videos of a few followed creators, then today's explore list. */
    private JSONObject home(TweakContext ctx, String indexTime, int size) throws Exception {
        long before = System.currentTimeMillis();
        boolean first = !isNumber(indexTime) || Long.parseLong(indexTime) > before - 5000L;
        if (!first) {
            before = Long.parseLong(indexTime);
        }
        JSONArray out = new JSONArray();
        if (first) {
            List<String> who = new ArrayList<String>(local.follows());
            Collections.shuffle(who);
            for (int i = 0; i < who.size() && i < FOLLOWED_PER_PAGE; i++) {
                try {
                    JSONArray l = embedded(tiktok.creatorVideos(who.get(i)), ctx);
                    for (int k = 0; k < l.length() && k < 3; k++) {
                        out.put(l.getJSONObject(k));
                    }
                } catch (Exception e) {
                    ctx.log().warn("could not load a followed creator", e);
                }
            }
        }
        String session = session(ctx);
        TikTok.Account who = account(ctx);
        if (who != null) {
            if ("for_you".equals(ctx.settings().getString("home_feed"))) {
                forYou(ctx, session, who, first, before, out);
            }
            if (out.length() < ENOUGH) {
                following(ctx, session, who, first, before, out);
            }
        } else if (session == null && ctx.settings().isSet("session_cookie")) {
            ctx.log().warn("the TikTok session cookie setting does not hold a session id");
        }
        JSONArray more = out.length() >= ENOUGH ? new JSONArray() : explore(ctx, 1, before);
        for (int i = 0; i < more.length(); i++) {
            out.put(more.getJSONObject(i));
        }
        // The app sorts by indexTime and asks for the next page with the oldest one.
        for (int i = 0; i < out.length(); i++) {
            out.getJSONObject(i).put("indexTime", before - 1000L * (i + 1));
        }
        return Translate.ok(Translate.page(out, 1, Math.max(size, out.length()), true));
    }

    /** Adds the next videos of the user's "For You" list; a refusal leaves the list as it is. */
    private void forYou(TweakContext ctx, String session, TikTok.Account who, boolean first, long before,
            JSONArray out) {
        synchronized (forYouLock) {
            if (first) {
                forYouSeen.clear();
            }
            try {
                for (int i = 0; i < 2 && out.length() < ENOUGH; i++) {
                    JSONObject page = tiktok.forYou(session, who, local.device(), forYouSeen.isEmpty());
                    int fresh = 0;
                    int kept = 0;
                    JSONArray items = page.optJSONArray("itemList");
                    for (JSONObject item : TikTok.objects(items == null ? new JSONArray() : items)) {
                        if (forYouSeen.add(item.optString("id"))) {
                            fresh++;
                            kept += putListed(item, before, out) ? 1 : 0;
                        }
                    }
                    ctx.log().info("TikTok For You: " + fresh + " new videos, " + kept + " usable");
                    if (fresh == 0) {
                        return;
                    }
                }
            } catch (Exception e) {
                ctx.log().warn("could not load the TikTok For You list", e);
            }
        }
    }

    /** Adds one video of a signed-in list, unless the old app cannot show it. */
    private boolean putListed(JSONObject item, long before, JSONArray out) throws JSONException {
        JSONObject m = keep(item, before);
        if (m == null) {
            return false;
        }
        // The links of these lists only work with the session cookie, which the video servers do not get, so playing
        // asks the video's own page for a link.
        local.forgetPlayUrl(item.optString("id"));
        out.put(m);
        return true;
    }

    /** Adds the next videos of the accounts the user follows on TikTok; a refused session leaves the list as it is. */
    private void following(TweakContext ctx, String session, TikTok.Account who, boolean first, long before,
            JSONArray out) {
        synchronized (followingLock) {
            if (first) {
                followingCursor = "0";
                followingSeen.clear();
            }
            try {
                // Long videos and photo posts are left out, so one page can be nearly empty.
                for (int i = 0; i < 2 && followingCursor != null && out.length() < ENOUGH; i++) {
                    JSONObject page = tiktok.following(session, who, local.device(), followingCursor,
                            followingSeen.isEmpty());
                    JSONArray items = page.optJSONArray("itemList");
                    int kept = 0;
                    int fresh = 0;
                    for (JSONObject item : TikTok.objects(items == null ? new JSONArray() : items)) {
                        if (!followingSeen.add(item.optString("id"))) {
                            continue;
                        }
                        fresh++;
                        kept += putListed(item, before, out) ? 1 : 0;
                    }
                    String next = fresh == 0 ? null : TikTok.next(page, followingCursor);
                    ctx.log().info("TikTok following: " + fresh + " new videos, " + kept + " usable, "
                            + (next == null ? "no more" : next.equals(followingCursor) ? "more, same position"
                            : "more, new position"));
                    followingCursor = next;
                }
            } catch (Exception e) {
                ctx.log().warn("could not load the TikTok following list; the cookie may have expired", e);
                followingCursor = null;
            }
        }
    }

    private JSONArray explore(TweakContext ctx, int lists, long before) throws Exception {
        JSONArray out = new JSONArray();
        IOException last = null;
        // A list can be short after filtering, so ask again from another category.
        for (int i = 0; i < lists + 1 && out.length() < 8 * lists; i++) {
            int category = i == 0 ? TikTok.CATEGORIES[0]
                    : TikTok.CATEGORIES[1 + (int) (Math.random() * (TikTok.CATEGORIES.length - 1))];
            try {
                for (JSONObject item : TikTok.objects(tiktok.explore(category))) {
                    JSONObject m = keep(item, before - 1000L * (out.length() + 1));
                    if (m != null) {
                        out.put(m);
                    }
                }
            } catch (IOException e) {
                last = e;
            }
        }
        if (out.length() == 0) {
            throw last != null ? last : new IOException("the explore list is empty");
        }
        return out;
    }

    private JSONObject keep(JSONObject item, long indexTime) throws JSONException {
        String id = item.optString("id");
        JSONObject author = item.optJSONObject("author");
        String handle = author == null ? "" : author.optString("uniqueId");
        if (!isNumber(id) || handle.length() == 0) {
            return null;
        }
        JSONObject m = Translate.musical(item, indexTime, local.likes(id), local.follows(handle));
        if (m != null) {
            local.sawPerson(m.getJSONObject("author"));
            local.saw(m, Translate.playUrl(item.getJSONObject("video")));
        }
        return m;
    }

    /**
     * The videos of an embed page. That page has no counters, sounds or pictures of the authors, so each video is also
     * looked up on its own page; what does not arrive in time is shown without them.
     */
    private JSONArray embedded(JSONObject page, final TweakContext ctx) throws Exception {
        JSONObject creator = page.optJSONObject("userInfo");
        JSONArray videos = page.optJSONArray("videoList");
        List<String> ids = new ArrayList<String>();
        List<Callable<Void>> lookups = new ArrayList<Callable<Void>>();
        long now = System.currentTimeMillis();
        for (JSONObject v : TikTok.objects(videos == null ? new JSONArray() : videos)) {
            final String id = v.optString("id");
            String handle = v.optString("authorUniqueId");
            if (!isNumber(id) || handle.length() == 0) {
                continue;
            }
            final long time = now - 1000L * ids.size();
            JSONObject m = Translate.embedded(v, creator, time, local.likes(id), local.follows(handle));
            if (m == null) {
                continue;
            }
            local.sawUser(handle);
            // The codec behind the embed link is not stated, so its link is not kept for playback.
            local.saw(m, null);
            ids.add(id);
            JSONObject known = local.video(id);
            if (known == null || known.optLong("likedNum") == 0) {
                lookups.add(new Callable<Void>() {
                    @Override
                    public Void call() throws Exception {
                        JSONObject item = tiktok.video(id);
                        if (item != null) {
                            keep(item, time);
                        }
                        return null;
                    }
                });
            }
        }
        if (!lookups.isEmpty()) {
            int failed = 0;
            for (Future<Void> f : details.invokeAll(lookups, DETAIL_WAIT_MS, TimeUnit.MILLISECONDS)) {
                try {
                    f.get();
                } catch (CancellationException e) {
                    failed++;
                } catch (ExecutionException e) {
                    failed++;
                }
            }
            if (failed > 0) {
                ctx.log().info(failed + " of " + lookups.size() + " videos are listed without details");
            }
        }
        JSONArray out = new JSONArray();
        for (String id : ids) {
            JSONObject m = local.video(id);
            if (m != null) {
                out.put(m);
            }
        }
        return out;
    }

    private JSONObject comments(Request r) throws Exception {
        String id = r.queryParam("targetKey");
        int page = Math.max(1, number(r, "pageNo", 1));
        int size = Math.max(1, Math.min(50, number(r, "pageSize", 20)));
        JSONArray out = new JSONArray();
        boolean more = false;
        if (isNumber(id)) {
            JSONObject d = tiktok.comments(id, (page - 1) * size, size);
            JSONArray l = d.optJSONArray("comments");
            for (JSONObject c : TikTok.objects(l == null ? new JSONArray() : l)) {
                if (c.optString("text").length() > 0) {
                    JSONObject t = Translate.comment(c, id);
                    local.sawUser(t.getJSONObject("commentBy").optString("handle"));
                    out.put(t);
                }
            }
            more = d.optInt("has_more") == 1;
        }
        return Translate.ok(Translate.page(out, page, size, more));
    }

    private JSONObject users(TweakContext ctx, Request r, String b, String c) throws Exception {
        int page = number(r, "pageNo", 1);
        int size = number(r, "pageSize", 20);
        if (b.equals("me") || b.equals("register") || b.equals("edit")) {
            if (!"GET".equals(r.method())) {
                String json = form(r, "user");
                if (json != null) {
                    JSONObject u = new JSONObject(json);
                    String handle = Translate.first(u, "handle", "nickName");
                    if (handle.length() > 0) {
                        local.setMe(cleanHandle(handle), u.optString("nickName"));
                    }
                }
            }
            return Translate.ok(me(ctx));
        }
        if (b.equals("featured") || b.equals("find")) {
            JSONArray out = new JSONArray();
            String nick = r.queryParam("nick");
            if (page <= 1 && b.equals("find") && nick != null && nick.trim().length() > 0) {
                // TikTok's user search needs a signed-in visitor, so only an exact user name can be found.
                JSONObject u = person(cleanHandle(nick));
                if (u != null) {
                    out.put(u);
                }
            } else if (page <= 1 && b.equals("featured")) {
                JSONArray l = explore(ctx, 1, System.currentTimeMillis());
                for (int i = 0; i < l.length(); i++) {
                    out.put(l.getJSONObject(i).getJSONObject("author"));
                }
            }
            return Translate.ok(Translate.page(out, page, Math.max(size, out.length()), false));
        }
        if (b.equals("findHandle")) {
            JSONObject u = r.queryParam("handle") == null ? null : person(cleanHandle(r.queryParam("handle")));
            return u == null ? Translate.fail("User", "There is no such user.") : Translate.ok(u);
        }
        if (b.equals("follow") && c.length() > 0) {
            String h = local.handle(decode(c));
            if (h == null) {
                return Translate.fail("User", "There is no such user.");
            }
            local.follow(h, true);
            return Translate.ok(local.relation(h));
        }
        if (b.equals("follow")) {
            String body = r.method().equals("GET") ? r.rawQuery() : body(r);
            for (String h : bids(body)) {
                local.follow(h, true);
            }
            return Translate.ok(local.follows().size());
        }
        if (b.equals("unfollow")) {
            String h = local.handle(c.length() > 0 ? decode(c) : String.valueOf(r.queryParam("userId")));
            if (h != null) {
                local.follow(h, false);
            }
            return Translate.ok(true);
        }
        if (b.equals("followlist") || b.equals("fanslist") || b.equals("friendslist") || b.equals("findHandles")
                || b.equals("socialFollowing")) {
            JSONArray out = new JSONArray();
            String h = userParam(r);
            if (b.equals("followlist") && page <= 1 && (h == null || h.equals(local.me()))) {
                for (String f : local.follows()) {
                    out.put(local.relation(f));
                }
            }
            return Translate.ok(Translate.page(out, page, Math.max(size, out.length()), false));
        }
        if (b.equals("listNotifications")) {
            JSONArray out = page > 1 ? new JSONArray() : notices(ctx);
            return Translate.ok(Translate.page(out, page, Math.max(size, out.length()), false));
        }
        if (b.equals("sociallist")) {
            return Translate.ok(new JSONObject());
        }
        if (c.length() == 0 && b.length() > 0 && "GET".equals(r.method()) && !b.equals("duetable")) {
            String h = local.handle(decode(b));
            JSONObject u = h == null ? null : h.equals(local.me()) ? me(ctx) : person(h);
            return u == null ? Translate.fail("User", "There is no such user.") : Translate.ok(u);
        }
        ctx.log().info("not carried: " + r.method() + " " + r.path());
        return Translate.ok(true);
    }

    private JSONObject person(String handle) throws Exception {
        JSONObject info = handle.length() == 0 ? null : tiktok.profile(handle);
        if (info == null) {
            return null;
        }
        JSONObject u = Translate.user(info.getJSONObject("user"), info.optJSONObject("stats"),
                local.follows(info.getJSONObject("user").optString("uniqueId")));
        local.sawPerson(u);
        return u;
    }

    /** The messages page: TikTok's notifications with a session cookie, otherwise nothing. */
    private JSONArray notices(TweakContext ctx) throws Exception {
        JSONArray out = new JSONArray();
        String session = session(ctx);
        if (session == null) {
            return out;
        }
        JSONObject me = new JSONObject().put("userId", Translate.userId(local.me())).put("bid", local.me())
                .put("handle", local.me()).put("nickName", local.nick()).put("icon", "");
        int left = 0;
        for (JSONObject n : TikTok.objects(tiktok.notices(session))) {
            JSONObject o = Translate.notice(n, me);
            if (o == null) {
                left++;
                continue;
            }
            local.sawUser(o.getJSONObject("notifyBy").getString("handle"));
            out.put(o);
        }
        ctx.log().info("TikTok notifications: " + out.length() + " shown, " + left + " of other kinds left out");
        return out;
    }

    private static String session(TweakContext ctx) {
        return TikTok.session(ctx.settings().getString("session_cookie"));
    }

    /** The user's own TikTok account; null without a session cookie or when TikTok refuses it. */
    private TikTok.Account account(TweakContext ctx) {
        String session = session(ctx);
        if (session == null) {
            return null;
        }
        synchronized (accountLock) {
            if (!session.equals(accountSession)) {
                try {
                    account = tiktok.account(session);
                    accountSession = session;
                } catch (Exception e) {
                    ctx.log().warn("could not read the TikTok account; the cookie may have expired", e);
                    return null;
                }
            }
            return account;
        }
    }

    /**
     * The signed-in user. With a session cookie the profile is the TikTok one, but the number and the name the app
     * signed in with stay: the app looks its own user up by them.
     */
    private JSONObject me(TweakContext ctx) throws JSONException {
        JSONObject u = localMe();
        TikTok.Account own = account(ctx);
        String name = own == null ? null : own.name;
        if (name != null) {
            try {
                JSONObject p = person(name);
                if (p != null) {
                    for (String k : new String[] {"nickName", "icon", "userDesc", "introduction", "verified", "fansNum",
                        "followNum", "likesNum", "musicalNum"}) {
                        if (p.has(k)) {
                            u.put(k, p.get(k));
                        }
                    }
                    u.put("handle", name);
                }
            } catch (Exception e) {
                ctx.log().warn("could not load the profile of the TikTok account", e);
            }
        }
        return u;
    }

    private JSONObject localMe() throws JSONException {
        JSONObject u = new JSONObject().put("uniqueId", local.me()).put("nickname", local.nick());
        int likes = local.liked().length();
        return Translate.user(u, null, false).put("followNum", local.follows().size()).put("fansNum", 0)
                .put("musicalNum", 0).put("likesNum", 0).put("musicalLikedNum", likes)
                .put("email", "").put("handleModified", new Date(0).getTime());
    }

    // ---- request helpers ----

    /** The user a list is for; null when the request names none or one the tweak has not met. */
    private String userParam(Request r) {
        String v = r.queryParam("userId") != null ? r.queryParam("userId") : r.queryParam("handle");
        return v == null || v.length() == 0 ? null : local.handle(v);
    }

    /** User names in a follow call: {@code {"users":[{"bid":".."}]}} or {@code [{"bid":".."}]}, plain or as a form. */
    private List<String> bids(String body) throws Exception {
        List<String> out = new ArrayList<String>();
        String text = body == null ? "" : body.trim();
        if (text.startsWith("users=")) {
            text = decode(text.substring(6));
        }
        JSONArray l = text.startsWith("[") ? new JSONArray(text)
                : text.startsWith("{") ? new JSONObject(text).optJSONArray("users") : null;
        for (int i = 0; l != null && i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            String h = o == null ? l.optString(i) : Translate.first(o, "bid", "handle", "userId");
            h = local.handle(h);
            if (h != null && h.length() > 0) {
                out.add(h);
            }
        }
        return out;
    }

    /** One field of a form or JSON body. Only the named field is looked at, so a password is never touched. */
    static String field(String body, String name) throws Exception {
        String t = body.trim();
        if (t.startsWith("{")) {
            String v = new JSONObject(t).optString(name);
            return v.length() == 0 ? null : v;
        }
        for (String pair : t.split("&")) {
            if (pair.startsWith(name + "=")) {
                return decode(pair.substring(name.length() + 1));
            }
        }
        return null;
    }

    private static String form(Request r, String name) throws Exception {
        return field(body(r), name);
    }

    private static String body(Request r) throws IOException {
        if (r.contentLength() > MAX_BODY) {
            throw new IOException("request body is too large");
        }
        InputStream in = r.body();
        return in == null ? "" : TikTok.read(in);
    }

    private static String decode(String s) throws IOException {
        return URLDecoder.decode(s, "UTF-8");
    }

    /** TikTok user names have only lower-case letters, digits, dots and underscores. */
    static String cleanHandle(String s) {
        String h = s.trim().toLowerCase(Locale.US);
        return h.startsWith("@") ? h.substring(1).replaceAll("[^a-z0-9._]", "") : h.replaceAll("[^a-z0-9._]", "");
    }

    private static int number(Request r, String name, int fallback) {
        String v = r.queryParam(name);
        return v != null && v.length() < 9 && isNumber(v) ? Integer.parseInt(v) : fallback;
    }

    static boolean isNumber(String s) {
        if (s == null || s.length() == 0 || s.length() > 19) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }
}
