# ADR-0003: Java language level and API checks in pure-Java modules

- **Status:** proposed (to be accepted after the toolchain spike — ADR-0002)
- **Date:** 2026-11-29
- **Phase:** 0

## Context

- Code must run on Dalvik from Android 2.3 (API 9). Dalvik does not understand Java 8 bytecode —
  Java 8 constructs are rewritten (desugared) by D8 during dexing.
- The `app`, `engine`, `root` modules are Android libraries — Android lint (`NewApi`) checks them.
- The `sdk`, `format`, `pki` and `tools/ple-cli` modules are pure Java (JVM tests, sharing
  with the CLI). **Android lint does not check them**, and the JDK compiler lets through API that does not exist
  in Android 2.3. The error shows up only as `NoSuchMethodError` / `NoClassDefFoundError`
  on the device.
- Tweaks (`classes.dex`) are compiled separately against `sdk.jar` and loaded through
  `DexClassLoader`. Desugaring the public SDK API (`default`/`static` methods in interfaces)
  would require consistent desugaring on both sides of the DEX boundary — a source of errors that are hard
  to diagnose.

Typical pitfalls (API ≠ present on API 9): `java.nio.charset.StandardCharsets` (19),
`java.util.Objects` (19), `Integer.compare`/`Long.compare` (19), `Throwable.addSuppressed` (19),
`java.util.Base64` (26), `String.join` (26), `java.time.*` (26), `java.util.stream.*` (24),
`java.util.function.*` (24), `ConcurrentHashMap.keySet()` returning `KeySetView`
(compiling with a new JDK generates a signature that does not exist on Android).

## Decision

1. **Syntax:** Java 8 (`sourceCompatibility`/`targetCompatibility` = 8) in all modules
   that reach the device. Allowed: lambdas, method references, try-with-resources
   (D8 rewrites them for min-api < 19 — to be confirmed in the spike).
2. **No `coreLibraryDesugaring`** — the standard library is limited to API 9.
3. **The public `sdk` API** is written in Java 7 style: no `default`/`static` methods in interfaces,
   no `java.util.function` types in signatures. Lambdas may be used inside implementations.
4. **Pure-Java modules** (`sdk`, `format`, `pki`) are checked by **animal-sniffer**
   with the `android-api-level-9` signature — a violation = build error. Compiled with `--release 8`.
   `tools/ple-cli` runs only on the desktop and is not subject to this restriction, but code
   shared with `format` is.
5. Character encoding: `Charset.forName("UTF-8")` through a shared constant, not `StandardCharsets`.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| Java 7 without desugaring | no dependency on D8 | no lambdas, more code | small gain, D8 dexes anyway |
| Java 8 + core library desugaring | `java.time`, streams | support for minSdk < 21 uncertain, DEX and LinearAlloc grow | risk + method budget |
| Pure-Java modules as Android libraries | lint `NewApi` for free | no plain JVM tests and no sharing with the CLI | JVM tests are required |
| Only tests on an API 10 emulator | catches real errors | late, slow, does not cover all paths | a complement, not a replacement |

## Consequences

- Every pure-Java module has the animal-sniffer plugin in its build and in CI.
- Tweak authors get in `docs/tweak-authoring.md` a list of forbidden APIs and the recommendation
  `ple build` (d8 `--min-api 9`).
- When upgrading JDK/Gradle, check the compatibility of the animal-sniffer plugin.

## Verification

- To do in the spike (Phase 0): `java.util.Base64` in a `java-library` module aborts the build;
  API 9 compliant code passes; try-with-resources and lambdas after d8 `--min-api 9` work on API 10.
