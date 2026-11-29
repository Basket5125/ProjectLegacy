# ADR-0003: Poziom języka Java i kontrola API w modułach czysto javowych

- **Status:** proponowany (do przyjęcia po spike'u toolchainu — ADR-0002)
- **Data:** 2026-11-29
- **Faza:** 0

## Kontekst

- Kod musi działać na Dalviku z Androida 2.3 (API 9). Dalvik nie zna bajtkodu Java 8 —
  konstrukcje Java 8 są przepisywane (desugaring) przez D8 podczas dexowania.
- Moduły `app`, `engine`, `root` to biblioteki Androida — sprawdza je Android lint (`NewApi`).
- Moduły `sdk`, `format`, `pki` i `tools/ple-cli` to czysta Java (testy na JVM, współdzielenie
  z CLI). **Android lint ich nie sprawdza**, a kompilator JDK przepuści API, którego nie ma
  w Androidzie 2.3. Błąd wychodzi dopiero jako `NoSuchMethodError` / `NoClassDefFoundError`
  na urządzeniu.
- Tweaki (`classes.dex`) są kompilowane osobno przeciw `sdk.jar` i ładowane przez
  `DexClassLoader`. Desugaring publicznego API SDK (metody `default`/`static` w interfejsach)
  wymagałby spójnego desugaringu po obu stronach granicy DEX — źródło trudnych do
  zdiagnozowania błędów.

Typowe pułapki (API ≠ obecne na API 9): `java.nio.charset.StandardCharsets` (19),
`java.util.Objects` (19), `Integer.compare`/`Long.compare` (19), `Throwable.addSuppressed` (19),
`java.util.Base64` (26), `String.join` (26), `java.time.*` (26), `java.util.stream.*` (24),
`java.util.function.*` (24), `ConcurrentHashMap.keySet()` zwracające `KeySetView`
(kompilacja z nowym JDK generuje sygnaturę nieistniejącą na Androidzie).

## Decyzja

1. **Składnia:** Java 8 (`sourceCompatibility`/`targetCompatibility` = 8) we wszystkich modułach
   trafiających na urządzenie. Dozwolone: lambdy, referencje do metod, try-with-resources
   (D8 przepisuje je dla min-api < 19 — do potwierdzenia w spike'u).
2. **Bez `coreLibraryDesugaring`** — biblioteka standardowa ograniczona do API 9.
3. **Publiczne API `sdk`** pisane w stylu Java 7: bez metod `default`/`static` w interfejsach,
   bez typów z `java.util.function` w sygnaturach. Lambdy wolno używać wewnątrz implementacji.
4. **Moduły czysto javowe** (`sdk`, `format`, `pki`) sprawdzane przez **animal-sniffer**
   z sygnaturą `android-api-level-9` — naruszenie = błąd buildu. Kompilacja z `--release 8`.
   `tools/ple-cli` działa tylko na desktopie i nie podlega temu ograniczeniu, ale kod
   współdzielony z `format` — tak.
5. Kodowanie znaków: `Charset.forName("UTF-8")` przez współdzieloną stałą, nie `StandardCharsets`.

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| Java 7 bez desugaringu | brak zależności od D8 | brak lambd, więcej kodu | mały zysk, D8 i tak dexuje |
| Java 8 + core library desugaring | `java.time`, streamy | wsparcie dla minSdk < 21 niepewne, rośnie DEX i LinearAlloc | ryzyko + budżet metod |
| Moduły czysto javowe jako Android library | lint `NewApi` za darmo | brak zwykłych testów JVM i współdzielenia z CLI | testy JVM są wymagane |
| Tylko testy na emulatorze API 10 | wykrywa realne błędy | późno, wolno, nie pokrywa wszystkich ścieżek | uzupełnienie, nie zamiennik |

## Konsekwencje

- Każdy moduł czysto javowy ma plugin animal-sniffer w buildzie i w CI.
- Autorzy tweaków dostają w `docs/tweak-authoring.md` listę zakazanych API i zalecenie
  `ple build` (d8 `--min-api 9`).
- Przy aktualizacji JDK/Gradle trzeba sprawdzić zgodność pluginu animal-sniffer.

## Weryfikacja

- Do zrobienia w spike'u (Faza 0): `java.util.Base64` w module `java-library` przerywa build;
  kod zgodny z API 9 przechodzi; try-with-resources i lambdy po d8 `--min-api 9` działają na API 10.
