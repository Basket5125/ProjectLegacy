# ADR-0004: TLS dla połączeń upstream — OkHttp 3.12.13 + Conscrypt 2.5.3 + własny bundle CA

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 0 (implementacja w Fazie 2)

## Kontekst

Handlery tweaków łączą się z **aktualnymi** API (upstream). Dzisiejsze serwery wymagają
TLS 1.2+ i nowych szyfrów, a ich certyfikaty często wiszą na ISRG Root X1 (Let's Encrypt).

Zmierzone w spike'u Fazy 0 (emulatory x86 API 10/16/22 + Sony Xperia Arc S LT18i, 2.3.4, ARMv7):

| Wariant | API 10 emu | LT18i (2.3.4) | API 16 | API 22 |
|---|---|---|---|---|
| TLS platformy (OkHttp, howsmyssl) | TLS 1.0, `TLS_RSA_WITH_AES_128_CBC_SHA` | TLS 1.0 | TLS 1.0 | TLS 1.2 ECDHE-GCM |
| TLS platformy → serwer Let's Encrypt | ❌ `tlsv1 alert protocol version` | ❌ | ❌ | ✅ |
| Systemowy magazyn CA — ISRG Root X1 | ❌ brak | ❌ brak | ❌ | ❌ |
| **Conscrypt 2.5.3** | ❌ **SIGSEGV w `libconscrypt_jni.so`** (init BoringSSL, `pthread_once`) | ✅ **TLS 1.3** `TLS_CHACHA20_POLY1305_SHA256`; LE: TLS 1.2 ECDHE-RSA-AES128-GCM | ✅ TLS 1.3 | ✅ TLS 1.3 |

Dalsze fakty:

- OkHttp 3.12.x to ostatnia gałąź dla API 9+ (3.13+ wymaga API 21). Ostatnie wydanie: 3.12.13.
- `conscrypt-android` **2.5.3 to ostatnia wersja z `minSdk 9`** (2.6.x+ ma `minSdk 21`).
  ABI w AAR: `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64` — **brak `armeabi` (ARMv5)**.
  `.so` ~1,3 MB na `armeabi-v7a`.
- OkHttp 3.12 **nie** wybiera Conscrypt sam (platforma zostaje `AndroidPlatform`) — trzeba
  podać `SSLContext` z providera Conscrypt.
- Conscrypt 2.5.3 na Androidzie **nie dostarcza `TrustManagerFactory`** („PKIX implementation not found”).
- Crash Conscrypt to sygnał natywny — **nie da się go złapać w Javie**.
- Zegar fabrycznej Xperii stał na 1980-01-06 → walidacja ważności prawdziwych certyfikatów
  nie przechodzi („not valid until …”). Na starych telefonach to częsty stan (padnięta bateria RTC,
  brak NITZ).

## Decyzja

1. **Klient upstream:** OkHttp **3.12.13** + Okio **1.15.0**.
2. **Provider TLS:** `conscrypt-android` **2.5.3** (przypięty — wyższe wersje odpadają przez minSdk).
   `SSLContext.getInstance("TLS", conscryptProvider)` przekazywany jawnie do
   `OkHttpClient.Builder.sslSocketFactory(factory, trustManager)`. **Nie** instalujemy Conscrypt
   jako globalnego providera (`insertProviderAt`) — nie zmieniamy zachowania reszty procesu.
3. **Zaufanie:** własny `X509TrustManager` zbudowany z dołączonego **Mozilla CA bundle**
   (curl.se, przypięty SHA-256, aktualizowany skryptem; MPL-2.0). Magazyn systemowy nie jest używany
   dla upstream. Bundle parsowany raz i cache'owany (parse na LT18i: 386–640 ms).
4. **Sonda Conscrypt w osobnym procesie:** przy pierwszym starcie (i po aktualizacji P:Le/systemu)
   silnik uruchamia `:probe` (osobny proces), który ładuje Conscrypt i wykonuje lokalny handshake.
   Wynik zapisywany trwale: `CONSCRYPT_OK` / `CONSCRYPT_CRASHED` / `CONSCRYPT_NO_ABI`.
   Proces `:engine` ładuje Conscrypt **tylko** przy `CONSCRYPT_OK`.
5. **Fallback, gdy Conscrypt niedostępny** (ARMv5, crash, brak ABI):
   - API 20+ (TLS 1.2 w platformie) → TLS platformy + bundle CA;
   - API 9–19 → upstream lokalny **wyłączony**; tweak działa tylko w **trybie zdalnym** (prompt §6.5),
     jeśli manifest na to pozwala, inaczej capability „upstream” = `UNSUPPORTED` z powodem.
   TLS 1.0 platformy **nie** jest akceptowanym fallbackiem.
6. **Zegar systemowy:** jeśli czas urządzenia jest wcześniejszy niż data buildu P:Le, silnik
   zgłasza capability-błąd „Ustaw datę i godzinę” zamiast mylącego błędu TLS. Nie wyłączamy
   walidacji ważności certyfikatów.
7. **Bez ALPN `h2`** po stronie upstream nie jest wymagane — OkHttp 3.12 sam negocjuje h2/http1.1;
   ograniczenie do HTTP/1.1 dotyczy wyłącznie **lokalnego** serwera (prompt §5.3).

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| TLS platformy | 0 KB | TLS 1.0 na API 9–19, odrzucany przez nowe serwery | nie działa |
| Conscrypt 2.6+ | nowsze poprawki | `minSdk 21` | sprzeczne z ADR-0001 |
| Globalny `insertProviderAt` | prostota | zmienia zachowanie całego procesu; crash = śmierć silnika | ryzyko |
| Własny build BoringSSL/wolfSSL przez JNI | pełna kontrola, ARMv5 | ogromny koszt utrzymania, NDK | nieproporcjonalne |
| Tylko tryb zdalny dla 2.3 | brak natywnych bibliotek | zależność od serwera, prywatność | zostaje fallbackiem |

## Konsekwencje

- APK rośnie o `.so` Conscrypt: ~1,3 MB (v7a) + ~2,3 MB (x86). Rozważyć osobne APK per ABI
  albo wycięcie `x86_64`/`arm64-v8a` (64-bit nie występuje w zakresie API 9–20) — decyzja w Fazie 2.
- Liczba metod: OkHttp+Okio ~1,1 tys. po R8; Conscrypt ~3,3–4,4 tys. po R8 (zależnie od reguł keep).
  Wąskie reguły keep Conscrypt **niezweryfikowane w runtime** — do sprawdzenia w Fazie 2.
- **E2E na emulatorze API 10 x86 przejdzie ścieżką fallback**, nie Conscrypt. Ścieżkę Conscrypt
  na 2.3 testujemy na fizycznym LT18i (ARMv7).
- Zasoby Java z JAR-ów (np. `publicsuffixes.gz` OkHttp) muszą trafić do APK — sprawdzić w buildzie.
- OkHttp 3.12 nie dostaje już poprawek bezpieczeństwa — upstream to jedyna ścieżka sieciowa
  z zewnętrznym światem, więc trzymamy minimalną powierzchnię (bez cookies, bez cache HTTP OkHttp).

## Weryfikacja

Logi spike'u: `spike-libs/logs/` (scratchpad sesji Fazy 0), m.in. `lt18i-*.txt`,
`conscrypt-crash-api10.txt`. Niezweryfikowane: przyczyna crasha Conscrypt na x86 API 10;
urządzenie ARMv5; zaufanie z bundle na LT18i z poprawnym zegarem (zegar telefonu: 1980).
