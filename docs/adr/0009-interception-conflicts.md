# ADR-0009: Interception conflicts and extension (`extends`)

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 1

## Context

The engine is the single owner of the ports and rules (prompt §3). Two enabled tweaks declaring the same traffic
in `handle` mode would produce non-deterministic behaviour. At the same time the "library + extension" pattern is
real: e.g. `core-pinterest` handles login and the feed, and a separate tweak adds support for boards on the same host.

## Decision

**Two `intercept` entries overlap** (A from package P, B from package Q, P ≠ Q) when all of these hold:

1. the hosts overlap: equal; or a wildcard `*.d` covers a host ending in `.d`; or two wildcards
   one of which is a suffix of the other (`*.a.d` and `*.d`),
2. the intersection of `schemes` is non-empty and the intersection of `ports` is non-empty,
3. some prefix from A's `paths` is a prefix of some prefix from B's `paths`, or vice versa
   (comparison on a segment boundary: `/v3` covers `/v3/x` and `/v3`, but not `/v35`).

**Rules for enabled packages:**

| A \ B | `handle` | `passthrough` |
|---|---|---|
| `handle` | conflict, unless extension | conflict, unless extension |
| `passthrough` | conflict, unless extension | allowed (same effect) |

**Extension:** entry B extends entry A when entry B has `"extends": "<id P>"` **and** Q has P in `depends`
(directly). The overlap is then allowed, and at runtime (Phase 2) the router applies this order:
the most specific route wins; on a tie the extending package's (Q) route wins. Traffic on the overlapping hosts
that Q does not handle goes to P.

A conflict is reported with: both packages, both entries (`$.intercept[i]`), the common part (host, schemes, ports, paths).

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| Numeric priorities in the manifest | authors racing for the "highest priority", no explicit relation |
| Conflict only at host level (without `paths`) | blocks sensible coexistence of tweaks for different parts of one API |
| Last enabled wins | non-deterministic, hard for the user to understand |
| `extends` without requiring `depends` | extension without a guarantee that the base package is present |

## Consequences

- `paths` in the manifest is a declaration for conflict purposes; Phase 2 MUST reject registering a route outside
  the declared `host`/`paths` (otherwise the declaration would be an empty promise).
- The resolver checks interception conflicts for the **target** set of enabled packages of the plan.

## Addendum (2026-12-06): unmatched paths on shared hosts

Interception takes over a whole host name (hosts file or fake DNS), so a host must keep working for every path no
tweak handles. The engine therefore forwards unmatched requests to the real server (passthrough) on every
intercepted host, unless a `handle` rule covers the host's root path `"/"` (the tweak owns the whole host; unmatched
requests get 404 and a log entry). Explicit `mode: passthrough` rules keep working as before.

Consequence: several tweaks can share one host with disjoint `handle` path prefixes and no passthrough rule of their
own — e.g. genie-news (`www.google.com` `/m/appreq`, `/m/gne/`) and youtube-gdata (`www.google.com`
`/youtube/accounts/`). Before this change genie-news declared a `passthrough` rule for `"/"`, which overlapped any
other tweak's `handle` rule on that host and made the two uninstallable together. genie-news 0.1.1 drops that rule.
Implemented in `net.ple.engine.core.route.PassthroughPolicy` (tested in `PassthroughPolicyTest`).
