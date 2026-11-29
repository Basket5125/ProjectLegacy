# `ple` — narzędzie autora tweaków

Desktopowe narzędzie do tworzenia, budowania, pakowania, podpisywania i sprawdzania paczek `.ple`
(specyfikacja: [format/specyfikacja-ple.md](format/specyfikacja-ple.md)). Wymaga JDK 17+ i — do `ple build` —
Android SDK z build-tools (d8).

## Instalacja z repozytorium

```sh
./gradlew :tools:ple-cli:installDist
export PATH="$PWD/tools/ple-cli/build/install/ple/bin:$PATH"
export ANDROID_HOME="$HOME/Library/Android/sdk"     # albo --android-home przy ple build
```

## Od zera do podpisanej paczki

```sh
ple keygen ~/.ple/keys/moj-klucz --comment "Jan Kowalski"    # raz; .key ma uprawnienia 0600 — nie commituj
ple init moj-tweak --id net.example.moj-tweak --host api.example.com
#   … edycja moj-tweak/manifest.json i src/main/java/… …
ple build moj-tweak                                          # → moj-tweak/build/ple/classes.dex
ple pack  moj-tweak --key ~/.ple/keys/moj-klucz.key          # → moj-tweak/build/ple/<id>-<wersja>.ple
ple verify moj-tweak/build/ple/*.ple --trust ~/.ple/keys/moj-klucz.pub
ple inspect moj-tweak/build/ple/*.ple
```

## Komendy

| Komenda | Co robi |
|---|---|
| `ple init <dir> --id <id> [--name] [--host] [--author]` | szkielet projektu: `manifest.json`, klasa wejściowa, `assets/` |
| `ple build <dir> [--android-home <sdk>] [--strict]` | walidacja manifestu, `javac --release 8` przeciw SDK, `d8 --min-api <android.minSdk>` → `build/ple/classes.dex` (jeden DEX `035`) |
| `ple pack <dir> [--output <plik>] [--key <klucz.key>] [--strict]` | deterministyczna paczka (te same pliki → identyczne bajty), opcjonalnie podpisana; na końcu samosprawdzenie |
| `ple sign <plik.ple> --key <klucz.key> [--output <plik>]` | dodaje/podmienia `SIGNATURE` (domyślnie w miejscu, atomowo) |
| `ple verify <plik.ple> [--trust <klucz.pub>]… [--allow-untrusted]` | pełna weryfikacja wg spec §5.1; kod 0 tylko dla zaufanego podpisu (lub z `--allow-untrusted` — semantyka trybu deweloperskiego) |
| `ple inspect <plik.ple> [--trust <klucz.pub>]…` | czytelne podsumowanie: przechwytywane hosty, capabilities, zależności, ustawienia, podpis, pliki |
| `ple keygen <ścieżka/nazwa> [--comment <tekst>]` | para kluczy Ed25519: `<nazwa>.key` (0600) i `<nazwa>.pub`; nie nadpisuje istniejących |

`--strict` traktuje ostrzeżenia manifestu (np. `unknown-field`) jak błędy.

## Kody wyjścia

| Kod | Znaczenie |
|---|---|
| 0 | sukces |
| 1 | weryfikacja nie przeszła (błędy paczki albo podpis niezaufany) |
| 64 | złe użycie (argumenty) |
| 65 | błędne dane (manifest, błąd kompilacji, uszkodzony klucz) |
| 66 | brak pliku wejściowego (manifest, `classes.dex`, klucz, SDK) |
| 70 | błąd wewnętrzny |
| 73 | nie można utworzyć wyniku (np. odmowa nadpisania) |
| 74 | błąd wejścia/wyjścia |

## Ograniczenia (Faza 1)

- `ple build` nie sprawdza jeszcze użycia API powyżej `android.minSdk` w kodzie tweaka (d8 tego nie robi);
  błędy wyjdą dopiero na urządzeniu. Planowane: sprawdzanie sygnaturą API jak animal-sniffer w repo (ADR-0003).
- `ple repo index` (podpisany indeks repozytorium) — Faza 4.
