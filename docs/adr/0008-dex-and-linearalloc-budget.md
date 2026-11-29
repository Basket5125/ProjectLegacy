# ADR-0008: Budżet DEX i LinearAlloc

- **Status:** proponowany (progi do potwierdzenia pomiarami ze spike'u)
- **Data:** 2026-11-29
- **Faza:** 0

## Kontekst

- Jeden plik DEX mieści najwyżej 65 536 referencji do metod (i osobno 65 536 do pól).
  Multidex na API < 21 wymaga biblioteki wsparcia i jest zawodny na 2.x — **wykluczony**.
- Dalvik na Androidzie 2.x ma bufor LinearAlloc ~5 MB na proces (na 4.x większy). Przekroczenie
  kończy się błędem `dexopt` przy instalacji albo awarią przy ładowaniu klas — **zanim**
  dojdziemy do limitu 65k metod.
- Proces `:engine` ładuje cały DEX aplikacji (ten sam APK), a do tego **DEX każdego włączonego
  tweaka** (`DexClassLoader`). Klasy wszystkich tweaków dzielą LinearAlloc procesu silnika.
- Duże zależności: OkHttp 3.12 + Okio, Conscrypt (część Java), BouncyCastle — rozmiary
  mierzone w spike'u (wyniki w `docs/dependencies.md`).

## Decyzja

1. **Jeden DEX, bez multidex.** `scripts/dexcount.sh` przerywa CI przy więcej niż jednym DEX
   albo wersji DEX innej niż `035`.
2. **Progi dla APK release (po R8):** ostrzeżenie przy 40 000 metod, błąd przy 55 000.
   Wartości wstępne — do korekty po pomiarze rzeczywistego APK z OkHttp/Conscrypt/BC.
3. **R8 włączony dla release**, z `-keep` dla publicznego API `sdk`; debug także mierzony
   (informacyjnie).
4. **Budżet tweaka:** zalecane ≤ 3 000 metod na tweak; menedżer ostrzega przy instalacji
   tweaka powyżej progu (wartość do ustalenia w Fazie 2 testem: ile tweaków zmieści się
   w procesie silnika na API 10 / Xperii Arc S).
5. Każda nowa zależność: wpis w `docs/dependencies.md` z liczbą metod po d8 `--min-api 9`
   **przed** dodaniem.

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| Multidex (`androidx`/`support` multidex) | brak limitu | zawodny na 2.x, LinearAlloc dalej ogranicza, wolny start | sprzeczny z wymaganiem |
| Osobny APK dla silnika | mniejszy DEX procesu `:engine` | dwie instalacje, podpisy, IPC przez granice aplikacji | złożoność dla użytkownika |
| Brak progów, tylko raport | prostota | regresje wychodzą późno, na urządzeniu | ryzyko |

## Konsekwencje

- Każdy PR, który zwiększa liczbę metod o > 1 000, wymaga uzasadnienia.
- W Fazie 2 test: instalacja i start na API 10 oraz na Xperii Arc S (2.3.4, 512 MB)
  z kilkoma tweakami naraz — pomiar zapasu LinearAlloc.

## Weryfikacja

- `scripts/dexcount.sh` czyta `method_ids_size`/`field_ids_size` z nagłówka DEX.
- Liczby zależności i pustej aplikacji — do uzupełnienia po spike'u.
