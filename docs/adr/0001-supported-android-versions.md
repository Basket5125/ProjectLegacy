# ADR-0001: Zakres wspieranych wersji Androida (API 9–22)

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 0

## Kontekst

P:Le przywraca działanie starych, niezmodyfikowanych aplikacji przez przechwytywanie ich ruchu
sieciowego. Docelowe aplikacje i urządzenia pochodzą z epoki Androida 2.3–5.1. Musimy ustalić:

- `minSdkVersion` — najstarszy system, na którym silnik i menedżer działają,
- `targetSdkVersion` — zachowanie systemu wobec aplikacji (uprawnienia, ograniczenia tła),
- górną granicę oficjalnego wsparcia.

Fakty istotne dla decyzji:

- Kluczowe biblioteki upstream mają dolną granicę API 9: OkHttp 3.12.x (ostatnia gałąź dla
  Androida 2.3+) oraz Conscrypt (deklarowane wsparcie od Gingerbread). Weryfikacja runtime — ADR-0004.
- Android 2.3 (API 9) to pierwsza wersja, w której `HttpsURLConnection` wysyła SNI.
  Silnik P:Le rozpoznaje host także po lokalnym adresie gniazda (unikalne `127.80.x.y`), więc
  brak SNI u klienta **nie** jest blokerem samym w sobie — decydują biblioteki i API frameworka.
- API 9 wnosi m.in. `StrictMode`, `DownloadManager`, poprawki NIO/SSL istotne dla silnika.
- `startForeground` jest od API 5, `KeyChain` od API 14, `VpnService` od API 14 — wszystkie
  w zakresie lub za guardem.
- Aplikacje z `targetSdkVersion` < 23 dostają uprawnienia przy instalacji (bez runtime permissions).

## Decyzja

- `minSdkVersion = 9` (Android 2.3).
- `targetSdkVersion = 22` (Android 5.1) — bez runtime permissions, bez ograniczeń tła z API 26+.
- Oficjalne wsparcie: API 9–22. API 23+ (6.0+) — „może działać”, bez testów i bez gwarancji.
- Android 2.1/2.2 (API 7–8) — **poza zakresem**.
- Lint `NewApi` i `InlinedApi` jako błąd; każde API > 9 za `Build.VERSION.SDK_INT` z fallbackiem.
- Macierz testów: emulatory API 10, 16, 19, 22 (x86, obrazy `default` z `adb root`)
  + fizyczne urządzenie Sony Xperia Arc S (ARMv7, 512 MB RAM).

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| minSdk 7/8 (2.1/2.2) | więcej starych urządzeń | brak OkHttp 3.12 i Conscrypt, brak SNI w kliencie, uboższe API | koszt utrzymania dwóch stosów sieciowych |
| minSdk 14 (4.0) | KeyChain, VpnService, Holo bez guardów | wyklucza 2.3 — znaczną część docelowych urządzeń | sprzeczne z celem projektu |
| targetSdk 23+ | — | runtime permissions, Doze, ograniczenia tła | bez korzyści dla urządzeń docelowych |

## Konsekwencje

- Kod musi działać na Dalviku 2.3: limit 65 536 metod w jednym DEX, LinearAlloc (~5 MB na 2.x),
  brak multidex — budżet monitorowany w CI (ADR-0008).
- Brak AndroidX/AppCompat; UI na frameworku (Holo od API 11 przez `values-v11`).
- Moduły czysto javowe muszą być sprawdzane względem API 9 poza Android lint (ADR-0003).
- Na 6.0+ aplikacja może działać, ale zgłoszenia z tych wersji nie są priorytetem.

## Weryfikacja

- Wsparcie API 9 przez OkHttp 3.12.x: changelog OkHttp 3.x i ogłoszenie „OkHttp 3.13 Requires Android 5+”.
- Instalacja i uruchomienie pustej aplikacji na API 10 i 22 — kryterium ukończenia Fazy 0, wynik w ADR-0002.
