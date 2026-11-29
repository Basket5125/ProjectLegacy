# ADR-0007: Strumieniowy parser JSON

- **Status:** proponowany
- **Data:** 2026-11-29
- **Faza:** 0 (implementacja w Fazie 1)

## Kontekst

- JSON jest wszędzie: `manifest.json`, `index.json` repozytoriów, odpowiedzi nowych API
  tłumaczone przez handlery, odpowiedzi generowane dla starych aplikacji.
- Urządzenia mają 256–1024 MB RAM i wolne CPU; odpowiedzi API (np. feedy) potrafią mieć
  setki kB — parsowanie do drzewa (DOM) kosztuje pamięć i GC na Dalviku.
- `android.util.JsonReader`/`JsonWriter` są dopiero od API 11. `org.json` jest od API 1, ale
  buduje drzewo, różni się zachowaniem między wersjami Androida i nie ma go na JVM (testy, CLI).
- Ten sam parser musi działać na urządzeniu, w testach JVM i w `ple-cli`.

## Decyzja

**Dołączamy (vendoring) pakiet `com.google.gson.stream` z Gson** (klasy `JsonReader`,
`JsonWriter`, `JsonToken`, `JsonScope`, `MalformedJsonException`) przepakowany do
`net.ple.sdk.json`, w przypiętej wersji, z zachowaniem licencji Apache-2.0 (nagłówki + NOTICE).

- `android.util.JsonReader` jest portem tego samego kodu, więc API jest znane autorom tweaków.
- Moduł `sdk` eksportuje go jako publiczne API dla tweaków; `format` i CLI używają tego samego kodu.
- Na kod nałożone ograniczenia z ADR-0003 (animal-sniffer API 9).
- Pomocnicze: mały, opcjonalny model drzewiasty tylko dla małych dokumentów (manifest),
  zbudowany na readerze — nie dla odpowiedzi API.

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| `android.util.JsonReader` + fallback | 0 metod na 4.x | brak na API 9–10 i na JVM; dwie ścieżki kodu | i tak potrzebny własny parser |
| `org.json` | wbudowany | DOM, różnice między wersjami, brak strumienia | pamięć, niespójność |
| Cały Gson | data binding | ~1–2 tys. metod, refleksja wolna na Dalviku | za ciężki do potrzeb |
| Jackson core | szybki | duży, nowsze wersje wymagają nowszej Javy/Androida | rozmiar, zgodność |
| Napisać od zera | pełna kontrola | ryzyko błędów w przypadkach brzegowych | sprawdzony kod istnieje na licencji Apache-2.0 |

## Konsekwencje

- Utrzymujemy kopię kodu: aktualizacje Gson przeglądamy ręcznie (głównie poprawki bezpieczeństwa,
  np. limity głębokości zagnieżdżenia).
- Dodajemy własne limity: maksymalna głębokość zagnieżdżenia i maksymalna długość stringa —
  ochrona przed złośliwym `index.json`/odpowiedzią upstream.
- Wpis w `docs/dependencies.md` jako kod dołączony (nie artefakt Maven).

## Weryfikacja

- Do zrobienia w Fazie 1: wybór i przypięcie wersji Gson, sprawdzenie animal-sniffer API 9,
  testy JVM (w tym złośliwe wejścia), test na emulatorze API 10.
