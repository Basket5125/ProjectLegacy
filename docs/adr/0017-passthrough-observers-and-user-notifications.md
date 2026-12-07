# ADR-0017: Passthrough observers and user notifications for tweaks

- **Status:** accepted
- **Date:** 2026-12-07
- **Phase:** 5

## Context

The Allegro tweak (`net.ple.allegro` 0.2.0) can use `edge.allegro.pl`, the API of today's Allegro app. Edge is
behind DataDome: without a valid `datadome` cookie it answers `403` with `{"url":"https://geo.captcha-delivery.com/
captcha/..."}` (verified with a plain request, 2026-12-07). Decompiled Allegro 9.98 shows no request signing or
attestation for anonymous listing calls (only User-Agent, the `datadome` cookie of the DataDome SDK and the
server-issued `wdctx` cookie); the app itself opens the captcha for the user when edge redirects to it.

PLE must not bypass, emulate or forge anti-bot checks. The only accepted path: **the user passes the check
himself in a real browser**, and the tweak reuses the resulting cookie with that browser's User-Agent. For this,
SDK 1 lacked two things: a tweak could not see passthrough traffic (where the browser receives the cookie), and
could not tell the user to open a page.

## Decision

Two additive SDK 1 calls (no `sdkVersion` bump; only engine implementations of `TweakContext` exist):

1. `TweakContext.observePassthrough(host, PassthroughObserver)`. Only for a non-wildcard host the tweak declares
   in `intercept` (otherwise `IllegalArgumentException`). After the engine forwards an unmatched request on that
   host to the real server (`mode: passthrough`, or paths outside a narrower `handle` rule), each observer gets
   host, path, request headers and status + response headers (lower-case names). Read-only: no bodies, no changes;
   observer exceptions are logged and swallowed. Observers are dropped when the tweak is unloaded.
2. `TweakContext.notifyUser(title, text, url)`. The engine shows a dismissible notification; a tap opens the http(s)
   `url` through `ACTION_VIEW` in a chooser (the user's browser). At most one per tweak every 10 minutes; returns
   `false` when rate-limited.

TLSFix (ADR-0016) already hands connections whose SNI is a tweak host to the tweak server, so a host declared as
`passthrough` reaches the observer also when TLSFix is on, and still goes to the real server.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| Tweak handles allegro.pl itself and proxies with `ctx.upstream()` | no engine change | re-implements the passthrough (redirects, compression, streaming, cookies) in a tweak | fragile; browser traffic would break |
| Generate DataDome tokens / solve the captcha automatically | no user step | bypasses an anti-bot system | forbidden |
| Only a pasted cookie in settings | no engine change | copying a cookie on an old phone is hard | kept as the fallback, not the main path |

## Consequences

- Tweaks see headers (including cookies) of declared passthrough hosts. The manifest's `intercept` list already
  tells the user which hosts a tweak touches; nothing undeclared is visible.
- The browser's cookie may still be refused by edge (DataDome may tie it to the browser or the web key). Then the
  tweak keeps asking for verification; the API backend with developer keys stays available.

## Verification

- JVM: `EdgeTest` (cookie parsing, capture with User-Agent, settings fallback, edge listing to the old model).
- Device (Galaxy S4, 4.4.2, TLSFix on): search in Allegro 4.0.1 without a cookie shows the Polish message and the
  notification; tapping it opens a browser chooser, then allegro.pl (Firefox has its own CA store and refuses the
  PLE certificate; Chrome and the stock browser use the system store). In Chrome, allegro.pl was let in without a
  check; DataDome's page script set the `datadome` cookie, the next page load sent it in `Cookie`, the tweak
  captured it and the old app's search for "rower" returned edge results with pictures. A run where the user has
  to solve a captcha first: **not verified** (needs the user).
