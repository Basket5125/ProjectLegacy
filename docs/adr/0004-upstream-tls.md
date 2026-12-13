# ADR-0004: TLS for upstream connections — OkHttp 3.12.13 + Conscrypt 2.5.3 + own CA bundle

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 0 (implementation in Phase 2)

## Context

Tweak handlers connect to **current** APIs (upstream). Today's servers require
TLS 1.2+ and new cipher suites, and their certificates often chain to ISRG Root X1 (Let's Encrypt).

Measured in the Phase 0 spike (x86 emulators API 10/16/22 + Sony Xperia Arc S LT18i, 2.3.4, ARMv7):

| Variant | API 10 emu | LT18i (2.3.4) | API 16 | API 22 |
|---|---|---|---|---|
| Platform TLS (OkHttp, howsmyssl) | TLS 1.0, `TLS_RSA_WITH_AES_128_CBC_SHA` | TLS 1.0 | TLS 1.0 | TLS 1.2 ECDHE-GCM |
| Platform TLS → Let's Encrypt server | ❌ `tlsv1 alert protocol version` | ❌ | ❌ | ✅ |
| System CA store — ISRG Root X1 | ❌ missing | ❌ missing | ❌ | ❌ |
| **Conscrypt 2.5.3** | ❌ **SIGSEGV in `libconscrypt_jni.so`** (BoringSSL init, `pthread_once`) | ✅ **TLS 1.3** `TLS_CHACHA20_POLY1305_SHA256`; LE: TLS 1.2 ECDHE-RSA-AES128-GCM | ✅ TLS 1.3 | ✅ TLS 1.3 |

Further facts:

- OkHttp 3.12.x is the last branch for API 9+ (3.13+ requires API 21). Last release: 3.12.13.
- `conscrypt-android` **2.5.3 is the last version with `minSdk 9`** (2.6.x+ has `minSdk 21`).
  ABIs in the AAR: `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64` — **no `armeabi` (ARMv5)**.
  `.so` ~1.3 MB for `armeabi-v7a`.
- OkHttp 3.12 does **not** pick Conscrypt by itself (the platform stays `AndroidPlatform`) — an
  `SSLContext` from the Conscrypt provider must be passed in.
- Conscrypt 2.5.3 on Android **does not provide a `TrustManagerFactory`** ("PKIX implementation not found").
- A Conscrypt crash is a native signal — **it cannot be caught in Java**.
- The factory Xperia's clock was set to 1980-01-06 → validity checks of real certificates
  fail ("not valid until …"). On old phones this is a common state (dead RTC battery, no NITZ).

## Decision

1. **Upstream client:** OkHttp **3.12.13** + Okio **1.15.0**.
2. **TLS provider:** `conscrypt-android` **2.5.3** (pinned — higher versions are ruled out by minSdk).
   `SSLContext.getInstance("TLS", conscryptProvider)` passed explicitly to
   `OkHttpClient.Builder.sslSocketFactory(factory, trustManager)`. We do **not** install Conscrypt
   as a global provider (`insertProviderAt`) — we do not change the behaviour of the rest of the process.
3. **Trust:** our own `X509TrustManager` built from the bundled **Mozilla CA bundle**
   (curl.se, pinned SHA-256, updated by a script; MPL-2.0). The system store is not used
   for upstream. The bundle is parsed once and cached (parse on LT18i: 386–640 ms).
4. **Conscrypt probe in a separate process:** on first start (and after a PLE/system update)
   the engine launches `:probe` (a separate process), which loads Conscrypt and performs a local handshake.
   The result is stored persistently: `CONSCRYPT_OK` / `CONSCRYPT_CRASHED` / `CONSCRYPT_NO_ABI`.
   The `:engine` process loads Conscrypt **only** on `CONSCRYPT_OK`.
5. **Fallback when Conscrypt is unavailable** (ARMv5, crash, no ABI):
   - API 20+ (TLS 1.2 in the platform) → platform TLS + CA bundle;
   - API 9–19 → local upstream **disabled**; the tweak works only in **remote mode** (prompt §6.5)
     if its manifest allows it, otherwise the "upstream" capability = `UNSUPPORTED` with a reason.
   Platform TLS 1.0 is **not** an acceptable fallback.
6. **System clock:** if the device time is earlier than the PLE build date, the engine
   reports a capability error "Set date and time" instead of a misleading TLS error. We do not disable
   certificate validity checking.
7. **No ALPN `h2`** restriction is needed on the upstream side — OkHttp 3.12 negotiates h2/http1.1 by itself;
   the HTTP/1.1 restriction applies only to the **local** server (prompt §5.3).

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| Platform TLS | 0 KB | TLS 1.0 on API 9–19, rejected by new servers | does not work |
| Conscrypt 2.6+ | newer fixes | `minSdk 21` | contradicts ADR-0001 |
| Global `insertProviderAt` | simplicity | changes the behaviour of the whole process; crash = engine death | risk |
| Own BoringSSL/wolfSSL build via JNI | full control, ARMv5 | huge maintenance cost, NDK | disproportionate |
| Only remote mode for 2.3 | no native libraries | dependence on a server, privacy | remains the fallback |

## Consequences

- The APK grows by the Conscrypt `.so`: ~1.3 MB (v7a) + ~2.3 MB (x86). Consider per-ABI APKs
  or dropping `x86_64`/`arm64-v8a` (64-bit does not occur in the API 9–20 range) — decision in Phase 2.
- Method count: OkHttp+Okio ~1.1k after R8; Conscrypt ~3.3–4.4k after R8 (depending on keep rules).
  Narrow Conscrypt keep rules are **not verified at runtime** — to be checked in Phase 2.
- **E2E on the x86 API 10 emulator will take the fallback path**, not Conscrypt. The Conscrypt path
  on 2.3 is tested on the physical LT18i (ARMv7).
- Java resources from JARs (e.g. OkHttp's `publicsuffixes.gz`) must end up in the APK — check in the build.
- OkHttp 3.12 no longer receives security fixes — upstream is the only network path
  to the outside world, so we keep the surface minimal (no cookies, no OkHttp HTTP cache).

## Verification

Spike logs: `spike-libs/logs/` (Phase 0 session scratchpad), e.g. `lt18i-*.txt`,
`conscrypt-crash-api10.txt`. Unverified: cause of the Conscrypt crash on x86 API 10;
an ARMv5 device; bundle trust on the LT18i with a correct clock (the phone's clock: 1980).

## Addendum (2026-12-03, implementation)

- Implemented in `engine`: `net.ple.engine.net.ConscryptProbe` + `ConscryptProbeService` (process `:probe`) and
  `UpstreamStack`. The probe loads Conscrypt, initialises an `SSLContext` with it and makes it produce a ClientHello
  through an `SSLEngine` (no network). The verdict (`OK` / `FAILED` / `NO_ABI`) is cached in
  `files/conscrypt-probe.txt`, keyed by app `versionCode` + `Build.FINGERPRINT`.
- Android restarts a service whose process crashed. The probe writes a `RUNNING` marker before touching Conscrypt;
  a restarted probe that finds the marker records `FAILED (native crash)` instead of loading Conscrypt again, so
  there is no crash loop. Verified on the x86 Android 2.3 emulator: one SIGSEGV in `:probe`, the `:engine` process
  keeps running and reports `upstream=unavailable: … remote mode`.
- Verified live on the Galaxy S4 (Android 4.4.2, ARMv7) through the engine's upstream client:
  howsmyssl.com TLS 1.3 `TLS_CHACHA20_POLY1305_SHA256`; valid-isrgrootx1.letsencrypt.org TLS 1.2
  `TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256`; music.youtube.com TLS 1.3 — all HTTP 200 with the bundled CA set.
- Fallback as decided: platform TLS on API 20+; below that, upstream is unavailable with a readable reason.
- The APK keeps only the `armeabi-v7a` and `x86` Conscrypt libraries (`abiFilters`); 64-bit devices run the app
  as 32-bit. Release APK: 8,691 methods, 2.3 MB. Conscrypt ships its own `-keep class org.conscrypt.** { *; }`.
- Dalvik logs `VFY: unable to resolve …` for Conscrypt code paths written for newer APIs
  (`X509ExtendedTrustManager`, `TrustManagerImpl`); these are verification notices for unused branches, not errors.

## Addendum: BouncyCastle fallback (ARMv6)

- Below API 20, when Conscrypt is `FAILED` or `NO_ABI` (all ARMv6 `armeabi` devices), the upstream now uses the
  pure-Java BouncyCastle TLS client (`bctls`, relocated to `ple.bc.*`) through `BcTlsSocketFactory`, instead of
  being unavailable. TLS 1.2 and 1.3, SNI, chain checked by the same bundled-CA trust manager.
- Order: Conscrypt `OK` → platform TLS on API 20+ → BouncyCastle.
- Verified on the x86 Android 2.3 emulator (Conscrypt probe failed): `upstream stack ready (TLS: bouncycastle
  (Conscrypt FAILED) …)`, PLE Official refreshed over HTTPS, 9 packages, signature TRUSTED.
- Cost: release APK grows to ~11k methods.
