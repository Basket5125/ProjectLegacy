# External dependencies

Every dependency must have an entry here **before** it is added to the build: version, minSdk (verified),
method count after d8 `--min-api 9`, licence, justification. See ADR-0008 (DEX budget).

| Artifact | Version | Module | minSdk (verified) | Methods (d8) | Licence | Justification / ADR |
|---|---|---|---|---|---|---|
| `com.squareup.okhttp3:okhttp` | 3.12.13 | engine-core (api) | 9 (changelog; runtime API 10/16/22 + LT18i) | 2,273 (≈1,058 with Okio after R8) | Apache-2.0 | upstream HTTP — ADR-0004 |
| `com.squareup.okio:okio` | 1.15.0 | engine-core | 9 (OkHttp dependency) | 768 | Apache-2.0 | same |
| `org.conscrypt:conscrypt-android` | 2.5.3 | engine (in use since 2026-12-03; abiFilters armeabi-v7a, x86) | 9 (AAR manifest; ✅ LT18i ARMv7, ❌ crash x86 API 10) | 3,636 (≈3.3–4.4k after R8) + `.so` ~1.3 MB (v7a) | Apache-2.0 (+ BoringSSL: OpenSSL/ISC — goes into NOTICE) | TLS 1.2/1.3 on 2.3 — ADR-0004 |
| `org.bouncycastle:bcprov-jdk15to18` | 1.87 | `:third-party:bouncycastle` → format, pki (relocated `ple.bc`, Shadow) | Java 5 bytecode; ✅ API 10 + LT18i after relocation | 34,369 (whole) | Bouncy Castle (MIT) | Ed25519, BKS-V1 — ADR-0005/0006 |
| `org.bouncycastle:bcutil-jdk15to18` | 1.87 | same | same | 5,089 | Bouncy Castle (MIT) | same |
| `org.bouncycastle:bcpkix-jdk15to18` | 1.87 | `:third-party:bouncycastle` (relocated) | same | 8,641 | Bouncy Castle (MIT) | X.509v3 + SAN (`pki`: CA, leaf) — ADR-0006 |
| BC total after R8 (Ed25519 + X.509 + BKS-V1, no JCA provider) | | | | **≈3,930** | | ADR-0006 |
| Mozilla CA bundle (curl.se `cacert.pem`) | 2026-11-05 (SHA-256 `427c0642…7285`, 118 certificates) | engine-core (resource `cacert.pem`; update: `scripts/update-ca-bundle.sh`) | — | 0 | MPL-2.0 | upstream trust — ADR-0004 |
| Gson `com.google.gson.stream` (vendored → `net.ple.sdk.json`) | 2.15.0 (sources jar SHA-1 `e7b8e6617ee5eca3b23ff03b94486bd3ad642223`) | sdk | 9 (animal-sniffer API 9 ✅ after patches: `Objects`, `Character.isSurrogate`) | 172 (d8 `--min-api 9`, 30 KB DEX) | Apache-2.0 (`sdk/NOTICE`) | streaming JSON — ADR-0007; strict mode, nesting limit 32, string length limit |

## Programs packed into tweaks (never in the APK)

| Program | Version | Tweak | Licence | Use |
|---|---|---|---|---|
| FFmpeg with libvorbis 1.3.7 and libogg 1.3.5 | 7.1.1 | `net.ple.spotify` | LGPL-2.1+ (libraries: BSD) | MP4/AAC to Ogg Vorbis — ADR-0020 |
| Conscrypt, with BoringSSL | 2.5.3 | `net.ple.tlsfix` | Apache-2.0 (BoringSSL: OpenSSL/ISC) | TLS 1.3 in Android — ADR-0022 |
| Mozilla CA bundle | 2026-11-05 | `net.ple.tlsfix` | MPL-2.0 | root certificates — ADR-0022 |
| GeckoView, as an app of its own beside the tweak | 162.0.2 | `net.ple.gecko-webview` | MPL-2.0 | WebView — ADR-0021 |
| PLE WhatsApp engine (Go) | in `tweaks/whatsapp/engine` | `net.ple.whatsapp` | GPL-3 | linked device — ADR-0018 |

## Build tools (never shipped in the APK)

| Artifact | Version | Use | Licence |
|---|---|---|---|
| Android Gradle Plugin | 9.5.3 | Android build | Apache-2.0 |
| Gradle | 9.6.0 | build | Apache-2.0 |
| `ru.vyarus.animalsniffer` | 2.0.1 | API 9 check in pure-Java modules | MIT |
| `net.sf.androidscents.signature:android-api-level-9` | 2.3.1_r2 | Android 2.3 API signature | Apache-2.0 |
| JUnit (BOM, Jupiter, platform launcher) | 6.1.3 | JVM tests | EPL-2.0 |
| JUnit 4 (+ vintage engine) | 4.13.2 | JVM tests (optional) | EPL-1.0 |
| `com.networknt:json-schema-validator` (+ Jackson, transitively) | 1.5.9 | `format` JVM tests: vectors vs `docs/format/manifest.schema.json` | Apache-2.0 |
| `com.gradleup.shadow` | 9.6.1 | relocation of BC `org.bouncycastle` → `ple.bc` in `:third-party:bouncycastle` (ADR-0006) | Apache-2.0 |
