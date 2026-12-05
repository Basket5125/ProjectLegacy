/**
 * Userspace network stack for the non-root VPN mode (Phase 5, ADR-0014): reads IPv4 packets from a TUN device,
 * answers DNS for intercepted hosts with pool addresses, terminates TCP connections to pool addresses and relays
 * them to the engine's local TLS/HTTP server. Pure Java, API 9 — the Android side only supplies the TUN streams and
 * socket protection.
 *
 * <p>Contract (coordinator): {@link net.ple.engine.core.vpn.VpnStack}, {@link net.ple.engine.core.vpn.VpnConfig},
 * {@link net.ple.engine.core.vpn.SocketProtector}. Implementation: Phase 5 fork V1.
 */
package net.ple.engine.core.vpn;
