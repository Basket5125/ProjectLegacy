package net.ple.tweaks.playmusic;


import java.util.LinkedHashMap;
import java.util.Map;


/**
 * Serves a Play Music stream request (/music/mplay?mjck=...) with the audio of the matching
 * YouTube track. The store id is the YouTube video id (with the app's leading "T"). The audio
 * is fetched straight from YouTube ({@link YouTubePlayer}) and remuxed from its DASH fragments into one
 * classic MP4 - Android's MediaPlayer cannot prepare the raw fragments, but it plays this - and
 * handed over as audio/mp4, which is the only thing the download step accepts.
 */
final class GpmStream {

    /**
     * How many built songs are kept. Each holds the whole audio file in memory (4-6 MB for a
     * song), so an old phone with a small heap keeps two: the one playing and the next one.
     */
    private static final int MAX_PLANS = MemoryBudget.SMALL_HEAP ? 2 : 4;

    /**
     * The songs the player read last; their files are never let go. Two, because Play Music asks
     * for the next song ahead of time while the current one still plays (and may be seeked).
     */
    private static volatile String playing = "";
    private static volatile String previous = "";

    /** Built files kept so the app's repeated range requests for one song reuse one remux. */
    private static final Map<String, Mp4Mux.Plan> PLANS =
            new LinkedHashMap<String, Mp4Mux.Plan>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Mp4Mux.Plan> eldest) {
                    // The stream reads the buffer piece by piece, so dropping the one that plays
                    // would cut the song off ("buffer gone"); keep it a little longer instead.
                    boolean evict = size() > MAX_PLANS && !eldest.getKey().equals(playing)
                            && !eldest.getKey().equals(previous);
                    if (evict) Mp4Mux.dropBuffer(eldest.getKey());
                    return evict;
                }
            };

    /**
     * One lock per song, so a build warmed in the background and a real request share it. Typed as
     * the concrete class on purpose: {@code Map.putIfAbsent} is a Java 8 default method and is
     * missing on Android 4.4, but {@code ConcurrentHashMap.putIfAbsent} has been there since Java 5.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> LOCKS =
            new java.util.concurrent.ConcurrentHashMap<String, Object>();

    /**
     * Warms the likely-next track, so the first play does not wait on the build. One thread only:
     * the limit is the phone's bandwidth to YouTube, so a second concurrent download
     * just halves both and makes the track the user actually taps slower, not faster.
     */
    private static final java.util.concurrent.ExecutorService WARMERS =
            java.util.concurrent.Executors.newFixedThreadPool(1, new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "gpm-warm");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                }
            });

    /** The song being warmed and its task, so a tap on a different track can free the bandwidth. */
    private static volatile String warming = "";
    private static volatile java.util.concurrent.Future<?> warmTask;

    /** Content type of served audio; see {@link #serve(Nano.IHTTPSession, Mp4Mux.Plan)}. */
    static final String STREAM_TYPE = "audio/mpeg";

    private GpmStream() { }

    /**
     * Builds the remux for a track ahead of time, off the request thread, so the tap that follows
     * finds it ready. Called with the top search/Explore result; a build already done or running
     * is left alone.
     */
    static void warm(String videoId, Config config) {
        if (videoId == null || videoId.isEmpty()) return;
        final String songId = videoId.length() == 12 && videoId.charAt(0) == 'T'
                ? videoId.substring(1) : videoId;
        if (!InnertubeEndpoint.isValidVideoId(songId)) return;
        synchronized (PLANS) {
            if (PLANS.containsKey(songId)) return;
        }
        if (songId.equals(warming)) return;
        warming = songId;
        warmTask = WARMERS.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    build(songId, config);
                } catch (Exception e) {
                    Log.i("Gpm", "warm " + songId + " failed: " + e);
                }
            }
        });
    }

    /** Stops a running warm of a different track, so the one the user tapped gets the bandwidth. */
    private static void cancelWarmExcept(String songId) {
        java.util.concurrent.Future<?> task = warmTask;
        if (task != null && !songId.equals(warming) && !task.isDone()) {
            task.cancel(true);
        }
    }

    /**
     * The remux for a song, built once and cached. The per-song lock means a background warm and
     * the real request never build the same track twice; the second caller waits for the first.
     */
    static Mp4Mux.Plan build(String songId, Config config) throws Exception {
        synchronized (PLANS) {
            Mp4Mux.Plan ready = PLANS.get(songId);
            if (ready != null) return ready;
        }
        Object created = new Object();
        Object existing = LOCKS.putIfAbsent(songId, created);
        Object lock = existing != null ? existing : created;
        synchronized (lock) {
            try {
                synchronized (PLANS) {
                    Mp4Mux.Plan ready = PLANS.get(songId);
                    if (ready != null) return ready;
                }
                // Straight from YouTube: the first client's links, and when they are refused or cut off
                // (403 after a minute without a PO token), the next client's.
                java.util.Set<String> failed = new java.util.HashSet<String>();
                YouTubePlayer.Audio streams = null;
                byte[] audio = null;
                boolean fromDisk = false;
                long clen = 0;
                long started = System.currentTimeMillis();
                java.io.IOException last = null;
                for (int attempt = 0; attempt < YouTubePlayer.clientCount() && audio == null; attempt++) {
                    try {
                        streams = YouTubePlayer.audio(songId, config, failed);
                    } catch (java.io.IOException e) {
                        last = e;
                        break; // no client left with audio
                    }
                    if (streams.url.isEmpty()) {
                        failed.add(streams.client);
                        continue;
                    }
                    clen = parseLong(streams.format.optString("contentLength", "0"));
                    // A song played before is on the disk (keyed by the format's size too, so another
                    // bitrate is fetched anew); otherwise the whole audio is downloaded once and remuxed
                    // from memory.
                    byte[] kept = clen > 0 ? DiskCache.get(AUDIO_AREA, songId + "_" + clen) : null;
                    if (kept != null && kept.length == clen) {
                        audio = kept;
                        fromDisk = true;
                        break;
                    }
                    try {
                        audio = download(streams.url, clen);
                    } catch (java.io.IOException e) {
                        Log.i("Gpm", songId + ": " + streams.client + " links failed (" + e.getMessage()
                                + "), trying the next client");
                        failed.add(streams.client);
                        YouTubePlayer.forget(songId);
                        last = e;
                    }
                }
                if (audio == null) {
                    throw last != null ? last : new java.io.IOException("no audio for " + songId);
                }
                if (!fromDisk && clen > 0) DiskCache.put(AUDIO_AREA, songId + "_" + clen, audio, AUDIO_CACHE_BYTES);
                Mp4Mux.putBuffer(songId, audio);
                Mp4Mux.Plan plan;
                try {
                    plan = Mp4Mux.prepareAudioClassic(streams.format, "mem:" + songId);
                    synchronized (FORMATS) {
                        FORMATS.put(songId, streams.format);
                    }
                } catch (Exception e) {
                    Mp4Mux.dropBuffer(songId);
                    throw e;
                }
                Log.i("Gpm", "remuxed " + songId + " to classic m4a, "
                        + plan.length / 1024 + " KB from " + (audio.length / 1024) + " KB"
                        + (fromDisk ? " (disk)" : " via " + streams.client) + " in "
                        + (System.currentTimeMillis() - started) + "ms");
                synchronized (PLANS) {
                    PLANS.put(songId, plan);
                }
                return plan;
            } finally {
                // Also after a failure: a lock left behind kept the song's next try waiting on it.
                LOCKS.remove(songId);
            }
        }
    }

    /** Songs kept on the disk: a few dozen at the usual 4-6 MB. */
    private static final String AUDIO_AREA = "gpm_audio";
    private static final long AUDIO_CACHE_BYTES = 150L * 1024 * 1024;

    static Nano.Response serve(Nano.IHTTPSession session, Config config, Context context) {
        String songId = session.getParms().get("songid");
        if (songId == null || songId.isEmpty()) songId = session.getParms().get("mjck");
        if (songId == null || songId.isEmpty()) {
            return text(Nano.Response.Status.BAD_REQUEST, "missing songid");
        }
        if (songId.length() == 12 && songId.charAt(0) == 'T') songId = songId.substring(1);
        if (!InnertubeEndpoint.isValidVideoId(songId)) {
            Log.i("Gpm", "stream id not a YouTube id: " + songId);
            return text(Nano.Response.Status.NOT_FOUND, "track not available");
        }
        if (!songId.equals(playing)) {
            previous = playing;
            playing = songId;
        }
        cancelWarmExcept(songId);
        try {
            Mp4Mux.Plan plan = build(songId, config);
            long startMs = parseLong(nullToEmpty(session.getParms().get("start")));
            if (startMs > 0) {
                plan = buildFrom(songId, startMs);
                Log.i("Gpm", "seek " + songId + " to " + startMs + " ms: " + plan.length / 1024 + " KB");
            }
            return serve(session, plan);
        } catch (Exception e) {
            Log.w("Gpm", "stream " + songId + " failed", e);
            return text(Nano.Response.Status.INTERNAL_ERROR, "stream error");
        }
    }

    /** Serves the remuxed file, whole or by the range the player asked for, as audio/mp4. */
    private static Nano.Response serve(Nano.IHTTPSession session, Mp4Mux.Plan plan) {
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
            } catch (NumberFormatException ignored) {
            }
        }
        if (start >= plan.length || start > end) {
            Nano.Response invalid = Nano.newFixedLengthResponse(
                    Nano.Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "");
            invalid.addHeader("Content-Range", "bytes */" + plan.length);
            return invalid;
        }
        long length = end - start + 1;
        java.io.InputStream body = session.getMethod() == Nano.Method.HEAD
                ? new java.io.ByteArrayInputStream(new byte[0]) : Mp4Mux.open(plan, start);
        // PLE: the unmodified app only accepts the types in Gservices "music_supported_audio" (default
        // "mpeg,mp3"; the proxy's patched build allowed audio/mp4). The player sniffs the container, so
        // the MP4 is labelled audio/mpeg.
        Nano.Response response = Nano.newFixedLengthResponse(
                partial ? Nano.Response.Status.PARTIAL_CONTENT : Nano.Response.Status.OK,
                STREAM_TYPE, body, length);
        response.addHeader("Accept-Ranges", "bytes");
        if (partial) {
            response.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + plan.length);
        }
        response.addHeader("Cache-Control", "no-cache, no-store");
        return response;
    }

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Safari/537.36";

    /** Parts of one request each: googlevideo serves a ranged read of this size at full speed. */
    private static final int PART = 1024 * 1024;

    /**
     * Reads a whole stream into memory in {@link #PART}-sized ranged requests (the length is the format's
     * contentLength). A refused or short part fails the whole download, so the caller can try another client.
     */
    private static byte[] download(String url, long length) throws java.io.IOException {
        if (length <= 0 || length > 64L * 1024 * 1024) {
            throw new java.io.IOException("audio size unknown: " + length);
        }
        byte[] all = new byte[(int) length];
        for (long start = 0; start < length; start += PART) {
            long end = Math.min(length, start + PART) - 1;
            byte[] part = HttpClient.getRange(url, start, end, UA);
            System.arraycopy(part, 0, all, (int) start, part.length);
            // An MP4 starts with an 'ftyp' box; anything else is an error page.
            if (start == 0 && (all.length < 8 || all[4] != 'f' || all[5] != 't' || all[6] != 'y' || all[7] != 'p')) {
                throw new java.io.IOException("audio is not an MP4");
            }
        }
        return all;
    }

    /** The audio format each built song came from, so a seek can re-cut the same in-memory download. */
    private static final Map<String, org.json.JSONObject> FORMATS = new java.util.HashMap<String, org.json.JSONObject>();

    /** One seek answer kept: the app re-requests the same start while it buffers. */
    private static final Map<String, Mp4Mux.Plan> SEEK_PLANS = new LinkedHashMap<String, Mp4Mux.Plan>(4, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Mp4Mux.Plan> eldest) {
            return size() > 2;
        }
    };

    /** A classic MP4 of an already built song that starts at {@code startMs} (PLE, see Mp4Mux). */
    private static Mp4Mux.Plan buildFrom(String songId, long startMs) throws Exception {
        String key = songId + "@" + startMs;
        synchronized (SEEK_PLANS) {
            Mp4Mux.Plan ready = SEEK_PLANS.get(key);
            if (ready != null) return ready;
        }
        org.json.JSONObject format;
        synchronized (FORMATS) {
            format = FORMATS.get(songId);
        }
        if (format == null) throw new java.io.IOException("no format for " + songId);
        Mp4Mux.Plan plan = Mp4Mux.prepareAudioClassicFrom(format, "mem:" + songId, startMs / 1000.0);
        synchronized (SEEK_PLANS) {
            SEEK_PLANS.put(key, plan);
        }
        return plan;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** When Android is short of memory: let go of every built song except the one playing. */
    static void trimMemory() {
        synchronized (PLANS) {
            java.util.Iterator<String> ids = PLANS.keySet().iterator();
            while (ids.hasNext()) {
                String id = ids.next();
                if (id.equals(playing) || id.equals(previous)) continue;
                Mp4Mux.dropBuffer(id);
                ids.remove();
            }
        }
    }

    static void clearMemory() {
        synchronized (PLANS) {
            for (String id : PLANS.keySet()) Mp4Mux.dropBuffer(id);
            PLANS.clear();
        }
    }

    private static Nano.Response text(Nano.Response.Status status, String message) {
        return Nano.newFixedLengthResponse(status, "text/plain", message);
    }
}
