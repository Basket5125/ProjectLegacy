package net.ple.engine.core.vpn;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;

/**
 * Contract of the userspace stack (Phase 5 fork V1 implements it; the Android VpnService drives it).
 *
 * <ul>
 *   <li>{@code VpnStack(InputStream tunIn, OutputStream tunOut, SocketProtector protector, EngineLog log)} — one IPv4
 *       packet per read()/write() call, as with an Android TUN file descriptor;</li>
 *   <li>{@code void start(VpnConfig config)} — starts the reader thread and workers; returns immediately;</li>
 *   <li>{@code void update(VpnConfig config)} — atomically swaps the host map (DNS answers, relay targets);</li>
 *   <li>{@code void stop()} — closes all relayed connections and threads; idempotent;</li>
 *   <li>{@code String hostFor(InetAddress poolAddress)} — pool address → host (the engine's HostAddressMap uses
 *       it to identify SNI-less clients: relayed connections should come from a source the engine can map, see
 *       ADR-0014 — the implementation documents how the original pool address is conveyed).</li>
 * </ul>
 * Scope: IPv4; TCP to pool addresses on ports 443/80; UDP/53 to {@link VpnConfig#dnsAddress}. Everything else that
 * reaches the TUN is dropped (the VPN routes only the pool and the DNS address).
 */
public interface VpnStack {

    void start(VpnConfig config);

    void update(VpnConfig config);

    void stop();

    /** @return host for a pool address, or {@code null} */
    String hostFor(InetAddress poolAddress);

    /** Stats line for the System screen: packets in/out, open TCP flows, DNS answered/forwarded. */
    String stats();
}
