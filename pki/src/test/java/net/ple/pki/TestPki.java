package net.ple.pki;

import java.security.SecureRandom;
import java.time.Instant;

/** Shared fixtures: generating RSA-2048 keys is the slow part, so one CA/issuer is reused per JVM. */
final class TestPki {

    static final SecureRandom RANDOM = new SecureRandom();
    /** A plausible build time used as the validity floor in tests. */
    static final long FLOOR = Instant.parse("2026-11-01T00:00:00Z").toEpochMilli();

    private static CertificateAuthority ca;
    private static LeafIssuer issuer;

    private TestPki() {
    }

    static synchronized CertificateAuthority ca() throws PkiException {
        if (ca == null) {
            ca = CertificateAuthority.generate(RANDOM, Clock.SYSTEM, FLOOR);
        }
        return ca;
    }

    static synchronized LeafIssuer issuer() throws PkiException {
        if (issuer == null) {
            issuer = LeafIssuer.create(ca(), RANDOM, Clock.SYSTEM, FLOOR);
        }
        return issuer;
    }

    /** Settable clock. */
    static final class MutableClock implements Clock {
        volatile long now;

        MutableClock(long now) {
            this.now = now;
        }

        @Override
        public long currentTimeMillis() {
            return now;
        }
    }
}
