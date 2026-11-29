package net.ple.engine.core.tls;

import java.util.Collections;
import java.util.List;

/** Result of {@link ClientHelloParser#parse}: what the client offered before the TLS handshake starts. */
public final class ClientHello {

    /** Parse outcome. */
    public enum Status {
        /** More bytes are needed to decide. */
        NEED_MORE,
        /** A complete TLS ClientHello was parsed. */
        CLIENT_HELLO,
        /** SSLv2-compatible ClientHello (old clients); carries no extensions, hence no SNI. */
        SSLV2_HELLO,
        /** The first bytes are not a TLS handshake (e.g. plain HTTP on the TLS port). */
        NOT_TLS,
        /** TLS framing present but the ClientHello is malformed or exceeds the peek limit. */
        MALFORMED
    }

    private final Status status;
    private final String serverName;
    private final int legacyVersion;
    private final List<Integer> supportedVersions;
    private final boolean alpnOffered;
    private final int length;
    private final String problem;

    ClientHello(Status status, String serverName, int legacyVersion, List<Integer> supportedVersions,
            boolean alpnOffered, int length, String problem) {
        this.status = status;
        this.serverName = serverName;
        this.legacyVersion = legacyVersion;
        this.supportedVersions = supportedVersions == null ? Collections.<Integer>emptyList()
                : Collections.unmodifiableList(supportedVersions);
        this.alpnOffered = alpnOffered;
        this.length = length;
        this.problem = problem;
    }

    static ClientHello of(Status status, String problem) {
        return new ClientHello(status, null, 0, null, false, 0, problem);
    }

    public Status status() {
        return status;
    }

    /** SNI host name in lower case without trailing dot, or {@code null} if absent or not a valid DNS name. */
    public String serverName() {
        return serverName;
    }

    /** {@code legacy_version} of the ClientHello, e.g. {@code 0x0301} for TLS 1.0; 0 if not parsed. */
    public int legacyVersion() {
        return legacyVersion;
    }

    /** Versions from the {@code supported_versions} extension (TLS 1.3 clients); empty if absent. */
    public List<Integer> supportedVersions() {
        return supportedVersions;
    }

    public boolean alpnOffered() {
        return alpnOffered;
    }

    /** Number of bytes (records) the ClientHello occupied. */
    public int length() {
        return length;
    }

    /** Human-readable reason for {@link Status#MALFORMED} / {@link Status#NOT_TLS}, else {@code null}. */
    public String problem() {
        return problem;
    }
}
