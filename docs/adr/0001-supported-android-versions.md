# ADR-0001: Supported Android versions (API 9–22)

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 0

## Context

P:Le restores old, unmodified apps by intercepting their network traffic. The target apps and devices come from
the Android 2.3–5.1 era. We need to settle:

- `minSdkVersion` — the oldest system on which the engine and the manager run,
- `targetSdkVersion` — how the system treats the app (permissions, background limits),
- the upper bound of official support.

Facts relevant to the decision:

- The key upstream libraries have a floor of API 9: OkHttp 3.12.x (the last branch for Android 2.3+) and
  Conscrypt (declared support from Gingerbread). Runtime verification — ADR-0004.
- Android 2.3 (API 9) is the first version in which `HttpsURLConnection` sends SNI.
  The P:Le engine also identifies the host by the local socket address (unique `127.80.x.y`), so a client
  without SNI is **not** a blocker in itself — the libraries and the framework API are what decide.
- API 9 brings, among others, `StrictMode`, `DownloadManager`, and NIO/SSL fixes relevant to the engine.
- `startForeground` exists since API 5, `KeyChain` since API 14, `VpnService` since API 14 — all within range
  or behind a guard.
- Apps with `targetSdkVersion` < 23 get their permissions at install time (no runtime permissions).

## Decision

- `minSdkVersion = 9` (Android 2.3).
- `targetSdkVersion = 22` (Android 5.1) — no runtime permissions, no background limits from API 26+.
- Official support: API 9–22. API 23+ (6.0+) — "may work", untested and without guarantees.
- Android 2.1/2.2 (API 7–8) — **out of scope**.
- Lint `NewApi` and `InlinedApi` as errors; every API > 9 behind `Build.VERSION.SDK_INT` with a fallback.
- Test matrix: emulators API 10, 16, 19, 22 (x86, `default` images with `adb root`)
  + a physical Sony Xperia Arc S (ARMv7, 512 MB RAM).

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| minSdk 7/8 (2.1/2.2) | more old devices | no OkHttp 3.12 and Conscrypt, no SNI in the client, poorer API | cost of maintaining two network stacks |
| minSdk 14 (4.0) | KeyChain, VpnService, Holo without guards | excludes 2.3 — a large share of target devices | contradicts the project goal |
| targetSdk 23+ | — | runtime permissions, Doze, background limits | no benefit for target devices |

## Consequences

- Code must run on Dalvik from Android 2.3: 65,536-method limit in one DEX, LinearAlloc (~5 MB on 2.x),
  no multidex — budget monitored in CI (ADR-0008).
- No AndroidX/AppCompat; UI on the framework (Holo from API 11 via `values-v11`).
- Pure-Java modules must be checked against API 9 outside Android lint (ADR-0003).
- On 6.0+ the app may work, but reports from those versions are not a priority.

## Verification

- API 9 support of OkHttp 3.12.x: OkHttp 3.x changelog and the announcement "OkHttp 3.13 Requires Android 5+".
- Installing and starting an empty app on API 10 and 22 — the Phase 0 completion criterion, result in ADR-0002.
