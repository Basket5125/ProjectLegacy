# ADR-0014: VPN mode without root (Phase 5)

- **Status:** accepted
- **Date:** 2026-12-05
- **Phase:** 5

## Context

Without root, PLE cannot edit `/system/etc/hosts`, iptables or the system CA store. Android 4.0+ offers
`VpnService`: an app-owned TUN interface that receives the traffic routed to it. Apps targeting API < 24 (all old
apps) trust CAs in the user store, which KeyChain can install (the system then requires a screen lock).

## Decision

1. **Narrow VPN.** The TUN interface `10.111.0.1/32` routes only the PLE pool `10.112.0.0/16` and the fake DNS
   server `10.111.0.53`, which is the VPN's only DNS server. Other traffic does not enter the VPN.
2. **Fake DNS.** For intercepted hosts (exact or wildcard rules) it answers with a pool address in `10.112.0.0/16`.
   Wildcards work here, unlike in the hosts-file mode. Every other query is forwarded unchanged to the active network's
   configured DNS servers (captured before the VPN starts) over protected UDP sockets, and the reply is relayed back
   with the same id.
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
| Full-tunnel VPN (route everything) | all of the phone's traffic would pass through PLE — against prompt §10 (only declared hosts) and slow on old CPUs |
| Proxy settings (Wi-Fi proxy) | many old apps ignore proxies; no DNS control |

## Consequences

- Only one VPN can be active system-wide. PLE detects another active VPN and tells the user.
- On Android 4.0–4.3 the VPN consent dialog and the KeyChain screen-lock requirement are user actions. The UI must
  guide through both.
- IPv6 is not intercepted. Clients that prefer AAAA fall back to A because the fake DNS returns no AAAA for
  intercepted hosts.

## Addendum (2026-12-05, implementation of the userspace stack)

- **Implementation:** `net.ple.engine.core.vpn.UserspaceVpnStack` (pure Java, API 9) with `Packets` (IPv4/UDP/TCP
  codec and checksums), `DnsResponder` (single-question queries, A answers with TTL 60) and `TcpFlow` (one
  connection). Threads: one TUN reader, one 100 ms timer (retransmissions, idle timeout, lingering), a DNS
  forwarding pool (1–4 threads, queue 64), and two threads per TCP flow (engine writer and reader). Limits: 256
  concurrent flows; idle timeout 5 min; up to 10 retransmissions with RTO 250 ms → 8 s (exponential backoff).
- **TCP behaviour:** MSS 1360, window 65,535 without scaling. Out-of-order segments are dropped and re-ACKed.
  Retransmission sends the first unacknowledged segment on RTO and on three duplicate ACKs, then the next hole
  immediately on each partial ACK (NewReno-style). Window updates are sent when the receive buffer reopens, and
  zero-window probes are sent when the app's window is closed. Half-close is supported in both directions. RST is
  sent for unknown connections and on errors. After a full close the flow lingers 5 s to re-ACK a retransmitted FIN.
- **DNS:** intercepted names (exact, or the longest matching wildcard suffix with at least one label before it) get
  an A answer with the pool address. AAAA and other types for intercepted names get NOERROR with an empty answer.
  Everything else is forwarded unchanged to `VpnConfig.upstreamDns` over a fresh protected UDP socket per query
  (2 s timeout per server, reply matched by source and id); failure is answered with SERVFAIL.
- **Host identification for clients without SNI (decision):** the engine listens on the per-host loopback
  addresses `127.80.a.b` exactly as in root mode. The Android side assigns each intercepted host the pool address
  `10.112.a.b` with the **same last two octets** as its engine address. `UserspaceVpnStack` relays a connection to
  `10.112.a.b:443/80` to `127.80.a.b` on the engine's TLS/HTTP port, so the engine's `HostAddressMap` (local
  address → host) works unchanged and no new SPI is needed. If the mirror address is unreachable, the configured
  `VpnConfig.tlsTarget`/`httpTarget` is used. `setLoopbackMirror(false)` disables the mirror; this is meant for
  desktop JVM tests, where only `127.0.0.1` exists on `lo0`. `hostFor(pool)` returns the host (wildcards as
  `*.suffix`) for status and logs.
- **Verified on the JVM** (`engine-core` tests, an in-memory TUN and a userspace test client):
  - packet codec vectors and checksums;
  - fake DNS answers, AAAA handling and wildcards;
  - forwarding over a protected socket, and SERVFAIL when the upstream is silent;
  - 1 MB echo both ways with a clean FIN close (about 0.05 s);
  - 128 KB with every 7th packet lost in both directions (about 10 s);
  - an app RST closes the engine side;
  - 20 concurrent flows;
  - an unknown destination is reset;
  - the loopback mirror mapping.
- **Not yet verified on a device.**

## Addendum (2026-12-05, Android side and E2E)

- `PleVpnService` (process `:engine`) builds the interface described above, starts `UserspaceVpnStack` and runs as a
  foreground service. `VpnController` maps each host's engine address `127.80.a.b` to pool address `10.112.a.b`,
  so one allocation serves both modes.
- Mode selection: root mode if a `su` binary is found, otherwise VPN mode on API 14+, otherwise unsupported.
  Settings has "Use VPN mode even with root" (refused while any tweak is enabled). In VPN mode the implicit
  capabilities of a tweak are `vpn` (+ `ca_trust` for HTTPS). Tweaks that explicitly require `root`, `hosts` or
  `iptables_redirect` stay unavailable. Wildcard hosts are accepted only in VPN mode.
- `ca_trust` in VPN mode checks `AndroidCAStore` for a `user:` entry with the PLE CA. Apps cannot remove a user
  CA, so teardown leaves it and logs where the user can remove it.
- The System screen guides the user: 1. Allow VPN (`VpnService.prepare`), 2. Install certificate (KeyChain, screen
  lock required), 3. Turn a tweak on.
- E2E `scripts/e2e.sh <avd> --no-root`: the engine is switched to VPN mode, the consent dialog is accepted through a
  debug-only activity plus uiautomator taps (after dismissing the emulator keyguard), and the CA is copied into the
  user store directly as a stand-in for the KeyChain screen. The user store is `/data/misc/keychain/cacerts-added`
  up to API 20 and `/data/misc/user/0/cacerts-added` from API 21.
- Results: API 16 and API 22 emulators pass (both old clients get HTTP 200, the VPN interface is gone after
  disable). API 19 emulator: `establish()` fails with `interface fwmark rule add tun0 … Failed to add fwmark rule`.
  Android 4.4 routes VPN traffic with fwmark rules that the emulator kernel lacks; this is an emulator limit, and
  real 4.4 devices are to be verified on hardware.
