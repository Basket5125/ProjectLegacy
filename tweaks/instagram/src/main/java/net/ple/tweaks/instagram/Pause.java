package net.ple.tweaks.instagram;

import java.util.Locale;
import net.ple.sdk.KeyValueStore;

/**
 * Stops calling Instagram for a while once it asks to slow down: 10 minutes, doubled each time it asks again, up to
 * 6 hours. Kept in the tweak's storage, so a restart does not end it.
 */
final class Pause {
    private static final long FIRST = 10 * Cache.MINUTE;
    private static final long LONGEST = 6 * 60 * Cache.MINUTE;
    private static final String UNTIL = "pause_until";
    private static final String STEP = "pause_step";

    private Pause() {
    }

    /** True for Instagram's "too many requests" answers. */
    static boolean asked(int status, String text) {
        if (status == 429) {
            return true;
        }
        return status >= 400 && status < 500 && text != null
                && (text.contains("feedback_required") || text.contains("rate_limit")
                        || text.toLowerCase(Locale.US).contains("wait a few minutes"));
    }

    static synchronized long start(KeyValueStore store, long now) {
        long last = number(store.get(UNTIL));
        long step = number(store.get(STEP));
        // Several calls under way at once are one refusal, and a quiet day starts again from the shortest pause.
        if (left(store, now) > 0) {
            return left(store, now);
        }
        step = step == 0 || now - last > Cache.STALE ? FIRST : Math.min(LONGEST, step * 2);
        store.put(STEP, String.valueOf(step));
        store.put(UNTIL, String.valueOf(now + step));
        return step;
    }

    /** Milliseconds until calls may go out again; 0 when they may. */
    static long left(KeyValueStore store, long now) {
        long left = number(store.get(UNTIL)) - now;
        // More than the longest pause means that the clock was changed.
        return left > 0 && left <= LONGEST ? left : 0;
    }

    static String message(long left) {
        return Translate.fail("Instagram asked to slow down. PLE sends nothing to it for another "
                + (left / Cache.MINUTE + 1) + " min, to protect your account.");
    }

    private static long number(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
