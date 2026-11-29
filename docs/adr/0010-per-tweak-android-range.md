# ADR-0010: A tweak's Android version range and package version selection

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 1
- **Source:** user's proposal — a tweak author should not be forced to support Android 2.3.

## Context

P:Le runs on API 9–22, but a particular tweak may make sense only on part of that range (e.g. upstream requires
a mechanism available from 4.1, or the target app existed only on 4.x). An author may also want to release
separate variants of the same tweak for older and newer systems.

## Decision

1. Manifest: `"android": { "minSdk": <int ≥ 9>, "maxSdk": <int> }`, both optional
   (default `minSdk = 9`, no `maxSdk` = no upper bound).
2. Installation on a device outside the range is **blocked** with a readable reason (`android-too-old` /
   `android-too-new`), e.g. "This tweak requires Android 4.1 (API 16) or newer. This phone: 2.3.4 (API 10)."
   Developer mode does **not** bypass this block (the DEX might fail to load).
3. **Version selection:** several versions of the same package may have different ranges. The resolver takes
   **the highest version whose range includes the device** (and which satisfies the `depends` ranges). So an
   author can release `1.4.0` with `minSdk 16` and maintain `1.3.x` with `minSdk 9` — a phone with 2.3 gets
   `1.3.x`, a phone with 4.4 gets `1.4.0`.
4. Updates: if the newest version does not fit the device, the manager does **not** offer an update to it
   (it shows, for information, "a newer version requires Android X").
5. Browsing a repository (Phase 4): packages without any fitting version are hidden by default, with a
   "show unavailable" toggle (greyed out, with the reason).
6. At runtime an author can still branch the code via `TweakContext.deviceSdkInt()`.

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| Only `minSdk` | no way to drop support for newer systems (e.g. a network behaviour change in 5.x) |
| Warning instead of a block | a DEX with API > device ends with `VerifyError`/`NoSuchMethodError` in the engine |
| Separate `id` for variants | breaks dependencies and updates, worse for the user |

## Consequences

- `ple pack` warns when `android.minSdk` < 9 (error) or when the code is dexed with a `--min-api` higher than
  `minSdk` (Phase 1: `ple build` uses `--min-api = android.minSdk`).
- The repository index (Phase 4) must contain `android.minSdk/maxSdk` of every version, so that selection works
  without downloading packages.
