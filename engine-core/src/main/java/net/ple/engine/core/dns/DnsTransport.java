package net.ple.engine.core.dns;

import java.io.IOException;

/** Sends one DNS query and returns the raw response bytes. Implementations must be thread-safe. */
public interface DnsTransport {

    /**
     * @param query encoded query (see {@link DnsMessage#query})
     * @return raw response; validation of id and question is done by the caller
     */
    byte[] exchange(byte[] query) throws IOException;

    /** Short description for logs, e.g. {@code udp:1.1.1.1:53}. */
    String describe();
}
