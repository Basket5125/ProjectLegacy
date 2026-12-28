package net.ple.tweaks.instagram;

import java.util.LinkedList;
import net.ple.sdk.KeyValueStore;

/**
 * The tweak's own ceiling on calls, so that long use does not get the account limited. Instagram does not publish its
 * limits; these numbers are a careful guess. A burst of calls goes out at once, then about one in 1.2 seconds.
 */
final class Limit {
    static final int BURST = 10;
    static final long STEP = 1200;
    static final int HOUR = 300;
    static final int DAY = 2000;
    static final int CHANGES = 50;
    static final int MESSAGES = 100;
    private static final long ONE_HOUR = 60 * Cache.MINUTE;
    private static final String KEY = "calls_today";

    private final LinkedList<Long> calls = new LinkedList<Long>();
    private final LinkedList<Long> changes = new LinkedList<Long>();
    private final LinkedList<Long> messages = new LinkedList<Long>();
    /** When the next call is due if the burst is used up. */
    private long due;
    private long day;
    private int today;

    /** Milliseconds until reading may go on; 0 when it may now. */
    synchronized long left(KeyValueStore store, long now) {
        load(store, now);
        if (today >= DAY) {
            return (day + 1) * 24 * ONE_HOUR - now;
        }
        return full(calls, HOUR, now);
    }

    /** Milliseconds until another like, follow, comment or (with {@code message}) message; counts it when it may go. */
    synchronized long change(boolean message, long now) {
        LinkedList<Long> l = message ? messages : changes;
        long left = full(l, message ? MESSAGES : CHANGES, now);
        if (left == 0) {
            l.add(now);
        }
        return left;
    }

    /** Counts a call that is about to go out; returns how long to wait before it. */
    synchronized long count(KeyValueStore store, long now) {
        load(store, now);
        calls.add(now);
        today++;
        if (today % 10 == 0) {
            store.put(KEY, day + ":" + today);
        }
        if (due > now + BURST * STEP * 4) {
            due = now;
        }
        due = Math.max(due, now - BURST * STEP) + STEP;
        return Math.max(0, due - now);
    }

    private void load(KeyValueStore store, long now) {
        long d = now / (24 * ONE_HOUR);
        if (d == day) {
            return;
        }
        day = d;
        today = 0;
        String kept = store.get(KEY);
        if (kept != null && kept.startsWith(d + ":")) {
            try {
                today = Integer.parseInt(kept.substring(kept.indexOf(':') + 1));
            } catch (NumberFormatException e) {
                today = 0;
            }
        }
    }

    private static long full(LinkedList<Long> l, int most, long now) {
        // Entries from the future: the clock was set back.
        while (!l.isEmpty() && (now - l.getFirst() >= ONE_HOUR || l.getFirst() > now)) {
            l.removeFirst();
        }
        return l.size() < most ? 0 : l.getFirst() + ONE_HOUR - now;
    }

    static String message(long left) {
        return Translate.fail("PLE's own limit on calls to Instagram is reached, to protect your account. Try again in "
                + (left / Cache.MINUTE + 1) + " min, or turn the limit off in the tweak's settings.");
    }
}
