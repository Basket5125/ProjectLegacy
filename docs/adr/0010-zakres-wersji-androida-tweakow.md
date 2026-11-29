# ADR-0010: Zakres wersji Androida tweaka i wybór wersji paczki

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 1
- **Źródło:** propozycja użytkownika — autor tweaka nie powinien być zmuszany do wspierania Androida 2.3.

## Kontekst

P:Le działa na API 9–22, ale konkretny tweak może mieć sens tylko na części tego zakresu (np. upstream wymaga
mechanizmu dostępnego od 4.1, albo docelowa aplikacja istniała tylko na 4.x). Autor może też chcieć wydać osobne
warianty tego samego tweaka dla starszych i nowszych systemów.

## Decyzja

1. Manifest: `"android": { "minSdk": <int ≥ 9>, "maxSdk": <int> }`, oba opcjonalne
   (domyślnie `minSdk = 9`, brak `maxSdk` = bez górnej granicy).
2. Instalacja na urządzeniu spoza zakresu jest **blokowana** z czytelnym powodem (`android-too-old` /
   `android-too-new`), np. „Ten tweak wymaga Androida 4.1 (API 16) lub nowszego. Ten telefon: 2.3.4 (API 10).”
   Tryb deweloperski **nie** omija tej blokady (DEX mógłby się nie załadować).
3. **Wybór wersji:** wiele wersji tej samej paczki może mieć różne zakresy. Resolver bierze **najwyższą wersję,
   której zakres obejmuje urządzenie** (i która spełnia zakresy `depends`). Autor może więc wydać `1.4.0`
   z `minSdk 16` i utrzymywać `1.3.x` z `minSdk 9` — telefon z 2.3 dostanie `1.3.x`, telefon z 4.4 — `1.4.0`.
4. Aktualizacje: jeśli najnowsza wersja nie pasuje do urządzenia, menedżer **nie** proponuje aktualizacji do niej
   (pokazuje informacyjnie „nowsza wersja wymaga Androida X”).
5. Przeglądanie repozytorium (Faza 4): paczki bez żadnej pasującej wersji domyślnie ukryte, z przełącznikiem
   „pokaż niedostępne” (wyszarzone, z powodem).
6. W runtime autor nadal może rozgałęziać kod przez `TweakContext.deviceSdkInt()`.

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| Tylko `minSdk` | brak sposobu na wycofanie wsparcia dla nowszych systemów (np. zmiana zachowania sieci w 5.x) |
| Ostrzeżenie zamiast blokady | DEX z API > urządzenia kończy się `VerifyError`/`NoSuchMethodError` w silniku |
| Osobne `id` dla wariantów | rozbija zależności i aktualizacje, gorsze dla użytkownika |

## Konsekwencje

- `ple pack` ostrzega, gdy `android.minSdk` < 9 (błąd) albo gdy kod jest dexowany z `--min-api` wyższym niż
  `minSdk` (Faza 1: `ple build` używa `--min-api = android.minSdk`).
- Indeks repozytorium (Faza 4) musi zawierać `android.minSdk/maxSdk` każdej wersji, żeby wybór działał bez
  pobierania paczek.
