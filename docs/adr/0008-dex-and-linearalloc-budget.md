# ADR-0008: DEX and LinearAlloc budget

- **Status:** proposed (thresholds to be confirmed by spike measurements)
- **Date:** 2026-11-29
- **Phase:** 0

## Context

- A single DEX file holds at most 65,536 method references (and separately 65,536 field references).
  Multidex on API < 21 requires a support library and is unreliable on 2.x — **excluded**.
- Dalvik on Android 2.x has a LinearAlloc buffer of ~5 MB per process (larger on 4.x). Exceeding it
  ends with a `dexopt` error at install time or a crash while loading classes — **before**
  we reach the 65k-method limit.
- The `:engine` process loads the whole app DEX (same APK), plus **the DEX of every enabled
  tweak** (`DexClassLoader`). The classes of all tweaks share the engine process's LinearAlloc.
- Large dependencies: OkHttp 3.12 + Okio, Conscrypt (Java part), BouncyCastle — sizes
  measured in the spike (results in `docs/dependencies.md`).

## Decision

1. **One DEX, no multidex.** `scripts/dexcount.sh` fails CI on more than one DEX
   or a DEX version other than `035`.
2. **Thresholds for the release APK (after R8):** warning at 40,000 methods, error at 55,000.
   Initial values — to be adjusted after measuring the real APK with OkHttp/Conscrypt/BC.
3. **R8 enabled for release**, with `-keep` for the public `sdk` API; debug is measured as well
   (informational).
4. **Tweak budget:** recommended ≤ 3,000 methods per tweak; the manager warns when installing
   a tweak above the threshold (value to be set in Phase 2 by a test: how many tweaks fit
   in the engine process on API 10 / Xperia Arc S).
5. Every new dependency: an entry in `docs/dependencies.md` with its method count after d8 `--min-api 9`
   **before** it is added.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| Multidex (`androidx`/`support` multidex) | no limit | unreliable on 2.x, LinearAlloc still limits, slow start | contradicts the requirement |
| Separate APK for the engine | smaller DEX in the `:engine` process | two installs, signatures, IPC across app boundaries | complexity for the user |
| No thresholds, report only | simplicity | regressions show up late, on the device | risk |

## Consequences

- Every PR that increases the method count by > 1,000 requires a justification.
- In Phase 2, a test: install and start on API 10 and on the Xperia Arc S (2.3.4, 512 MB)
  with several tweaks at once — measuring the LinearAlloc headroom.

## Verification

- `scripts/dexcount.sh` reads `method_ids_size`/`field_ids_size` from the DEX header.
- Numbers for dependencies and the empty app — to be filled in after the spike.

## Addendum (2026-12-03)

The unshrunk debug APK reached 53,592 methods (Conscrypt + BouncyCastle + OkHttp + engine). Debug builds are now
shrunk by R8 too (`isMinifyEnabled = true`, plus `proguard-debug.pro` with `-dontobfuscate` for readable stack
traces): 13,407 methods, 2.8 MB. Release: ~9k methods. E2E on the Galaxy S4 passes with the shrunk debug build.
