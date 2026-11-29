package net.ple.engine.core.spi;

import java.net.InetAddress;

/**
 * Maps the unique loopback address assigned to each intercepted host ({@code 127.80.x.y}, prompt §5.1) back to
 * the host name. Used when a client sends no SNI. Must be thread-safe.
 */
public interface HostAddressMap {

    /** @return host for the local address the client connected to, or {@code null} if unknown */
    String hostFor(InetAddress localAddress);
}
