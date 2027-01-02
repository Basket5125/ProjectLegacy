package net.ple.tweaks.vine;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.ple.sdk.AbstractTweak;
import net.ple.sdk.Handler;
import net.ple.sdk.Request;
import net.ple.sdk.Response;
import net.ple.sdk.RootAccess;
import net.ple.sdk.TweakContext;
import net.ple.sdk.UpstreamRequest;
import net.ple.sdk.UpstreamResponse;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Vine 2.0.2 with the videos that were saved from Vine. Vine's servers stopped in 2017; PLE answers in their place,
 * and the videos come from diVine, which rebuilt the archive and offers it to other programs through a public API.
 */
public final class VineTweak extends AbstractTweak {
    static final String HOST = "api.vineapp.com";
    static final String SITE = "vine.co";
    private static final String FEATURE = "certificates";
    private static final String PACKAGE = "co.vine.android";
    private static final String MEDIA = "https://media.divine.video/";

    /** A wish that cannot be met; the app shows the text. */
    private static final class Refusal extends Exception {
        private static final long serialVersionUID = 1;

        Refusal(String text) {
            super(text);
        }
    }

    private TweakContext ctx;
    private Ids ids;
    private Order order;
    private Me me;
    private Divine divine;
    private Shorts shorts;
    private Shape shape;
    private Certificates certificates;

    @Override
    public void onLoad(final TweakContext ctx) {
        this.ctx = ctx;
        ids = new Ids(new File(ctx.dataDir(), "ids.txt"));
        order = new Order(new File(ctx.dataDir(), "order.txt"));
        me = new Me(ctx.storage());
        divine = new Divine(ctx.upstream());
        String region = java.util.Locale.getDefault().getCountry();
        shorts = new Shorts(ctx.upstream(), ctx.log(), new File(ctx.dataDir(), "shorts"),
                region.length() == 2 ? region : "US");
        shape = new Shape(ids, me);
        certificates = new Certificates(ctx.dataDir(), ctx.log());
        Handler api = new Handler() {
            @Override
            public Response handle(Request q) throws Exception {
                return api(q);
            }
        };
        StringBuilder pattern = new StringBuilder();
        for (int i = 1; i <= 6; i++) {
            pattern.append("/{p").append(i).append('}');
            for (String method : new String[] {"GET", "POST", "PUT", "DELETE"}) {
                ctx.router().route(method, HOST, pattern.toString(), api);
            }
        }
        ctx.router().get(HOST, "/ple/{kind}/{name}", new Handler() {
            @Override
            public Response handle(Request q) throws Exception {
                return file(q);
            }
        });
        ctx.router().get(SITE, "/explore/android/v3", new Handler() {
            @Override
            public Response handle(Request q) throws Exception {
                List<JSONObject> tags = new ArrayList<JSONObject>();
                try {
                    tags = divine.tags("", 0, 24);
                } catch (IOException e) {
                    ctx.log().info("no tags: " + e);
                }
                return Response.bytes(200, "text/html; charset=utf-8", Explore.page(tags).getBytes("UTF-8"));
            }
        });
    }

    @Override
    public void onEnable() {
        check(true);
    }

    @Override
    public void onDisable() {
        shorts.stop();
        check(false);
    }

    private void check(final boolean open) {
        final RootAccess root = ctx.root(FEATURE);
        final String apk = ctx.installedPackagePath(PACKAGE);
        if (root == null || apk == null) {
            ctx.log().info(apk == null ? "Vine is not installed" : "no root: Vine will not accept PLE");
            return;
        }
        Thread t = new Thread("vine-setup") {
            @Override
            public void run() {
                try {
                    if (!certificates.open(root, apk, open)) {
                        ctx.log().warn("Vine's certificate check could not be changed");
                    }
                } catch (IOException e) {
                    ctx.log().warn("Vine's certificate check: " + e);
                } catch (RuntimeException e) {
                    ctx.log().warn("Vine's certificate check: " + e);
                }
            }
        };
        t.start();
        if (!open) {
            try {
                t.join(20000); // The root access ends with the tweak.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private Response api(Request q) throws JSONException, IOException {
        List<String> p = new ArrayList<String>();
        for (int i = 1; i <= 6 && q.pathParam("p" + i) != null; i++) {
            p.add(q.pathParam("p" + i));
        }
        Object data;
        try {
            data = answer(q, q.method(), p);
        } catch (Refusal e) {
            return Response.json(400, new JSONObject().put("code", 900).put("data", "").put("success", false)
                    .put("error", e.getMessage()).toString());
        }
        return Response.json(new JSONObject().put("code", "").put("data", data).put("success", true)
                .put("error", "").toString());
    }

    private Object answer(Request q, String method, List<String> p) throws JSONException, IOException, Refusal {
        boolean get = "GET".equals(method);
        String first = p.get(0);
        if ("timelines".equals(first) && get) {
            return timeline(q, p);
        }
        if ("users".equals(first)) {
            return users(q, method, p);
        }
        if ("posts".equals(first) && p.size() > 2) {
            return post(q, method, p);
        }
        if ("channels".equals(first) && get) {
            JSONArray out = new JSONArray();
            for (String[] c : Explore.CHANNELS) {
                out.put(new JSONObject().put("channelId", Long.parseLong(c[0])).put("channel", c[1])
                        .put("backgroundColor", c[2]).put("fontColor", "ffffff").put("created", Shape.date(1356998400)));
            }
            return new JSONObject().put("records", out).put("count", out.length()).put("size", out.length())
                    .put("nextPage", 0).put("previousPage", 0);
        }
        if (("search".equals(first) || p.size() > 1 && "search".equals(p.get(1))) && get) {
            return search(q, p);
        }
        if ("editions".equals(first)) {
            return new JSONArray().put(new JSONObject().put("editionId", "us").put("name", "Vine"));
        }
        if ("loops".equals(first)) {
            return new JSONObject().put("nextAfter", 3600);
        }
        if ("conversations".equals(first) && get) {
            return Shape.page(new ArrayList<JSONObject>(), 1, 10, false).put("users", new JSONArray());
        }
        if ("posts".equals(first) || "conversations".equals(first) || "upload".equals(first)) {
            throw new Refusal("Vine's servers are gone: these are the saved videos, and new ones cannot be added.");
        }
        return new JSONObject();
    }

    private static int number(Request q, String name, int otherwise, int most) {
        try {
            return Math.max(1, Math.min(most, Integer.parseInt(q.queryParam(name))));
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    private Object timeline(Request q, List<String> p) throws JSONException, IOException, Refusal {
        int page = number(q, "page", 1, 1000);
        int size = number(q, "size", 20, 50);
        int from = (page - 1) * size;
        String kind = p.size() > 1 ? p.get(1) : "";
        String what = p.size() > 2 ? p.get(2) : "";
        List<JSONObject> v;
        boolean mine = "users".equals(kind) && !"trending".equals(what) && isMe(what);
        if (mine) {
            v = part(me.posts(p.size() > 3 ? "likes" : "revines"), from, size);
        } else if ("users".equals(kind) && p.size() > 3) {
            v = new ArrayList<JSONObject>();
        } else if ("users".equals(kind) && !"trending".equals(what)) {
            String channel = Ids.youTube(person(what));
            if (channel != null) {
                v = shorts.by(channel, page);
                return Shape.page(inOrder("by " + channel, "shorts", page, v), page, size, !v.isEmpty());
            }
            v = divine.by(person(what), from, size);
        } else if ("posts".equals(kind)) {
            JSONObject one = "s".equals(what) && p.size() > 3 ? divine.byShortId(p.get(3)) : find(what);
            if (one == null) {
                throw new Refusal("This video was not saved.");
            }
            List<JSONObject> shown = shape.videos(Arrays.asList(one));
            if (what.matches("[0-9]{1,19}")) {
                shown.get(0).put("postId", Long.parseLong(what)).put("postIdStr", what);
            }
            return Shape.page(shown, 1, 1, false);
        } else {
            return mixed(kind, what, p.size() > 3 && "recent".equals(p.get(3)), page, size);
        }
        // A list without the videos that were taken out is shorter than asked for, and still goes on.
        boolean more = v.size() >= size / 2 + 1 && v.size() > 1;
        JSONObject answer = Shape.page(shape.videos(v), page, size, more);
        if (more && "users".equals(kind) && p.size() == 3 && !"trending".equals(what) && !isMe(what)) {
            // The profile shows the count of this list as the number of posts.
            JSONObject stats = divine.person(person(what)).optJSONObject("stats");
            answer.put("count", Math.max(answer.getLong("count"), stats == null ? 0 : stats.optLong("video_count")));
        }
        return answer;
    }

    /** The lists that can come from Vine's archive, from YouTube Shorts or from both, as set by the user. */
    private Object mixed(String kind, String what, boolean recent, int page, int size) throws JSONException, IOException {
        String source = ctx.settings().getString("source");
        boolean vines = !"shorts".equals(source);
        boolean tube = "shorts".equals(source) || "both".equals(source);
        int some = vines && tube ? Math.min(size, Shorts.PAGE) : size;
        List<List<JSONObject>> lists = new ArrayList<List<JSONObject>>();
        IOException problem = null;
        boolean more = false;
        if (vines) {
            try {
                List<JSONObject> v = vines(kind, what, recent, (page - 1) * some, some);
                // A list without the videos that were taken out is shorter than asked for, and still goes on.
                more = v.size() >= some / 2 + 1 && v.size() > 1;
                lists.add(v);
            } catch (IOException e) {
                problem = e;
            }
        }
        if (tube) {
            try {
                List<JSONObject> v = shorts(kind, what, page);
                more |= !v.isEmpty();
                lists.add(v);
            } catch (IOException e) {
                ctx.log().info("Shorts: " + e.getMessage());
                problem = e;
            }
        }
        if (lists.isEmpty() && problem != null) {
            throw problem;
        }
        List<JSONObject> v = Shorts.inTurn(lists);
        String list = kind + " " + what + (recent ? " recent" : "");
        return Shape.page(tube || order.has(list) ? inOrder(list, source, page, v) : shape.videos(v), page, size, more);
    }

    private List<JSONObject> inOrder(String list, String source, int page, List<JSONObject> v) throws JSONException {
        List<JSONObject> out = shape.videos(v);
        order.number(list, source, page, out, Order.ids(v), System.currentTimeMillis() / 1000 - 1767225600L);
        return out;
    }

    private List<JSONObject> vines(String kind, String what, boolean recent, int from, int size) throws IOException {
        if ("graph".equals(kind)) {
            List<String> follows = follows(false);
            return follows.isEmpty() ? divine.best(from, size) : divine.by(follows, from, size);
        }
        if ("popular".equals(kind)) {
            return divine.popular(from, size);
        }
        if ("users".equals(kind)) {
            return divine.rising(from, size);
        }
        if ("tags".equals(kind)) {
            return divine.tagged(what, from, size);
        }
        if ("channels".equals(kind) && Explore.category(what) != null) {
            return divine.channel(Explore.category(what), recent, from, size);
        }
        return divine.best(from, size);
    }

    private List<JSONObject> shorts(String kind, String what, int page) throws IOException {
        if ("graph".equals(kind) && !follows(true).isEmpty()) {
            return shorts.by(follows(true), page);
        }
        if ("tags".equals(kind)) {
            return shorts.search("#" + what, page);
        }
        if ("channels".equals(kind) && Explore.category(what) != null) {
            return shorts.search("#" + Explore.category(what), page);
        }
        return shorts.feed(kind, page);
    }

    /** Whom the user follows, on YouTube (as names of channels) or on Vine. */
    private List<String> follows(boolean tube) {
        List<String> out = new ArrayList<String>();
        for (String p : me.follows()) {
            String channel = Ids.youTube(p);
            if ((channel != null) == tube) {
                out.add(tube ? channel : p);
            }
        }
        return out;
    }

    private static List<JSONObject> part(List<JSONObject> all, int from, int size) {
        return from >= all.size() ? new ArrayList<JSONObject>() : all.subList(from, Math.min(all.size(), from + size));
    }

    private static boolean isMe(String user) {
        return "me".equals(user) || String.valueOf(Me.ID).equals(user);
    }

    private String person(String number) throws Refusal {
        String hex = null;
        try {
            hex = ids.hex(Long.parseLong(number));
        } catch (NumberFormatException e) {
            // Not one of ours.
        }
        if (hex == null) {
            throw new Refusal("PLE no longer knows this person. Open one of their videos again.");
        }
        return hex;
    }

    /** A video by its number in the app, or null. */
    private JSONObject find(String number) throws IOException {
        long n;
        try {
            n = Long.parseLong(number);
        } catch (NumberFormatException e) {
            return null;
        }
        String hex = order.hex(n) != null ? order.hex(n) : ids.hex(n);
        if (Ids.youTube(hex) != null) {
            return shorts.byId(Ids.youTube(hex));
        }
        return hex != null ? divine.byId(hex) : divine.byShortId(Ids.encode(n));
    }

    private Object post(Request q, String method, List<String> p) throws JSONException, IOException, Refusal {
        String action = p.get(2);
        boolean get = "GET".equals(method);
        if ("complaints".equals(action) || "share".equals(action)) {
            throw new Refusal("Vine's servers are gone; nobody would receive this.");
        }
        if ("comments".equals(action) && !get) {
            throw new Refusal("Comments cannot be added: Vine's servers are gone, and these are the saved videos.");
        }
        JSONObject v = find(p.get(1));
        if (v == null) {
            throw new Refusal("This video was not saved.");
        }
        String id = v.optString("id");
        if ("likes".equals(action) && !get || "repost".equals(action)) {
            boolean on = "POST".equals(method);
            me.keep("likes".equals(action) ? "likes" : "revines", id, on ? v : null);
            long post = p.get(1).matches("[0-9]{1,19}") ? Long.parseLong(p.get(1)) : shape.post(v);
            return new JSONObject().put("likeId", post).put("repostId", post).put("postId", post);
        }
        int page = number(q, "page", 1, 1000);
        int size = number(q, "size", 20, 50);
        int from = (page - 1) * size;
        List<JSONObject> out = new ArrayList<JSONObject>();
        String tube = Ids.youTube(id);
        if ("comments".equals(action) && tube != null) {
            for (JSONObject c : shorts.comments(tube, page)) {
                out.add(shape.comment(c, c.optJSONObject("person")));
            }
            return Shape.page(out, page, size, shorts.moreComments(tube, page));
        }
        if ("comments".equals(action)) {
            List<JSONObject> comments = divine.comments(id, from, size);
            Set<String> who = new LinkedHashSet<String>();
            for (JSONObject c : comments) {
                who.add(c.optString("pubkey"));
            }
            Map<String, JSONObject> people = divine.people(who);
            for (JSONObject c : comments) {
                out.add(shape.comment(c, people.get(c.optString("pubkey"))));
            }
            return Shape.page(out, page, size, comments.size() >= size);
        }
        if ("likes".equals(action)) {
            if (page == 1 && me.has("likes", id)) {
                out.add(shape.self().put("likeId", 1).put("created", Shape.date(System.currentTimeMillis() / 1000))
                        .put("user", shape.self()));
            }
            List<String> who = tube != null ? new ArrayList<String>() : divine.likers(id, from, size);
            Map<String, JSONObject> people = divine.people(who);
            for (String w : who) {
                JSONObject u = shape.person(w, people.get(w));
                out.add(new JSONObject(u.toString()).put("likeId", u.optLong("userId"))
                        .put("created", Shape.date(v.optLong("published_at"))).put("user", u));
            }
            return Shape.page(out, page, size, who.size() >= size);
        }
        return Shape.page(out, 1, size, false);
    }

    private Object users(Request q, String method, List<String> p) throws JSONException, IOException, Refusal {
        boolean get = "GET".equals(method);
        String who = p.size() > 1 ? p.get(1) : "";
        String what = p.size() > 2 ? p.get(2) : "";
        if ("search".equals(who) && get) {
            return search(q, p);
        }
        if (p.size() == 1 || "authenticate".equals(who) || "twitter".equals(who)) {
            if ("POST".equals(method)) {
                signIn(q);
            }
            return new JSONObject().put("key", Me.ID + "-ple").put("userId", Me.ID).put("username", me.name())
                    .put("edition", "us");
        }
        if ("profiles".equals(who)) {
            return profile(what);
        }
        if ("forgotPassword".equals(who)) {
            throw new Refusal("No password is needed: any e-mail address and password sign you in.");
        }
        if ("activityCounts".equals(what) || "activityCounts".equals(who)) {
            return new JSONObject().put("messages", 0).put("notifications", 0);
        }
        if ("pendingNotificationsCount".equals(what)) {
            return 0;
        }
        if ("followers".equals(what) || "following".equals(what)) {
            return follow(q, method, who, what, p);
        }
        if (isMe(who) && p.size() == 2) {
            if ("PUT".equals(method)) {
                Map<String, String> form = Form.read(q);
                for (String field : new String[] {"username", "description", "location", "profileBackground"}) {
                    if (form.get(field) != null) {
                        me.set(field, form.get(field));
                    }
                }
            }
            return shape.self();
        }
        if (get) {
            return p.size() == 2 ? profile(who) : Shape.page(new ArrayList<JSONObject>(), 1, 20, false);
        }
        return new JSONObject();
    }

    /** Any name and password will do; the name is taken from the sign-up form or the e-mail address. */
    private void signIn(Request q) throws IOException {
        Map<String, String> form = Form.read(q);
        String name = form.get("username");
        int at = name == null ? -1 : name.indexOf('@');
        if (at > 0) {
            name = name.substring(0, at);
        }
        if (name != null && name.trim().length() > 0) {
            me.set("username", name.trim());
        }
    }

    private Object profile(String who) throws JSONException, IOException, Refusal {
        if (isMe(who)) {
            return shape.self();
        }
        String hex = person(who);
        String channel = Ids.youTube(hex);
        return shape.person(hex, channel != null ? shorts.person(channel) : divine.person(hex));
    }

    private Object follow(Request q, String method, String who, String what, List<String> p)
            throws JSONException, IOException, Refusal {
        int page = number(q, "page", 1, 1000);
        int size = number(q, "size", 20, 50);
        if ("GET".equals(method)) {
            List<String> all;
            if (isMe(who)) {
                List<String> mine = "following".equals(what) ? me.follows() : new ArrayList<String>();
                int from = Math.min(mine.size(), (page - 1) * size);
                all = mine.subList(from, Math.min(mine.size(), from + size));
            } else if (Ids.youTube(person(who)) != null) {
                all = new ArrayList<String>(); // YouTube does not tell.
            } else {
                all = divine.followers(person(who), "following".equals(what), (page - 1) * size, size);
            }
            Map<String, JSONObject> people = divine.people(all);
            List<JSONObject> out = new ArrayList<JSONObject>();
            for (String h : all) {
                String channel = Ids.youTube(h);
                out.add(shape.person(h, channel != null ? shorts.person(channel) : people.get(h)));
            }
            return Shape.page(out, page, size, all.size() >= size);
        }
        if (!isMe(who) && p.size() == 3) {
            me.follow(person(who), "POST".equals(method));
        }
        return new JSONObject();
    }

    private Object search(Request q, List<String> p) throws JSONException, IOException {
        String words = q.queryParam("q");
        if (words == null) {
            words = p.get(p.size() - 1);
        }
        int page = number(q, "page", 1, 1000);
        int size = number(q, "size", 20, 50);
        int from = (page - 1) * size;
        List<JSONObject> out = new ArrayList<JSONObject>();
        int found;
        if (p.contains("tags")) {
            List<JSONObject> tags = divine.tags(words.startsWith("#") ? words.substring(1) : words, from, size);
            found = tags.size();
            for (JSONObject t : tags) {
                String tag = t.optString("hashtag");
                out.add(new JSONObject().put("tag", tag).put("tagId", Math.abs((long) tag.hashCode()) + 1));
            }
        } else {
            String source = ctx.settings().getString("source");
            List<JSONObject> people = "shorts".equals(source) ? new ArrayList<JSONObject>()
                    : divine.searchPeople(words, from, size);
            found = people.size();
            if (page == 1 && ("shorts".equals(source) || "both".equals(source))) {
                people = Shorts.inTurn(Arrays.asList(people, shorts.searchPeople(words)));
            }
            for (JSONObject u : people) {
                if (u.optLong("video_count") > 0) {
                    out.add(shape.person(u.optString("pubkey"), u));
                }
            }
        }
        return Shape.page(out, page, size, found >= size);
    }

    /** Videos and pictures, straight from diVine's servers. */
    private Response file(Request q) throws IOException {
        String kind = q.pathParam("kind");
        String name = q.pathParam("name");
        int dot = name.lastIndexOf('.');
        name = dot < 0 ? name : name.substring(0, dot);
        if ("short".equals(kind)) {
            return name.matches("[\\w-]{11}") ? kept(shorts.file(name), q.header("Range")) : Response.status(404);
        }
        if ("frame".equals(kind)) {
            return name.matches("[\\w-]{11}") ? frame(name) : Response.status(404);
        }
        String url = "picture".equals(kind) ? Shape.pictureUrl(name)
                : Ids.isHex(name) ? MEDIA + name + ("image".equals(kind) ? ".jpg" : "") : null;
        if (url == null) {
            return Response.status(404);
        }
        UpstreamRequest ask = UpstreamRequest.get(url).header("User-Agent", "PLE-Vine/0.1");
        if (q.header("Range") != null) {
            ask.header("Range", q.header("Range"));
        }
        UpstreamResponse r = ctx.upstream().execute(ask);
        if (r.statusCode() != 200 && r.statusCode() != 206) {
            r.close();
            return Response.status(r.statusCode() == 404 ? 404 : 502);
        }
        String type = "video".equals(kind) ? "video/mp4" : r.header("Content-Type");
        Response out = Response.stream(r.statusCode(), type == null ? "image/jpeg" : type, r.body(), r.contentLength());
        if (r.header("Content-Range") != null) {
            out.header("Content-Range", r.header("Content-Range"));
        }
        return out.header("Accept-Ranges", "bytes").header("Cache-Control", "public, max-age=604800");
    }

    private Response frame(String id) throws IOException {
        for (String name : new String[] {"frame0", "hqdefault"}) {
            UpstreamResponse r = ctx.upstream().execute(UpstreamRequest.get("https://i.ytimg.com/vi/" + id + "/" + name + ".jpg"));
            try {
                if (r.statusCode() == 200) {
                    return Response.bytes(200, "image/jpeg", Frame.square(r.body()))
                            .header("Cache-Control", "public, max-age=604800");
                }
            } finally {
                r.close();
            }
        }
        return Response.status(404);
    }

    private static Response kept(File f, String range) throws IOException {
        long all = f.length();
        long from = 0;
        long to = all - 1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("bytes=(\\d{1,12})-(\\d{0,12})")
                .matcher(range == null ? "" : range);
        boolean part = m.matches();
        if (part) {
            from = Long.parseLong(m.group(1));
            to = m.group(2).length() == 0 ? to : Math.min(to, Long.parseLong(m.group(2)));
            if (from > to) {
                return Response.status(416).header("Content-Range", "bytes */" + all);
            }
        }
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        in.getChannel().position(from);
        // Response ends the stream after this many bytes.
        Response r = Response.stream(part ? 206 : 200, "video/mp4", in, to - from + 1);
        if (part) {
            r.header("Content-Range", "bytes " + from + "-" + to + "/" + all);
        }
        return r.header("Accept-Ranges", "bytes").header("Cache-Control", "public, max-age=604800");
    }
}
