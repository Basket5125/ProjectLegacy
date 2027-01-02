package net.ple.tweaks.ytgdata;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Comments of the YouTube 10.x apps (2015), which read them from the Google+ API on www.googleapis.com:
 * <ul>
 *   <li>{@code GET /plus/v1whitelisted/streams/<watch url>/activities/filtered?maxComments=&pageToken=} - the
 *       comment threads of a video, as a {@code plus#activityFeed};</li>
 *   <li>{@code GET /plus/v1whitelisted/activities/<id>/comments?maxResults=&pageToken=} - the replies of one
 *       thread ("All replies").</li>
 * </ul>
 * The JSON keys are the ones 10.18.55 reads (gvq feed, gvt activity, gvr reply, gvs common part). Writing comments
 * went through the Google+ share box of Play services, which no longer exists, so the feed says
 * {@code canInsert: false} and every thread {@code canComment: false}; except inside the app (YouTubeFix), which
 * opens a box of its own in its place and POSTs the text to the same two addresses.
 */
final class PlusCommentsEndpoint implements Endpoint {
    private static final Pattern VIDEO_ID = Pattern.compile("v(?:%3D|%3d|=)([A-Za-z0-9_-]{11})");
    private static final Pattern ACTIVITY = Pattern.compile("/activities/([A-Za-z0-9_.-]+)/comments");
    private static final String DEFAULT_AVATAR =
            "https://www.gstatic.com/images/branding/product/1x/avatar_square_grey_48dp.png";
    private static final int PAGE = 20;
    /** The video of each thread shown, which a reply needs and the app does not tell. */
    private static final Map<String, String> VIDEOS = new LinkedHashMap<String, String>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 500;
        }
    };

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] pathParams, Config config, Ctx context)
            throws Exception {
        String uri = session.getUri();
        int offset = offset(session.getParms().get("pageToken"));
        Matcher activity = ACTIVITY.matcher(uri);
        if (session.getMethod() == NanoHTTPD.Method.POST) return write(uri, GDataAccountEndpoint.readBody(session), config);
        if (activity.find()) return json(replies(activity.group(1), offset, session, config));
        Matcher video = VIDEO_ID.matcher(uri);
        if (uri.endsWith("/activities/filtered") && video.find()) return json(threads(video.group(1), offset, config));
        Log.i("PlusComments", "No answer for " + uri);
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "application/json",
                "{\"error\":{\"code\":404,\"message\":\"Not Found\"}}");
    }

    private static NanoHTTPD.Response write(String uri, String text, Config config) throws Exception {
        if (!canWrite()) throw new java.io.IOException("No account to write comments with");
        Matcher activity = ACTIVITY.matcher(uri);
        Matcher video = VIDEO_ID.matcher(uri);
        String parent = activity.find() ? activity.group(1) : "";
        String videoId;
        synchronized (VIDEOS) {
            videoId = !parent.isEmpty() ? VIDEOS.get(parent) : video.find() ? video.group(1) : null;
        }
        if (videoId == null) throw new java.io.IOException("Nothing to comment on");
        CommentActions.write(videoId, parent, text, config);
        return json(new JSONObject());
    }

    /** Only the code inside the app uses the phone's account, and only there is a box to write in. */
    private static boolean canWrite() {
        return YouTubeAuth.usesPhoneAccount() && YouTubeAuth.signedIn();
    }

    private static JSONObject threads(String videoId, int offset, Config config) throws Exception {
        List<InnertubeEndpoint.Comment> all = InnertubeEndpoint.comments(videoId, offset + PAGE, config);
        JSONArray items = new JSONArray();
        for (int i = offset; i < all.size() && i < offset + PAGE; i++) {
            InnertubeEndpoint.Comment c = all.get(i);
            synchronized (VIDEOS) {
                VIDEOS.put(c.id, videoId);
            }
            JSONObject object = new JSONObject()
                    .put("objectType", "note")
                    .put("content", html(c.text))
                    .put("statusForViewer", new JSONObject().put("canComment", canWrite()))
                    .put("replies", new JSONObject().put("totalItems", count(c.replyCount)))
                    .put("plusoners", new JSONObject().put("totalItems", count(c.likeCount)));
            items.put(common(c).put("kind", "plus#activity").put("id", c.id).put("verb", "post")
                    .put("object", object)
                    .put("provider", new JSONObject().put("title", "Youtube"))
                    .put("access", new JSONObject().put("items",
                            new JSONArray().put(new JSONObject().put("type", "public")))));
        }
        JSONObject feed = new JSONObject().put("kind", "plus#activityFeed").put("items", items)
                .put("statusForViewer", new JSONObject().put("canInsert", canWrite() && !InnertubeEndpoint.commentsDisabled(videoId, false)));
        if (all.size() > offset + PAGE || InnertubeEndpoint.hasMoreComments(videoId, offset + PAGE, false)) {
            feed.put("nextPageToken", String.valueOf(offset + PAGE));
        }
        Log.i("PlusComments", videoId + ": " + items.length() + " thread(s) from " + offset);
        return feed;
    }

    private static JSONObject replies(String commentId, int offset, NanoHTTPD.IHTTPSession session, Config config)
            throws Exception {
        int max = PAGE;
        try {
            max = Math.max(1, Math.min(50, Integer.parseInt(session.getParms().get("maxResults"))));
        } catch (Exception ignored) {
            // The default page.
        }
        List<InnertubeEndpoint.Comment> all = InnertubeEndpoint.replies(commentId, offset + max, config);
        JSONArray items = new JSONArray();
        for (int i = offset; i < all.size() && i < offset + max; i++) {
            InnertubeEndpoint.Comment c = all.get(i);
            items.put(common(c).put("kind", "plus#comment").put("id", c.id)
                    .put("object", new JSONObject().put("objectType", "comment").put("content", html(c.text)))
                    .put("plusoners", new JSONObject().put("totalItems", count(c.likeCount))));
        }
        JSONObject feed = new JSONObject().put("kind", "plus#commentFeed").put("items", items);
        if (InnertubeEndpoint.hasMoreReplies(commentId, offset + max)) {
            feed.put("nextPageToken", String.valueOf(offset + max));
        }
        Log.i("PlusComments", "replies of a comment: " + items.length() + " from " + offset);
        return feed;
    }

    /** The parts every comment and reply has: author and time. */
    private static JSONObject common(InnertubeEndpoint.Comment c) throws Exception {
        String channel = c.authorId.isEmpty() ? "" : c.authorId;
        JSONObject actor = new JSONObject()
                .put("id", channel.isEmpty() ? "0" : channel)
                .put("displayName", c.author)
                .put("url", channel.isEmpty() ? "https://www.youtube.com/" : "https://www.youtube.com/channel/" + channel)
                .put("image", new JSONObject().put("url", c.avatar.isEmpty() ? DEFAULT_AVATAR : c.avatar));
        return new JSONObject().put("actor", actor)
                .put("published", c.published.isEmpty() ? "1970-01-01T00:00:00.000Z" : c.published);
    }

    /** Google+ sent comment text as HTML; line breaks become {@code <br>}. */
    static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    static int count(String shortCount) {
        String digits = InnertubeEndpoint.numericCount(shortCount == null ? "" : shortCount);
        try {
            return digits.isEmpty() ? 0 : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(digits));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int offset(String token) {
        try {
            return token == null ? 0 : Math.max(0, Integer.parseInt(token));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static NanoHTTPD.Response json(JSONObject body) {
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json; charset=UTF-8",
                body.toString());
    }
}
