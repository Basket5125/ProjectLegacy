package net.ple.tweaks.instagram;

import java.util.Locale;
import net.ple.sdk.KeyValueStore;

/**
 * Stops calling Instagram for a while once it asks to slow down or to confirm the account: 10 minutes, doubled each time it asks again, up to
 * 6 hours. Kept in the tweak's storage, so a restart does not end it.
 */
final class Pause {
    private static final long FIRST = 10 * Cache.MINUTE;
    private static final long LONGEST = 6 * 60 * Cache.MINUTE;
    private static final String UNTIL = "pause_until";
    private static final String STEP = "pause_step";
    private static final String CONFIRM = "pause_confirm";

    private Pause() {
    }

    /** True for Instagram's "too many requests" answers. */
    static boolean asked(int status, String text) {
        if (status == 429) {
            return true;
        }
        return status >= 400 && status < 500 && text != null
                && (confirm(text) || text.contains("feedback_required") || text.contains("rate_limit")
                        || text.toLowerCase(Locale.US).contains("wait a few minutes"));
    }

    /** True when Instagram wants the user to confirm the account; more calls would only make that worse. */
    static boolean confirm(String text) {
        return text != null && (text.contains("challenge_required") || text.contains("checkpoint_required"));
    }

    /** {@code retryAfter} is Instagram's own wish in seconds, if it sent one. */
    static synchronized long start(KeyValueStore store, long now, boolean confirm, String retryAfter) {
        store.put(CONFIRM, confirm ? "1" : "0");
        long wish = number(retryAfter == null ? null : retryAfter.trim()) * 1000;
        long length = start(store, now);
        if (wish > length && length > 0) {
            length = Math.min(LONGEST, wish);
            store.put(UNTIL, String.valueOf(now + length));
        }
        return length;
    }

    /** After a new sign-in. */
    static void end(KeyValueStore store) {
        store.put(UNTIL, "0");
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

    static String message(KeyValueStore store, long left) {
        if ("1".equals(store.get(CONFIRM))) {
            return Translate.fail("Instagram wants you to confirm it's you. Do that on instagram.com or in today's app. PLE "
                    + "sends nothing for another " + (left / Cache.MINUTE + 1) + " min.");
        }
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
