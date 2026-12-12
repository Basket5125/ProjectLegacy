# ADR-0019: Per-app interception scope (root, iptables mode)

- **Status:** accepted
- **Date:** 2026-12-12
- **Phase:** 5

## Context

Interception maps a host to a 127.80.x.y address in `/system/etc/hosts` and DNATs that address to the engine
(ADR-0013). This applies to every app on the device. When a tweak takes over `www.google.com` for one old app
(for example genie-news), a modern browser that opens `google.com` also gets the engine's certificate and
the tweak's routes. The browser then fails.

## Decision

In root mode with iptables, a host is intercepted only for the apps of the tweaks that claim it:

- The allowed uids for an address are the union of the `targets` of every enabled tweak that intercepts the host,
  plus the new optional intercept field `apps` (extra package names, or `@mediaserver` for uid 1013).
- `PLE_OUTPUT` first holds `-m owner --uid-owner UID` DNAT rules to the engine ports (443, 80, 5222) for each
  allowed uid. Generic rules follow and send ports 443 and 80 to the passthrough ports 18445 and 18081.
- `PassthroughServer` listens on those ports on every 127.80.x.y address. It finds the host from the local address,
  connects through the engine's own DNS, and pipes bytes unchanged. It does not decrypt, read or log traffic.
- Every scoped tweak also gets an engine-level setting `ple.scopeApps`. In the tweak's details it opens the app
  picker, so the user can add more apps to the scope. Saving it re-applies the iptables rules.
- A host stays unscoped (intercepted for all apps) if any tweak intercepting it has no `targets`.
- If the owner match is unavailable, `RedirectCapability` logs a warning and falls back to unscoped rules.
- Forwarder and VPN modes stay unscoped.

## Consequences

- Other apps reach the real server for scoped hosts, so their TLS works with the real certificate.
- A tweak must list every helper process that has to reach its routes. Examples are the GSF and GMS for
  `/auth` and `/checkin`, and the media server for streams.
- Uids are resolved when the system is applied. If a target app is installed later, it is intercepted only after the
  next apply (enabling a tweak or restarting the engine).
