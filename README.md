# PROJECT:Legacy (P:Le)

Menedżer tweaków sieciowych dla Androida 2.3–5.1. Tweak przywraca działanie **oryginalnej,
niezmodyfikowanej** starej aplikacji, której serwery już nie istnieją: P:Le przechwytuje jej
ruch, a handler tweaka tłumaczy zapytania na aktualne API i odsyła odpowiedź w formacie,
którego stara aplikacja oczekuje.

P:Le **nie modyfikuje ani nie rozpowszechnia** plików APK aplikacji. Tweaki zawierają wyłącznie
logikę tłumaczenia ruchu.

> Status: **Faza 1 — format paczek i narzędzia** ukończona: specyfikacja `.ple`, walidacja manifestu, podpisy
> Ed25519, resolver zależności, narzędzie `ple`. Aplikacja na telefonie jeszcze nic nie robi (Faza 2: silnik).

## Wspierane systemy

| | |
|---|---|
| Minimalny | Android 2.3 (API 9) |
| Docelowy / max. oficjalnie | Android 5.1 (API 22) |
| 6.0+ | może działać, bez gwarancji |

Uzasadnienie: [ADR-0001](docs/adr/0001-zakres-wersji-androida.md).

## Moduły

| Moduł | Rola |
|---|---|
| `app` | menedżer (UI) |
| `engine` | silnik przechwytywania: serwer TLS, router, capabilities (proces `:engine`) |
| `sdk` | publiczne API dla autorów tweaków |
| `format` | format paczek `.ple`: manifest, podpisy, resolver zależności |
| `pki` | CA urządzenia i certyfikaty leaf |
| `root` | helper `su`: hosts, iptables, systemowy magazyn CA |
| `tools/ple-cli` | narzędzie desktopowe do budowania i podpisywania paczek |
| `third-party/bouncycastle` | BouncyCastle 1.87 przepakowany do `ple.bc` (ADR-0006) |
| `tweaks/hello-legacy` | przykładowy tweak |

Decyzje architektoniczne: [docs/adr/](docs/adr/README.md). Zależności: [docs/dependencies.md](docs/dependencies.md).
Format paczek: [docs/format/specyfikacja-ple.md](docs/format/specyfikacja-ple.md). Narzędzie autora: [docs/ple-cli.md](docs/ple-cli.md).

## Ryzyka dla użytkownika — przeczytaj przed użyciem

**1. P:Le instaluje w telefonie własny „urząd certyfikacji” (CA).**
Dzięki temu może udawać serwery starych aplikacji. Skutek uboczny: każdy, kto zdobyłby klucz
tego CA, mógłby podsłuchiwać szyfrowane połączenia telefonu. Dlatego:
- CA jest generowane **na Twoim telefonie** i jest unikalne — nie ma wspólnego klucza dla wszystkich;
- klucz prywatny CA nigdy nie opuszcza telefonu i nie jest eksportowany;
- przechwytywane są **tylko** adresy zadeklarowane przez włączone tweaki.

**2. Tweak to kod, który widzi ruch przechwyconych aplikacji.**
Złośliwy tweak mógłby odczytać to, co stara aplikacja wysyła (np. loginy). Instaluj tweaki tylko
z zaufanych repozytoriów. Paczki niepodpisane wymagają włączenia trybu deweloperskiego
i wyraźnego potwierdzenia.

**3. Tryb root zmienia pliki systemowe.**
Z uprawnieniami roota P:Le edytuje `/system/etc/hosts`, reguły iptables i systemowy magazyn CA.
Zawsze robi kopię zapasową i przywraca stan po wyłączeniu ostatniego tweaka. **Przed
odinstalowaniem P:Le użyj przycisku „Wyczyść system”** — Android nie informuje aplikacji
o jej odinstalowaniu, więc bez tego zmiany w systemie mogą zostać.

**4. Stare systemy są podatne na ataki.**
Android 2.3–5.1 nie dostaje poprawek bezpieczeństwa. P:Le używa nowoczesnego TLS do połączeń
z aktualnymi serwerami, ale nie łata systemu. Nie używaj takiego telefonu do bankowości.

**5. Tryb zdalny.**
Niektóre tweaki mogą przesyłać zapytania przez serwer autora tweaka. Menedżer zawsze pokazuje,
który tweak to robi i przez jaki serwer.

P:Le nie wysyła żadnej telemetrii.

## Budowanie

Wymagania: JDK 17 (Gradle wybiera go sam, niezależnie od `JAVA_HOME`), Android SDK
z `platforms;android-34` i `build-tools;36.0.0`. Wersje: [ADR-0002](docs/adr/0002-toolchain.md).

```sh
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # raz, ścieżka do SDK
./gradlew build                 # debug + release (R8), lint, testy JVM, animal-sniffer
scripts/ci.sh                   # to samo co CI + budżet DEX + kontrola podpisu v1
scripts/emu-smoke.sh ple10 app/build/outputs/apk/debug/app-debug.apk   # smoke na emulatorze
```

APK: `app/build/outputs/apk/{debug,release}/`. Release w Fazie 0 jest podpisany kluczem debug.
