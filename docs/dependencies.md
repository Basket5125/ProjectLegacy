# Zależności zewnętrzne

Każda zależność musi mieć tu wpis **przed** dodaniem do buildu: wersja, minSdk (zweryfikowany),
liczba metod po d8 `--min-api 9`, licencja, uzasadnienie. Patrz ADR-0008 (budżet DEX).

| Artefakt | Wersja | Moduł | minSdk (zweryfikowany) | Metody (d8) | Licencja | Uzasadnienie / ADR |
|---|---|---|---|---|---|---|
| `com.squareup.okhttp3:okhttp` | 3.12.13 | engine-core (api) | 9 (changelog; runtime API 10/16/22 + LT18i) | 2 273 (≈1 058 z Okio po R8) | Apache-2.0 | upstream HTTP — ADR-0004 |
| `com.squareup.okio:okio` | 1.15.0 | engine-core | 9 (zależność OkHttp) | 768 | Apache-2.0 | j.w. |
| `org.conscrypt:conscrypt-android` | 2.5.3 | engine | 9 (manifest AAR; ✅ LT18i ARMv7, ❌ crash x86 API 10) | 3 636 (≈3,3–4,4 tys. po R8) + `.so` ~1,3 MB (v7a) | Apache-2.0 (+ BoringSSL: OpenSSL/ISC — do NOTICE) | TLS 1.2/1.3 na 2.3 — ADR-0004 |
| `org.bouncycastle:bcprov-jdk15to18` | 1.87 | `:third-party:bouncycastle` → format, pki (relokowany `ple.bc`, Shadow) | bajtkod Java 5; ✅ API 10 + LT18i po relokacji | 34 369 (całość) | Bouncy Castle (MIT) | Ed25519, BKS-V1 — ADR-0005/0006 |
| `org.bouncycastle:bcutil-jdk15to18` | 1.87 | j.w. | j.w. | 5 089 | Bouncy Castle (MIT) | j.w. |
| `org.bouncycastle:bcpkix-jdk15to18` | 1.87 | `:third-party:bouncycastle` (relokowany) | j.w. | 8 641 | Bouncy Castle (MIT) | X.509v3 + SAN (`pki`: CA, leaf) — ADR-0006 |
| BC razem po R8 (Ed25519 + X.509 + BKS-V1, bez providera JCA) | | | | **≈3 930** | | ADR-0006 |
| Mozilla CA bundle (curl.se `cacert.pem`) | 2026-11-05 (SHA-256 `427c0642…7285`, 118 certyfikatów) | engine-core (zasób `cacert.pem`; aktualizacja: `scripts/update-ca-bundle.sh`) | — | 0 | MPL-2.0 | zaufanie upstream — ADR-0004 |
| Gson `com.google.gson.stream` (vendoring → `net.ple.sdk.json`) | 2.15.0 (sources jar SHA-1 `e7b8e6617ee5eca3b23ff03b94486bd3ad642223`) | sdk | 9 (animal-sniffer API 9 ✅ po łatkach: `Objects`, `Character.isSurrogate`) | 172 (d8 `--min-api 9`, 30 KB DEX) | Apache-2.0 (`sdk/NOTICE`) | strumieniowy JSON — ADR-0007; tryb ścisły, limit zagnieżdżenia 32, limit długości stringa |

## Narzędzia budowania (nie trafiają do APK)

| Artefakt | Wersja | Zastosowanie | Licencja |
|---|---|---|---|
| Android Gradle Plugin | 9.5.3 | build Androida | Apache-2.0 |
| Gradle | 9.6.0 | build | Apache-2.0 |
| `ru.vyarus.animalsniffer` | 2.0.1 | kontrola API 9 w modułach czysto javowych | MIT |
| `net.sf.androidscents.signature:android-api-level-9` | 2.3.1_r2 | sygnatura API Androida 2.3 | Apache-2.0 |
| JUnit (BOM, Jupiter, platform launcher) | 6.1.3 | testy JVM | EPL-2.0 |
| JUnit 4 (+ vintage engine) | 4.13.2 | testy JVM (opcjonalnie) | EPL-1.0 |
| `com.networknt:json-schema-validator` (+ Jackson, tranzytywnie) | 1.5.9 | testy JVM `format`: wektory vs `docs/format/manifest.schema.json` | Apache-2.0 |
| `com.gradleup.shadow` | 9.6.1 | relokacja BC `org.bouncycastle` → `ple.bc` w `:third-party:bouncycastle` (ADR-0006) | Apache-2.0 |
