package net.ple.tweaks.playmusic;

/**
 * YouTube stops giving songs to an address that asked for many of them ("Sign in to confirm you're not a bot"). The app
 * repeats a download several times a second, and every one of those questions makes the refusal last longer. So nothing
 * is asked for a while: one minute, then two, four and so on up to half an hour, until an answer comes again.
 */
final class Pause {
    private static final long FIRST_MS = 60 * 1000L;
    private static final long LONGEST_MS = 30 * 60 * 1000L;

    private long until;
    private long length;

    /** Milliseconds that are left, 0 when YouTube may be asked. */
    synchronized long left(long now) {
        return Math.max(0, Math.min(until - now, LONGEST_MS));
    }

    /** True for the first refusal in a row. */
    synchronized boolean refused(long now) {
        boolean first = length == 0;
        length = first ? FIRST_MS : Math.min(length * 2, LONGEST_MS);
        until = now + length;
        return first;
    }

    synchronized void answered() {
        length = 0;
        until = 0;
    }

    static boolean isRefusal(String status, String reason) {
        return "LOGIN_REQUIRED".equals(status) && reason.contains("not a bot");
    }
}
