package net.ple.tweaks.ytgdata;

import org.json.JSONObject;

/**
 * Deliberately empty. The viitube proxy could fetch streams through community Invidious instances; this tweak talks
 * only to Google's own services (user decision), so every lookup reports "no instance" and the callers use the
 * streams from YouTube's InnerTube {@code player} answer instead.
 */
final class InvidiousLookup {

    private InvidiousLookup() {
    }

    static boolean hasInstance(Config config) {
        return false;
    }

    static void forget(String videoId) {
        // nothing cached
    }

    static void mediaRefused(String videoId) {
        // nothing cached
    }

    static String progressiveUrl(String videoId, Config config) {
        return null;
    }

    static Streams streams(String videoId, Config config) {
        return null;
    }

    /** Video and audio stream of one quality (never produced here). */
    static final class Pair {
        JSONObject video;
        JSONObject audio;
        String videoUrl;
        String audioUrl;
    }

    /** All streams of a video (never produced here). */
    static final class Streams {
        Pair pair(int maxHeight) {
            return null;
        }
    }
}
