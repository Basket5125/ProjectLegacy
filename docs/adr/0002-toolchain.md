# ADR-0002: Toolchain — AGP 9.5.3, Gradle 9.6.0, JDK 17

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 0

## Kontekst

Potrzebujemy przypiętego toolchainu, który **faktycznie** buduje APK z `minSdk 9` działający na
Dalviku 2.3. Dokumentacja AGP nie podaje dolnej granicy `minSdk` — nie da się tego rozstrzygnąć
na papierze, więc zrobiliśmy spike z trzema kandydatami:

- A: najnowszy stabilny AGP 9.x (9.5.3) + minimalny wymagany Gradle (9.6.0),
- B: ostatni AGP 8.x (8.13.2) + Gradle 8.14.8,
- C: AGP 7.4.2 + Gradle 7.5.1 (rezerwa; niesprawdzany, bo A przeszedł).

Kryteria dla każdego kandydata: build debug i release (R8), DEX w wersji `035`, podpis v1 (JAR),
instalacja i start na emulatorach API 10/16/19/22, lint blokujący wywołanie API 11+ bez guarda,
brak klas Kotlina w APK.

## Decyzja

| Element | Wersja |
|---|---|
| Android Gradle Plugin | **9.5.3** |
| Gradle (wrapper, z `distributionSha256Sum`) | **9.6.0** |
| JDK dla daemona Gradle i kompilacji | **17** (`gradle/gradle-daemon-jvm.properties`) |
| compileSdk / build-tools | 34 / 36.0.0 |
| minSdk / targetSdk | 9 / 22 (ADR-0001) |
| animal-sniffer (moduły czysto javowe) | `ru.vyarus.animalsniffer` 2.0.1 + `android-api-level-9:2.3.1_r2` |
| Testy JVM | JUnit 6.1.3 (Jupiter); JUnit 4.13.2 dostępny przez vintage engine |
| Gradle build scripts | Kotlin DSL (tylko build — kod aplikacji w Javie) |

Ustawienia wynikające ze spike'u:

1. `NewApi`/`InlinedApi` mają severity **`fatal`**, nie `error` — `lintVital` przy
   `assembleRelease` przerywa build wyłącznie na problemach `fatal`. CI uruchamia pełne `lint`.
2. `kotlin.stdlib.default.dependency=false` — AGP 9 domyślnie dodaje `kotlin-stdlib`
   (12 372 metody w debug APK). Ta flaga usuwa zależność bez ostrzeżeń
   (alternatywa `android.builtInKotlin=false` jest oznaczona jako przestarzała).
3. `ExpiredTargetSdkVersion`/`OldTargetApi` wyłączone — P:Le nie jest dystrybuowany przez
   Google Play, a target 22 jest założeniem projektu.
4. Animal-sniffer ignoruje `java.lang.Throwable`: try-with-resources odwołuje się do
   `Throwable.addSuppressed` (API 19), ale D8 przepisuje to wywołanie dla `min-api < 19`
   (zweryfikowane na API 10). Bezpośrednie wywołania metod `Throwable` z API 19 są zakazane
   w code review.

## Rozważane alternatywy

| Opcja | Wynik spike'u | Powód odrzucenia |
|---|---|---|
| AGP 8.13.2 + Gradle 8.14.8 | przechodzi na API 10 (nie testowano 16/19/22) | starsza linia, bez zysku; zostaje jako fallback |
| AGP 7.4.2 + Gradle 7.5.1 | niesprawdzany | niepotrzebny |
| Ant + stare build-tools | — | brak R8/D8, brak wsparcia, trudne CI |

## Konsekwencje

- AGP nie zgłasza żadnych ostrzeżeń ani deprecjacji związanych z `minSdk 9`. Ryzyko, że przyszły
  AGP podniesie dolną granicę, istnieje — **aktualizacja AGP wymaga powtórzenia spike'u**
  (smoke na API 10 + Xperia Arc S).
- AGP 9 podpisuje schematami v1+v2; urządzenia API < 24 weryfikują v1.
- Animal-sniffer 2.0.1 używa API Gradle oznaczonego jako przestarzałe
  (`ReportingExtension.file(String)`); zadziała na Gradle 9.x, zablokuje przejście na Gradle 10.
  Do obserwacji: nowa wersja pluginu albo własne zadanie sprawdzające sygnatury.
- Na tym Macu domyślne `JAVA_HOME` wskazuje JDK 26 — daemon wybiera JDK 17 sam
  (kryteria daemon JVM); w CI JDK 17 instaluje `actions/setup-java`.

## Weryfikacja

Spike (scratchpad sesji Fazy 0), wyniki kandydata A:

| Sprawdzenie | Wynik |
|---|---|
| assembleDebug / assembleRelease (R8) / lint | ✅ |
| Nagłówek DEX | `dex\n035` |
| `apksigner verify --min-sdk-version 9` | v1 ✅, v2 ✅ |
| Start na API 10, 16, 19, 22 (debug i release) | ✅ (`PLE_SPIKE_OK`) |
| `getActionBar()` / `new android.util.JsonReader` bez guarda | build przerwany ✅ |
| Brak `kotlin/` w APK | ✅ (z flagą z p. 2) |
| Java-library: lambda + try-with-resources po D8 na API 10 | ✅ |
| animal-sniffer: `java.util.Base64`, `Objects.hashCode` | build przerwany ✅ |

Repozytorium (szkielet Fazy 0): `./gradlew build` zielony; release APK 20 metod / 15 KiB;
start potwierdzony na fizycznym Sony Xperia Arc S (LT18i, 2.3.4, ARMv7):
`PLE_SMOKE_OK sdk=10`, `Displayed net.ple.manager/.MainActivity: +222ms`.
Emulatory API 10/16/19/22 — `scripts/emu-smoke.sh` (wynik w opisie commita Fazy 0).

Niezweryfikowane: obrazy ARM na emulatorze (na hoście x86 tylko obrazy x86), AGP 8 na API 16–22.
