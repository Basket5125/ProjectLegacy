# ADR-0016: System-wide TLS upgrade (TLSFix)

- **Status:** accepted; replaced on Android 4.1 to 4.4 by [ADR-0022](0022-system-tls.md)
- **Date:** 2026-12-07
- **Phase:** 5

## Context

Old Android (2.3–4.4) speaks TLS 1.0 (4.1–4.4 have TLS 1.2 code but most apps never turn it on) and ships root CA
lists that miss today's roots. Most current servers require TLS 1.2/1.3, so almost every app's HTTPS fails, not just
the few old apps PLE has tweaks for. Tools such as iOS TLSFix and Wolfius (GPL-3; only its README was read, no
code was used) solve this with a local man-in-the-middle that re-encrypts every connection with modern TLS.

PLE's rule so far: "intercept only the hosts a tweak declares" (prompt §5, ADR-0009). The user explicitly asked for
a system-wide upgrade, which breaks that rule. This ADR makes the exception explicit, narrow and opt-in.

What PLE already has: a CA trusted by the system (`ca_trust`), per-host leaf certificates, ClientHello/SNI parsing,
an upstream stack with Conscrypt 2.5.3 (TLS 1.2/1.3 on API 9+) and the Mozilla CA bundle (ADR-0004), its own DNS,
and in root mode a `nat` table chain with per-host DNAT (ADR-0013).

## Decision

1. **New capability `intercept_all_tls`** (format spec §2.9). A manifest that requires it may have an empty
   `intercept`. The engine enforces three gates:
   - only packages **signed by a trusted key** may carry it (inspect shows an error, install refuses, even in
     developer mode);
   - installing, updating (when the new version adds it) or enabling such a tweak needs an explicit
     `allowAllTraffic=true` in the request (Messenger key `allowAllTraffic`); without it the engine refuses with
     `SecurityException`. The flag is per operation, not stored: a tweak re-enabled after being disabled needs it
     again. Tweaks that were enabled keep running across engine restarts;
   - the UI asks **twice**: (1) a checkbox "I understand this tweak can see all my HTTPS traffic" next to a
     plain-language warning (Install / Continue stays disabled until it is ticked: the install wizard's last step,
     or a dialog in Browse, Updates and the enable toggle), then (2) a modal "Give <name> access to all network
     traffic?" with Cancel (focused) / Allow.
2. **Flow** (root mode): a `PLE_TLSFIX` chain in `nat`, jumped to from `OUTPUT` *after* `PLE_OUTPUT`, DNATs every
   remaining TCP connection to port 443 to `127.0.0.1:18444`, where `TlsFixServer` runs. Per connection:
   - peek the ClientHello. With SNI: if an enabled tweak intercepts the host, relay the raw bytes to that tweak's
     listener (`127.80.x.y:18443`); otherwise
   - open a fresh upstream connection **first**: own DNS, Conscrypt, TLSv1.3/TLSv1.2 only, chain verified against
     the bundled Mozilla set during the handshake, host name checked with OkHttp's verifier afterwards;
   - only if that succeeded, finish the app's handshake with a PLE leaf for the SNI host and relay bytes both ways.
     **Verification is never downgraded:** if upstream verification fails, the app's handshake is never completed,
     the connection is closed and `host: upstream refused (reason)` is logged.
3. **Precedence:** tweak hosts already resolve to `127.80.x.y` through the hosts file and are DNATed by
   `PLE_OUTPUT`; `PLE_TLSFIX` returns early for `127.0.0.0/8`. An app that bypasses the hosts file but sends a tweak
   host in SNI still reaches the tweak (raw relay above). TLSFix is the fallback for everything else.
4. **Selection (allowlist, since tlsfix 0.2.0)** — only connections of the apps the user selected are
   redirected (`-m owner --uid-owner <uid> -j DNAT`, one rule per selected uid, verified on the Galaxy S4).
   The selection is the tweak setting `includedApps` (package names, resolved to uids by the engine, re-applied
   on save), edited in the manager with a list of all installed apps. The pseudo entry `@mediaserver` selects
   Android's media server (uid 1013), which opens the HTTPS links of streamed video and audio. Never redirected,
   even when selected (`RETURN` rules first):
   - PLE's own uid — the engine's upstream sockets are never redirected (no loops);
   - uid 0 (root daemons, PLE's own `su` helpers);
   - loopback, RFC 1918 and link-local destinations (LAN devices often use self-signed certificates).
   With nothing selected the chain holds only `RETURN` rules. Apps with their own trust store or certificate
   pinning (Firefox, some banking apps) reject the PLE leaf — the log says "app refused the PLE certificate";
   the user leaves them unselected. (Before 0.2.0 every app was redirected except an `excludedApps` list.)
5. **Clients without SNI and non-TLS traffic on 443** are not decrypted. The engine reads the original destination
   from the kernel's conntrack table (`/proc/net/nf_conntrack`, through the root shell — Java has no
   `SO_ORIGINAL_DST` and PLE has no native code) and relays the raw TCP stream there unchanged. If the destination
   cannot be found the connection is closed. Consequence: SNI-less clients (Apache HttpClient on Android ≤ 4.4) get
   no upgrade and still fail against TLS 1.2-only servers; browsers' "fallback without SNI" retries reach the
   server directly and are verified by the app itself.
6. **VPN mode:** not supported in this version (`check()` reports "root mode only"). The VPN routes only
   `10.112.0.0/16`; routing all traffic through the userspace TCP stack on old phones is a separate, larger change.
7. **Limits for old phones:** at most 48 concurrent connections (2 threads each, 128 KiB stacks, 8 KiB relay
   buffers); more are closed and logged. Idle connections end after 5 minutes without traffic in either direction.
   Leaf contexts are cached per host (as in `EngineServer`). IPv6 is not redirected.
8. **Privacy:** everything is decrypted in the engine process on the phone only; nothing is recorded or sent
   elsewhere. Logs hold the host name (or IP for pass-through) and the result — never URLs, headers or bodies.
   Successful upgrades are logged at DEBUG.
9. Disabling the last such tweak tears down `PLE_TLSFIX` (all jumps, then the chain) and stops the server.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| Wildcard `intercept` (`*`) | no new capability | wildcards need VPN mode; hides the scope behind syntax | the scope must be explicit and gated |
| Feature (`features[]`) with `withoutNote` | non-root users can install | the tweak does nothing without it | top-level `requires` refuses honestly in VPN mode |
| Mint the leaf from the upstream certificate's names for SNI-less clients | would upgrade Apache HttpClient too | more PKI code, wildcard leaves | later, if needed |
| Native `getsockopt(SO_ORIGINAL_DST)` | no root shell call per SNI-less connection | first native code in PLE, per-ABI builds | conntrack via the existing root shell is enough |

## Consequences

- Any trusted tweak with this capability sees all HTTPS traffic of all non-excluded apps. The signing gate, the
  double confirmation and the engine-side check keep this from happening silently.
- Apps that pin or ship their own CAs break while TLSFix is on; the user must exclude them.
- Every SNI-less connection costs one root-shell `grep` of conntrack (~20 ms), serialised on the engine's su session.

## Verification

Rooted Galaxy S4, Android 4.4.2, root mode (iptables `nat` with per-host DNAT), PLE debug build, tweak
`net.ple.tlsfix` 0.1.0 signed with the E2E key, installed through the install wizard (checkbox + modal):

- Samsung browser: `https://www.howsmyssl.com/a/check` reports `"tls_version":"TLS 1.3"`; github.com loads
  (log: `upgraded (TLSv1.3)`).
- `https://expired.badssl.com/` — upstream refused, app handshake aborted (urlconnection
  `SSLHandshakeException`); `https://tls13.1d.pw/` (certificate expired 2026-11-22) — refused as well.
- Test app (HttpURLConnection, with SNI) → `https://api.github.com/zen`: 200 with TLSFix; with the app in
  `excludedApps` the same request fails as on stock 4.4 (`SSLProtocolException`). Apache HttpClient (no SNI) →
  passed through to the conntrack destination, fails as before (expected, item 5).
- Tweak still works with TLSFix on: `gdata.youtube.com` feed via the youtube-gdata tweak → 200 for both clients.
- Engine gate: `ENABLE` without `allowAllTraffic` → `SecurityException`; with it → enabled. Disable removes the jump
  and the chain.
- Not verified: Android 2.3 (iptables 1.3.7 owner match), VPN mode (unsupported), IPv6.
