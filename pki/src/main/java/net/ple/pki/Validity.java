package net.ple.pki;

/**
 * Validity window rules shared by CA and leaf certificates.
 *
 * <p>Old phones often run with a reset clock (the Xperia Arc S used in testing booted at 1980-01-06). A
 * certificate whose {@code notBefore} followed such a clock would be valid from 1980 and expire long before the
 * real present, so {@code notBefore} is floored at the P:Le build time: {@code max(now, floor) - 1 h}. The hour of
 * slack absorbs small clock skew between issuance and the client's check.
 */
final class Validity {

    static final long HOUR = 60L * 60 * 1000;
    static final long DAY = 24 * HOUR;

    private Validity() {
    }

    static long notBefore(Clock clock, long floorMillis) {
        return effectiveNow(clock, floorMillis) - HOUR;
    }

    /** The "now" used for expiry decisions: the device clock, but never earlier than the build time. */
    static long effectiveNow(Clock clock, long floorMillis) {
        return Math.max(clock.currentTimeMillis(), floorMillis);
    }
}
