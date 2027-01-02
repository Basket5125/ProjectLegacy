package net.ple.tweaks.ytgdata;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

/**
 * Zamiast download_video()+ffmpeg z Pythona: tylko HTTP redirect na oryginalny plik z googlevideo.com.
 * Zero pobierania i transkodowania na telefonie - cały ciężki ruch (sam film) idzie już
 * bezpośrednio telefon <-> Google.
 */
public class VideoRedirectEndpoint implements Endpoint {

    private static final long PLAN_MAX_AGE_MS = 60L * 60 * 1000;
    private static final java.util.Map<String, Mp4Mux.Plan> PLANS =
            new java.util.LinkedHashMap<String, Mp4Mux.Plan>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Mp4Mux.Plan> eldest) {
                    // A plan holds tens of thousands of pieces and is on disk as well (PLAN_AREA).
                    return size() > 3;
                }
            };

    /**
     * Experimental 720p: the 720p H.264 video-only stream and the AAC stream are muxed on the
     * phone while playing (see {@link Mp4Mux}). Players request the file several times with
     * Range headers, so the layout is kept per video.
     */
    /** Plans that failed {@link Mp4Mux#verify}: the player's next range requests go straight to the fallback. */
    private static final java.util.Map<String, Long> BAD_PLANS =
            new java.util.LinkedHashMap<String, Long>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> eldest) {
                    return size() > 32;
                }
            };

    static void clearMemory() {
        synchronized (PLANS) {
            PLANS.clear();
        }
        synchronized (BAD_PLANS) {
            BAD_PLANS.clear();
        }
    }

    /** YouTube answers 403 past about a minute when a URL needs a PO token: probe the end. */
    private static boolean endReachable(JSONObject format) {
        long length = format.optLong("contentLength", 0);
        if (length <= 0) return false;
        try {
            HttpClient.getRange(PlayerLookup.formatUrl(format), length - 1024, length - 1,
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
            return true;
        } catch (java.io.IOException e) {
            java.util.regex.Matcher c = java.util.regex.Pattern.compile("[?&]c=([A-Z_]+)")
                    .matcher(PlayerLookup.formatUrl(format));
            Log.i("Mp4Mux", "itag " + format.optInt("itag") + " of "
                    + (c.find() ? c.group(1) : "?") + " stops early: " + e.getMessage());
            return false;
        }
    }

    /**
     * Whether the player asking for the file is a new enough one to read a fragmented MP4. The
     * apps say which Android they run on in their user agent; from 6 on the player behind them
     * is ExoPlayer, which reads one. The player of Android 5 and older is left on the classic
     * layout, because that is the one it was tested on.
     */
    private static boolean newPlayer(NanoHTTPD.IHTTPSession session) {
        return newPlayer(session.getHeaders().get("user-agent"));
    }

    private static NanoHTTPD.Response muxed(NanoHTTPD.IHTTPSession session, String videoId,
                                            Config config, int maxHeight, long waitMs) throws Exception {
        Mp4Mux.Plan plan = planWithin(videoId, config, maxHeight, newPlayer(session), waitMs);

        long start = 0;
        long end = plan.length - 1;
        String range = session.getHeaders().get("range");
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] bounds = range.substring(6).split(",")[0].split("-", 2);
            try {
                if (!bounds[0].trim().isEmpty()) start = Long.parseLong(bounds[0].trim());
                if (bounds.length > 1 && !bounds[1].trim().isEmpty()) {
                    end = Math.min(end, Long.parseLong(bounds[1].trim()));
                }
                partial = true;
            } catch (NumberFormatException ignored) { }
        }
        if (start >= plan.length || start > end) {
            NanoHTTPD.Response invalid = NanoHTTPD.newFixedLengthResponse(
                    NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "");
            invalid.addHeader("Content-Range", "bytes */" + plan.length);
            return invalid;
        }
        long length = end - start + 1;
        Log.i("Mp4Mux", session.getMethod() + " " + videoId + " bytes " + start + "-" + end
                + " (" + (range == null ? "no Range header" : range) + "), user agent: "
                + session.getHeaders().get("user-agent"));
        java.io.InputStream body = session.getMethod() == NanoHTTPD.Method.HEAD
                ? new java.io.ByteArrayInputStream(new byte[0]) : Mp4Mux.open(plan, start);
        NanoHTTPD.Response response = NanoHTTPD.newFixedLengthResponse(
                partial ? NanoHTTPD.Response.Status.PARTIAL_CONTENT : NanoHTTPD.Response.Status.OK,
                "video/mp4", body, length);
        response.addHeader("Accept-Ranges", "bytes");
        if (partial) response.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + plan.length);
        response.addHeader("Cache-Control", "no-cache, no-store");
        return response;
    }

    /**
     * How long the player's request waits for a plan being built. Building reads the header of every
     * fragment, which takes long for a long video on a slow phone or line: the request then gets 360p now, and
     * the plan, finished in the background, serves the next play.
     */
    private static final long PLAN_WAIT_MS = 15000L;
    /** The same for 360p, which has nothing below it to fall back to ({@link SlowAnswers} keeps the player). */
    private static final long LAST_PLAN_WAIT_MS = 70000L;

    private static final java.util.concurrent.ExecutorService PLAN_POOL =
            java.util.concurrent.Executors.newCachedThreadPool(new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "ple-mux-plan");
                    t.setDaemon(true);
                    return t;
                }
            });

    /** The plan is still being built (see {@link #PLAN_WAIT_MS}); it is kept, not forgotten. */
    static final class PlanPending extends java.io.IOException {
        private static final long serialVersionUID = 1L;

        PlanPending(String message) {
            super(message);
        }
    }

    static Mp4Mux.Plan planWithin(final String videoId, final Config config, final int maxHeight,
                                  final boolean newPlayer, long waitMs) throws Exception {
        java.util.concurrent.Future<Mp4Mux.Plan> building = PLAN_POOL.submit(
                new java.util.concurrent.Callable<Mp4Mux.Plan>() {
                    @Override
                    public Mp4Mux.Plan call() throws Exception {
                        return plan(videoId, config, maxHeight, newPlayer);
                    }
                });
        try {
            return building.get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            throw new PlanPending(maxHeight + "p of " + videoId + " not ready after " + waitMs
                    + " ms, finishing in the background");
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw e;
        }
    }

    /** One lock per plan, so a warm-up and the player's own request never build it twice. */
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> PLAN_LOCKS =
            new java.util.concurrent.ConcurrentHashMap<String, Object>();

    /** Plans kept on the disk, so a video played again starts without reading its headers. */
    private static final String PLAN_AREA = "mux_plans";
    private static final long PLAN_DISK_BYTES = 24L * 1024 * 1024;

    /**
     * The muxed file of a video: from memory, from the disk (the plan of the same two formats,
     * with today's links put back in), or built - which reads the header of every fragment and
     * is what takes seconds.
     */
    static Mp4Mux.Plan plan(String videoId, Config config, int maxHeight, boolean newPlayer)
            throws Exception {
        String planKey = videoId + "|" + maxHeight + "|" + newPlayer;
        Mp4Mux.Plan plan;
        synchronized (PLANS) {
            plan = PLANS.get(planKey);
        }
        if (plan != null && plan.linksExpired) {
            // Its links stopped working mid-stream: new ones from the instances, same layout.
            InvidiousLookup.mediaRefused(videoId);
            InvidiousLookup.forget(videoId);
            synchronized (PLANS) {
                PLANS.remove(planKey);
            }
            plan = null;
        }
        if (plan != null && System.currentTimeMillis() - plan.createdAt <= PLAN_MAX_AGE_MS) return plan;
        synchronized (BAD_PLANS) {
            Long failed = BAD_PLANS.get(planKey);
            if (failed != null && System.currentTimeMillis() - failed < PLAN_MAX_AGE_MS) {
                throw new java.io.IOException("mux check failed earlier for this video");
            }
        }
        Object created = new Object();
        Object existing = PLAN_LOCKS.putIfAbsent(planKey, created);
        Object lock = existing != null ? existing : created;
        synchronized (lock) {
            try {
                synchronized (PLANS) {
                    plan = PLANS.get(planKey);
                }
                if (plan != null && System.currentTimeMillis() - plan.createdAt <= PLAN_MAX_AGE_MS) {
                    return plan;
                }
                long started = System.currentTimeMillis();
                JSONObject[] formats = null;
                String[] urls = null;
                // YouTube's own streams first, when their whole file is reachable without a PO
                // token (often it is not past the first minute); the streams of an Invidious
                // instance, which stay reachable, only when none is.
                for (JSONObject player : PlayerLookup.fetchPlaybackCandidatesForMux(videoId, config)) {
                    JSONObject[] candidate = PlayerLookup.findMuxFormats(player, maxHeight);
                    if (candidate != null && endReachable(candidate[0]) && endReachable(candidate[1])) {
                        formats = candidate;
                        break;
                    }
                }
                if (formats == null) {
                    InvidiousLookup.Streams instance = InvidiousLookup.streams(videoId, config);
                    InvidiousLookup.Pair pair = instance == null ? null : instance.pair(maxHeight);
                    if (pair != null) {
                        formats = new JSONObject[]{pair.video, pair.audio};
                        urls = new String[]{pair.videoUrl, pair.audioUrl};
                    }
                }
                if (formats == null) {
                    throw new java.io.IOException("YouTube serves only the first minute of the "
                            + maxHeight + "p streams without a PO token");
                }
                if (urls == null) {
                    urls = new String[]{PlayerLookup.formatUrl(formats[0]),
                            PlayerLookup.formatUrl(formats[1])};
                }
                // The same two files (format and size) always give the same plan.
                String diskKey = videoId + "_" + formats[0].optInt("itag") + "_" + formats[1].optInt("itag")
                        + "_" + formats[0].optString("contentLength", "0") + "_"
                        + formats[1].optString("contentLength", "0") + (newPlayer ? "_n" : "_o");
                byte[] stored = DiskCache.get(PLAN_AREA, diskKey);
                if (stored != null) {
                    try {
                        plan = Mp4Mux.readPlan(stored, urls[0], urls[1]);
                    } catch (java.io.IOException e) {
                        plan = null;
                    }
                }
                boolean fromDisk = plan != null;
                if (plan != null) {
                    try {
                        Mp4Mux.verify(plan);
                    } catch (java.io.IOException e) {
                        Log.w("Mp4Mux", videoId + ": stored plan rejected, building it again: " + e.getMessage());
                        plan = null;
                        fromDisk = false;
                    }
                }
                if (plan == null) {
                    plan = Mp4Mux.prepareBest(formats[0], formats[1], urls[0], urls[1], newPlayer);
                    try {
                        Mp4Mux.verify(plan);
                    } catch (java.io.IOException e) {
                        // Sound over a black picture is worse than 360p: the caller falls back.
                        synchronized (BAD_PLANS) {
                            BAD_PLANS.put(planKey, System.currentTimeMillis());
                        }
                        Log.w("Mp4Mux", videoId + ": muxed " + maxHeight + "p failed its check, not served: "
                                + e.getMessage());
                        throw new java.io.IOException("mux check failed: " + e.getMessage());
                    }
                    try {
                        DiskCache.put(PLAN_AREA, diskKey, Mp4Mux.writePlan(plan), PLAN_DISK_BYTES);
                    } catch (java.io.IOException e) {
                        Log.i("Mp4Mux", "plan not kept: " + e);
                    }
                }
                plan.renewer = renewer(videoId, config, maxHeight, formats, urls);
                Log.i("Mp4Mux", videoId + ": " + (plan.classic ? "classic" : "fragmented")
                        + " MP4, video itag " + formats[0].optInt("itag") + " + audio itag "
                        + formats[1].optInt("itag") + ", " + plan.pieces.size() + " chunks, "
                        + plan.length / (1024 * 1024) + " MB, " + (fromDisk ? "from disk" : "prepared")
                        + " in " + (System.currentTimeMillis() - started) + "ms");
                synchronized (PLANS) {
                    PLANS.put(planKey, plan);
                }
                return plan;
            } finally {
                PLAN_LOCKS.remove(planKey);
            }
        }
    }

    /**
     * New links for the two files of a plan when YouTube or the instance starts refusing the old
     * ones mid-stream: the same format and length, so every byte offset of the plan still holds.
     */
    private static Mp4Mux.LinkRenewer renewer(final String videoId, final Config config, final int maxHeight,
                                              final JSONObject[] formats, final String[] urls) {
        final int videoItag = formats[0].optInt("itag");
        final int audioItag = formats[1].optInt("itag");
        final String videoLength = formats[0].optString("contentLength", "");
        final String audioLength = formats[1].optString("contentLength", "");
        return new Mp4Mux.LinkRenewer() {
            @Override
            public java.util.Map<String, String> renew(java.util.Set<String> oldUrls) throws Exception {
                java.util.Map<String, String> fresh = new java.util.HashMap<String, String>();
                PlayerLookup.forgetVideo(videoId);
                for (JSONObject player : PlayerLookup.fetchPlaybackCandidatesForMux(videoId, config)) {
                    JSONObject[] candidate = PlayerLookup.findMuxFormats(player, maxHeight);
                    if (candidate == null || candidate[0].optInt("itag") != videoItag
                            || candidate[1].optInt("itag") != audioItag
                            || !videoLength.equals(candidate[0].optString("contentLength", ""))
                            || !audioLength.equals(candidate[1].optString("contentLength", ""))) continue;
                    fresh.put(urls[0], PlayerLookup.formatUrl(candidate[0]));
                    fresh.put(urls[1], PlayerLookup.formatUrl(candidate[1]));
                    return fresh;
                }
                InvidiousLookup.forget(videoId);
                InvidiousLookup.Streams instance = InvidiousLookup.streams(videoId, config);
                InvidiousLookup.Pair pair = instance == null ? null : instance.pair(maxHeight);
                if (pair != null && videoLength.equals(pair.video.optString("contentLength", ""))
                        && audioLength.equals(pair.audio.optString("contentLength", ""))) {
                    fresh.put(urls[0], pair.videoUrl);
                    fresh.put(urls[1], pair.audioUrl);
                }
                return fresh;
            }
        };
    }

    /** Builds plans ahead of the player, one at a time and at low priority. */
    private static final java.util.concurrent.ThreadPoolExecutor WARMERS =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<Runnable>(2),
                    new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
    static {
        WARMERS.allowCoreThreadTimeOut(true);
    }

    /**
     * Starts building the muxed file of a video the app is about to play (its player request
     * came in), so the stream request that follows finds it ready or half done.
     */
    static void warm(String videoId, Config config, int maxHeight, boolean newPlayer) {
        WARMERS.execute(new Warm(videoId, config, maxHeight, newPlayer));
    }

    private static final class Warm implements Runnable {
        private final String videoId;
        private final Config config;
        private final int maxHeight;
        private final boolean newPlayer;

        Warm(String videoId, Config config, int maxHeight, boolean newPlayer) {
            this.videoId = videoId;
            this.config = config;
            this.maxHeight = maxHeight;
            this.newPlayer = newPlayer;
        }

        @Override
        public void run() {
            try {
                plan(videoId, config, maxHeight, newPlayer);
            } catch (Exception e) {
                Log.i("Mp4Mux", "warm-up of " + videoId + " failed: " + e);
                String reason = String.valueOf(e);
                // Refused links: the player's own request then starts with another instance.
                if (reason.contains("HTTP 401") || reason.contains("HTTP 403")) {
                    InvidiousLookup.mediaRefused(videoId);
                }
            }
        }
    }

    /** Forgets the muxed files kept for a video (their links stopped working). */
    private static void forgetPlans(String videoId) {
        synchronized (PLANS) {
            java.util.Iterator<String> keys = PLANS.keySet().iterator();
            while (keys.hasNext()) {
                if (keys.next().startsWith(videoId + "|")) keys.remove();
            }
        }
    }

    /** Whether the app on this phone takes 720p when it is offered 1080p (see handle). */
    static volatile boolean appCapsAt720;

    /**
     * The quality the app last picked itself from a "select" list (0 until it has): it keeps
     * picking the same one, so the warm-up of the next video builds that one ahead.
     */
    static volatile int lastSelected;

    /** The height a playback format of the settings muxes up to. */
    static int defaultHeight(String mode) {
        return "mux1080".equals(mode) ? 1080 : 720;
    }

    static boolean shouldMux(int wanted, String mode, boolean hasQualityParameter) {
        return wanted > 360 || ("select".equals(mode) && hasQualityParameter && wanted > 0)
                || (wanted == 0 && !"360p".equals(mode));
    }

    /** Whether a player on this user agent reads a fragmented file (Android 6 and up). */
    static boolean newPlayer(String agent) {
        if (agent == null) return false;
        java.util.regex.Matcher android = ANDROID_VERSION.matcher(agent);
        return android.find() && Integer.parseInt(android.group(1)) >= 6;
    }

    private static final java.util.regex.Pattern ANDROID_VERSION = java.util.regex.Pattern.compile("Android (\\d+)");

    /** The Android major version a user agent names, or Integer.MAX_VALUE when it names none. */
    static int androidMajor(String agent) {
        if (agent == null) return Integer.MAX_VALUE;
        java.util.regex.Matcher android = ANDROID_VERSION.matcher(agent);
        return android.find() ? Integer.parseInt(android.group(1)) : Integer.MAX_VALUE;
    }

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params,
                                      Config config, Ctx context) throws Exception {
        Map<String, String> qs = session.getParms();
        if (qs.containsKey("preload")) {
            // The 4.x/5.x apps' preloading of whole videos (subscriptions, Watch later) in the
            // background: over the phone's link it starves the video being watched. Refused, so
            // those transfers end instead of being retried.
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND,
                    "text/plain", "preloading is off");
        }
        DiskCache.init(context);
        String videoId = params.length > 0 ? params[0] : qs.get("v");
        if (videoId == null) {
            videoId = qs.get("video_id");
        }
        if (videoId == null) {
            videoId = qs.get("id"); // /getraw?id= links from feeds of the truehosting GData server
        }
        // yt2009-style links append suffixes such as "VIDEO_ID/lower" or "VIDEO_ID/mp4".
        if (videoId != null && videoId.length() > 11
                && InnertubeEndpoint.isValidVideoId(videoId.substring(0, 11))) {
            videoId = videoId.substring(0, 11);
        }
        if (!InnertubeEndpoint.isValidVideoId(videoId)) {
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.BAD_REQUEST,
                    "text/plain", "missing/invalid video id");
        }

        // Read on every request so a format change in the app applies to the next video.
        String mode = config.getString("playback_mode", "360p");
        // A request can name the quality it wants: "q" for the links this proxy writes, "fmt"
        // for the legacy clients, which ask for a format number.
        int wanted = requestedHeight(qs);
        // Offered 1080p and 720p, the app asked for 720p: it does not trust this phone with
        // 1080p, so the warm-up builds 720p from now on.
        if ("mux1080".equals(mode) && wanted == 720) appCapsAt720 = true;
        if ("select".equals(mode) && wanted > 0) lastSelected = wanted;
        if (wanted == 360 || (wanted == 0 && "360p".equals(mode))) {
            // 360p plays straight from YouTube, with no instance in between. YouTube has
            // stopped handing the single 360p file to many clients and videos (Dec 2026), so
            // the instance's copy of it is the next choice before giving up.
            String url360 = direct360p(videoId, config);
            if (url360 != null) return redirectTo(url360);
            // Without it, 360p is muxed out of YouTube's own streams (see InvidiousLookup.streams);
            // an instance's single file is the last choice.
            InvidiousLookup.Streams own = InvidiousLookup.streams(videoId, config);
            if (own != null && InvidiousLookup.YOUTUBE.equals(own.instance) && own.pair(360) != null) {
                try {
                    return muxed(session, videoId, config, 360, LAST_PLAN_WAIT_MS);
                } catch (Exception e) {
                    Log.w("VideoRedirect", "No muxed 360p for " + videoId + ": " + e);
                    if (!(e instanceof PlanPending)) forgetPlans(videoId);
                }
            }
            if (InvidiousLookup.hasInstance(config)) {
                url360 = InvidiousLookup.progressiveUrl(videoId, config);
            }
            if (url360 != null) return redirectTo(url360);
        }
        // The other formats are muxed from YouTube's own streams, or an instance's when YouTube
        // has none (see InvidiousLookup.streams); both keep working past the first minute.
        boolean pending = false;
        if (shouldMux(wanted, mode, qs.containsKey("q"))) {
            int height = wanted > 0 ? wanted : defaultHeight(mode);
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    return muxed(session, videoId, config, height, PLAN_WAIT_MS);
                } catch (Exception e) {
                    Log.w("VideoRedirect", "No muxed " + height + "p for "
                            + videoId + " (attempt " + (attempt + 1) + "): " + e);
                    if (e instanceof PlanPending) {
                        pending = true;
                        break;
                    }
                    String reason = String.valueOf(e);
                    boolean refused = reason.contains("HTTP 401") || reason.contains("HTTP 403");
                    forgetPlans(videoId);
                    if (!refused) {
                        InvidiousLookup.forget(videoId);
                        break;
                    }
                    // That instance serves lookups but not files: once more with another.
                    InvidiousLookup.mediaRefused(videoId);
                }
            }
            // 360p with sound instead: YouTube's own file first, which needs no instance.
            String direct = direct360p(videoId, config);
            if (direct != null) return redirectTo(direct);
            String single = InvidiousLookup.progressiveUrl(videoId, config);
            if (single != null) return redirectTo(single);
        }
        if (!pending && ("mux720".equals(mode) || "mux1080".equals(mode))) {
            try {
                return muxed(session, videoId, config, defaultHeight(mode), PLAN_WAIT_MS);
            } catch (Exception e) {
                Log.w("VideoRedirect", mode + " mux failed for " + videoId
                        + "; falling back to 360p: " + e);
                mode = "360p";
            }
        }
        JSONObject player = PlayerLookup.fetchPlaybackPlayer(videoId, config, mode);
        String url = PlayerLookup.findModeUrl(player, mode);
        if (url == null && !"360p".equals(mode)) {
            Log.w("VideoRedirect", "No " + mode + " stream for " + videoId
                    + "; falling back to 360p");
            JSONObject fallback = PlayerLookup.fetchPlaybackPlayer(videoId, config, "360p");
            url = PlayerLookup.findProgressive360pUrl(fallback);
            if (url != null) player = fallback;
        }

        if (url == null && InvidiousLookup.hasInstance(config)) {
            // Last resort: the instance's own file with sound.
            url = InvidiousLookup.progressiveUrl(videoId, config);
        }
        if (url == null) {
            JSONObject playability = player.optJSONObject("playabilityStatus");
            String playabilityStatus = playability == null ? "" : playability.optString("status", "");
            String playabilityReason = playability == null ? "" : playability.optString("reason", "");
            if (!playabilityStatus.isEmpty() && !"OK".equals(playabilityStatus)) {
                String message = "YouTube playback unavailable (" + playabilityStatus + ")"
                        + (playabilityReason.isEmpty() ? "" : ": " + playabilityReason);
                return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.SERVICE_UNAVAILABLE,
                        "text/plain; charset=utf-8", message);
            }
            String reason = "YouTube did not provide a direct stream for playback mode " + mode;
            try {
                JSONObject formats = player.optJSONObject("streamingData");
                JSONArray adaptive = formats == null ? null : formats.optJSONArray("adaptiveFormats");
                JSONArray progressive = formats == null ? null : formats.optJSONArray("formats");
                if ((adaptive == null || adaptive.length() == 0)
                        && (progressive == null || progressive.length() == 0)) {
                    reason += ": YouTube returned no playable formats";
                } else {
                    reason += "; the available format may require signature deciphering";
                }
            } catch (Exception ignored) { }
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain",
                    reason);
        }

        return redirectTo(url);
    }

    /**
     * The height a request asks for: "q=720" from the links this proxy writes, or the format
     * number of the legacy clients ("fmt=22"). 0 when the request does not say.
     */
    private static int requestedHeight(Map<String, String> query) {
        int height = parseHeight(query.get("q"));
        if (height > 0) return height;
        String fmt = query.get("fmt");
        if (fmt == null) return 0;
        String value = fmt.trim();
        if ("37".equals(value)) return 1080;
        if ("22".equals(value)) return 720;
        if ("35".equals(value)) return 480;
        if ("34".equals(value) || "18".equals(value) || "3".equals(value)) return 360;
        if ("5".equals(value) || "6".equals(value) || "1".equals(value)) return 360;
        return parseHeight(value);
    }

    private static int parseHeight(String value) {
        if (value == null) return 0;
        try {
            int height = Integer.parseInt(value.trim().replace("p", ""));
            return height >= 144 && height <= 2160 ? height : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 302, not 301: a permanent redirect is cached by players and HTTP stacks, which kept
     * serving the stream of the previously selected format (and expired stream URLs).
     */
    /** YouTube's own single 360p file, or null when it gave none or did not answer. */
    private static String direct360p(String videoId, Config config) {
        try {
            return PlayerLookup.findProgressive360pUrl(
                    PlayerLookup.fetchPlaybackPlayer(videoId, config, "360p"));
        } catch (Exception e) {
            Log.w("VideoRedirect", "No direct 360p for " + videoId + ": " + e);
            return null;
        }
    }

    private static NanoHTTPD.Response redirectTo(String url) {
        NanoHTTPD.Response resp = NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.FOUND, "text/plain", "");
        resp.addHeader("Location", url);
        resp.addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        resp.addHeader("Pragma", "no-cache");
        resp.addHeader("Expires", "0");
        return resp;
    }
}
