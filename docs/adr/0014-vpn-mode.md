# ADR-0014: VPN mode without root (Phase 5)

- **Status:** accepted
- **Date:** 2026-12-05
- **Phase:** 5

## Context

Without root, P:Le cannot edit `/system/etc/hosts`, iptables or the system CA store. Android 4.0+ offers
`VpnService`: an app-owned TUN interface that receives the traffic routed to it. Apps targeting API < 24 (all old
apps) trust CAs in the user store, which KeyChain can install (the system then requires a screen lock).

## Decision

1. **Narrow VPN.** The TUN interface `10.111.0.1/32` routes only the P:Le pool `10.112.0.0/16` and the fake DNS
   server `10.111.0.53`, which is the VPN's only DNS server. Other traffic does not enter the VPN.
2. **Fake DNS.** For intercepted hosts (exact or wildcard rules) it answers with a pool address in `10.112.0.0/16`.
   Wildcards work here, unlike in the hosts-file mode. Every other query is forwarded unchanged to real DNS servers
   over protected UDP sockets, and the reply is relayed back with the same id.
3. **Userspace TCP in pure Java** (`engine-core`, `net.ple.engine.core.vpn`). It terminates TCP connections to pool
   addresses on ports 443 and 80 (minimal server-side state machine: SYN, ACK, data, FIN/RST, retransmission of our
   segments, receive window) and relays the bytes to the engine's local server. The pool address identifies the
   host for clients without SNI.
4. **Engine sockets are protected** (`VpnService.protect`), including upstream DNS and HTTP, so they never loop
   into the VPN.
5. **Mode selection.** Root available → root mode (hosts + iptables/forwarder, system CA). Otherwise, on API 14+ →
   VPN mode (user CA via KeyChain). The `vpn` capability and `ca_trust` (user store) report `NEEDS_SETUP` until the
   user has accepted the VPN consent dialog and installed the CA.

## Alternatives

| Option | Why not |
|---|---|
| tun2socks / lwIP over JNI | native builds for armeabi/armeabi-v7a/x86 with an old NDK, a C dependency to maintain; Java is fast enough for one old app's traffic |
| Full-tunnel VPN (route everything) | all of the phone's traffic would pass through P:Le — against prompt §10 (only declared hosts) and slow on old CPUs |
| Proxy settings (Wi-Fi proxy) | many old apps ignore proxies; no DNS control |

## Consequences

- Only one VPN can be active system-wide. P:Le detects another active VPN and tells the user.
- On Android 4.0–4.3 the VPN consent dialog and the KeyChain screen-lock requirement are user actions. The UI must
  guide through both.
- IPv6 is not intercepted. Clients that prefer AAAA fall back to A because the fake DNS returns no AAAA for
  intercepted hosts.
