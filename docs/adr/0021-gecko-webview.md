# ADR-0021: Replacing the system WebView with GeckoView

- **Status:** accepted
- **Date:** 2027-01-01

## Context

The WebView of Android 4.x cannot show most of today's sites, and it is part of the system, so it cannot be updated. We
have a build of GeckoView 162 that runs on Android 4.1 and later. Apps create `android.webkit.WebView`, which passes
everything to a hidden `WebViewProvider` that a static field in `WebViewFactory` supplies.

## Decision

1. Set that field in the zygote, before any app is forked. Each app then decides at its first WebView whether it gets
   Gecko.
2. Get into the zygote through `app_process`: one unused library name in it is changed to ours.
3. Run Gecko in one app of its own. Messages, touches and the drawing surface go over binder.
4. Keep the apps apart: each app's sessions have their own `contextId`, and the service identifies the caller by uid.
   Gecko accepts a bad certificate for everybody once one app did, so the bridge extension asks each app separately.

## Consequences

- One engine for all apps costs about 250 MB of memory while in use (Galaxy S4), not that much per app.
- A broken `app_process` would stop Android from starting. Hence the trial run before it is replaced, the rename as the
  last step, the saved original, and the limit on zygote starts.
- Google Play services, the system itself and browsers always keep the phone's WebView.
- The zygote part is shared with TLSFix since [ADR-0022](0022-system-tls.md), see `tweaks/zygote`.
- Gecko cannot list cookies for one app, so an extension copies them from the traffic for `CookieManager`.
- The CPU draws by default: with the Galaxy S4's graphics driver, small icons are sometimes drawn wrong.

## Alternatives

| Option | Why not |
|---|---|
| Change `framework.jar` | every preoptimized file on the phone depends on its checksum |
| Load Gecko into each app | about 200 MB per app, and its library would have to run inside foreign processes |
| Xposed | another framework to install, and it does the same to `app_process` |
