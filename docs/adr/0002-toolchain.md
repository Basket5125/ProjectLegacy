# ADR-0002: Toolchain — AGP 9.5.3, Gradle 9.6.0, JDK 17

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 0

## Context

We need a pinned toolchain that **actually** builds an APK with `minSdk 9` that runs on Dalvik 2.3.
The AGP documentation gives no lower bound for `minSdk` — this cannot be settled on paper, so we ran a spike
with three candidates:

- A: latest stable AGP 9.x (9.5.3) + minimum required Gradle (9.6.0),
- B: last AGP 8.x (8.13.2) + Gradle 8.14.8,
- C: AGP 7.4.2 + Gradle 7.5.1 (reserve; not checked because A passed).

Criteria for each candidate: debug and release (R8) build, DEX version `035`, v1 (JAR) signature,
install and start on emulators API 10/16/19/22, lint blocking an unguarded API 11+ call,
no Kotlin classes in the APK.

## Decision

| Item | Version |
|---|---|
| Android Gradle Plugin | **9.5.3** |
| Gradle (wrapper, with `distributionSha256Sum`) | **9.6.0** |
| JDK for the Gradle daemon and compilation | **17** (`gradle/gradle-daemon-jvm.properties`) |
| compileSdk / build-tools | 34 / 36.0.0 |
| minSdk / targetSdk | 9 / 22 (ADR-0001) |
| animal-sniffer (pure-Java modules) | `ru.vyarus.animalsniffer` 2.0.1 + `android-api-level-9:2.3.1_r2` |
| JVM tests | JUnit 6.1.3 (Jupiter); JUnit 4.13.2 available via the vintage engine |
| Gradle build scripts | Kotlin DSL (build only — app code is Java) |
| Android NDK (tweak-side native shims only, ADR-0018) | **25.2.9519653**, `armv7a-linux-androideabi19-clang`; not part of the Gradle build — run `tweaks/<id>/native/build.sh`, which embeds the `.so` as generated Java |

Settings resulting from the spike:

1. `NewApi`/`InlinedApi` have severity **`fatal`**, not `error` — `lintVital` during
   `assembleRelease` aborts the build only on `fatal` issues. CI runs the full `lint`.
2. `kotlin.stdlib.default.dependency=false` — AGP 9 adds `kotlin-stdlib` by default
   (12,372 methods in the debug APK). This flag removes the dependency without warnings
   (the alternative `android.builtInKotlin=false` is marked as deprecated).
3. `ExpiredTargetSdkVersion`/`OldTargetApi` disabled — PLE is not distributed through
   Google Play, and target 22 is a project premise.
4. Animal-sniffer ignores `java.lang.Throwable`: try-with-resources references
   `Throwable.addSuppressed` (API 19), but D8 rewrites that call for `min-api < 19`
   (verified on API 10). Direct calls to API-19 `Throwable` methods are forbidden
   in code review.

## Alternatives considered

| Option | Spike result | Reason for rejection |
|---|---|---|
| AGP 8.13.2 + Gradle 8.14.8 | passes on API 10 (16/19/22 not tested) | older line, no gain; kept as a fallback |
| AGP 7.4.2 + Gradle 7.5.1 | not checked | not needed |
| Ant + old build-tools | — | no R8/D8, no support, hard CI |

## Consequences

- AGP reports no warnings or deprecations related to `minSdk 9`. There is a risk that a future AGP raises the
  lower bound — **an AGP upgrade requires repeating the spike** (smoke on API 10 + Xperia Arc S).
- AGP 9 signs with schemes v1+v2; devices with API < 24 verify v1.
- Animal-sniffer 2.0.1 uses Gradle API marked as deprecated
  (`ReportingExtension.file(String)`); it works on Gradle 9.x but will block the move to Gradle 10.
  To watch: a new plugin version or our own signature-checking task.
- On this Mac the default `JAVA_HOME` points to JDK 26 — the daemon picks JDK 17 by itself
  (daemon JVM criteria); in CI JDK 17 is installed by `actions/setup-java`.

## Verification

Spike (Phase 0 session scratchpad), results of candidate A:

| Check | Result |
|---|---|
| assembleDebug / assembleRelease (R8) / lint | ✅ |
| DEX header | `dex\n035` |
| `apksigner verify --min-sdk-version 9` | v1 ✅, v2 ✅ |
| Start on API 10, 16, 19, 22 (debug and release) | ✅ (`PLE_SPIKE_OK`) |
| `getActionBar()` / `new android.util.JsonReader` without a guard | build aborted ✅ |
| No `kotlin/` in the APK | ✅ (with the flag from item 2) |
| Java library: lambda + try-with-resources after D8 on API 10 | ✅ |
| animal-sniffer: `java.util.Base64`, `Objects.hashCode` | build aborted ✅ |

Repository (Phase 0 skeleton): `./gradlew build` green; release APK 20 methods / 15 KiB;
start confirmed on a physical Sony Xperia Arc S (LT18i, 2.3.4, ARMv7):
`PLE_SMOKE_OK sdk=10`, `Displayed net.ple.manager/.MainActivity: +222ms`.
Emulators API 10/16/19/22 — `scripts/emu-smoke.sh` (result in the Phase 0 commit message).

Unverified: ARM images on the emulator (only x86 images on an x86 host), AGP 8 on API 16–22.
