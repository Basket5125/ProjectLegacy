package net.ple.engine.core.upstream;

import java.io.IOException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.util.Date;
import javax.net.ssl.SSLException;

/**
 * Detects a clearly wrong device clock (ADR-0004 §6). Old phones often boot with dates like 1980-01-06 when the
 * RTC battery is dead; every certificate then looks "not yet valid" and TLS fails with a confusing error.
 */
public final class ClockCheck {

    /** Message prefix of the error raised for a wrong clock (documented in {@code net.ple.sdk.UpstreamClient}). */
    public static final String ERROR_PREFIX = "system-clock-wrong: ";

    /** Tolerance below the build time: clocks a little behind (time zones, slow RTC) are fine. */
    static final long TOLERANCE_MILLIS = 2L * 24 * 60 * 60 * 1000;

    private ClockCheck() {
    }

    /** True unless {@code now} is more than two days before the build time of this P:Le version. */
    public static boolean isPlausible(long nowMillis, long buildTimeMillis) {
        return nowMillis >= buildTimeMillis - TOLERANCE_MILLIS;
    }

    /**
     * Turns a TLS failure (an {@code SSLException} or a certificate validity error anywhere in the cause chain)
     * into a clear {@code system-clock-wrong} error when the clock is implausible; otherwise returns {@code null}
     * (keep the original error).
     */
    public static IOException explain(IOException failure, long nowMillis, long buildTimeMillis) {
        boolean validityError = causedBy(failure, CertificateNotYetValidException.class)
                || causedBy(failure, CertificateExpiredException.class);
        boolean tls = failure instanceof SSLException || validityError;
        if (tls && !isPlausible(nowMillis, buildTimeMillis)) {
            IOException e = new IOException(ERROR_PREFIX + "device date " + new Date(nowMillis)
                    + " is before this app was built (" + new Date(buildTimeMillis)
                    + "); set the correct date and time");
            e.initCause(failure);
            return e;
        }
        return null;
    }

    private static boolean causedBy(Throwable t, Class<? extends Throwable> type) {
        for (int depth = 0; t != null && depth < 16; depth++, t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
