package net.ple.engine.core.dns;

import java.io.IOException;

/** Malformed DNS message. */
public final class DnsFormatException extends IOException {

    private static final long serialVersionUID = 1L;

    public DnsFormatException(String message) {
        super(message);
    }
}
