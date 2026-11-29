# ADR-0011: Architektura silnika i podział na moduły (Faza 2)

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 2

## Kontekst

Silnik (prompt §5–§7) łączy logikę niezależną od Androida (TLS, HTTP, routing, DNS, PKI) z logiką wymagającą
Androida i roota (usługa, su, hosts, iptables, magazyn CA, DexClassLoader). Testy JVM są szybkie i deterministyczne;
testy na urządzeniu — wolne i kruche. Chcemy maksymalnie dużo testować na JVM.

## Decyzja

### Moduły

| Moduł | Typ | Zawartość |
|---|---|---|
| `engine-core` | java-library (animal-sniffer API 9) | parser ClientHello/SNI, serwer TLS na `SSLEngine` (blokujące gniazda, pula wątków), parser/serializer HTTP/1.1, router tras, implementacja `net.ple.sdk.Request`, izolacja handlerów (timeout, 502), klient upstream (OkHttp 3.12.13 + wstrzykiwany `SSLSocketFactory`/`X509TrustManager`), własny resolver DNS (DoH + UDP) |
| `pki` | java-library (API 9) | CA urządzenia, certyfikaty leaf, cache, `subject_hash_old`, eksport PEM / format `cacerts`, zapis BKS-V1 |
| `root` | android-library | sesja `su` z protokołem znaczników, wykrywanie su, plik hosts (blok zarządzany), iptables (`PLE_OUTPUT`), systemowy magazyn CA; logika tekstowa w klasach bez API Androida (testy JVM) |
| `engine` | android-library | `EngineService` (proces `:engine`, foreground), boot, IPC (`Messenger`), capabilities z licznikiem referencji i rekoncyliacją, alokacja adresów `127.80.x.y`, menedżer tweaków (weryfikacja + resolver z `format`, `DexClassLoader`), `TweakContext`, sonda Conscrypt, magazyn sekretów |
| `testapps/oldclient` | android-application (minSdk 9) | „stara aplikacja” do E2E: `HttpURLConnection` i Apache `HttpClient` |

Kierunek zależności: `engine` → `engine-core`, `pki`, `root`, `format`, `sdk`; `engine-core` → `sdk`, `format`;
`pki` → `third-party:bouncycastle`. `engine-core`, `pki` i `root` **nie** zależą od siebie nawzajem — łączy je
`engine` przez małe adaptery (kontrakty w `net.ple.engine.core.spi`).

### Kluczowe decyzje techniczne

1. **Model I/O:** gniazdo blokujące na połączenie + `SSLEngine` z własną pętlą wrap/unwrap (prompt §5.3) w puli
   o ograniczonym rozmiarze (domyślnie 8 wątków, kolejka 32, potem odrzucenie). NIO selector odrzucony: na Dalviku
   2.3 ma znane błędy, a skala (jedna stara aplikacja naraz) tego nie wymaga.
2. **Rozpoznanie hosta:** (1) SNI z ręcznie sparsowanego ClientHello (podgląd bajtów przed `SSLEngine`),
   (2) lokalny adres gniazda → mapa `127.80.x.y` → host, (3) zamknięcie połączenia z logiem.
3. **Certyfikaty:** jeden klucz RSA-2048 dla wszystkich leafów (generowany raz — na LT18i keygen trwa 3–5 s),
   osobny certyfikat per host z SAN; `SSLContext` per host z własnym `X509KeyManager` (bez typów keystore,
   które różnią się między Androidem a JVM).
4. **TLS po stronie lokalnej:** TLS 1.0–1.2, szyfry dostępne na 2.3 (`TLS_RSA_WITH_AES_128_CBC_SHA` itd.),
   **bez ALPN** — wymuszone HTTP/1.1. Połączenie nie opuszcza urządzenia (tylko `127.0.0.0/8`).
5. **Izolacja tweaków:** `DexClassLoader` z rodzicem filtrującym — widoczne tylko `java.*`, `javax.*`,
   `android.*`, `net.ple.sdk.*`; wnętrze silnika, BC, OkHttp — niewidoczne. Wyjątek handlera → 502 + log;
   timeout handlera (domyślnie 30 s) → 504; N=5 awarii w 60 s → automatyczne wyłączenie tweaka.
6. **Upstream nie przez system:** własny resolver (DoH na IP bootstrapowe, fallback UDP) wstrzyknięty do OkHttp
   jako `Dns` — systemowy resolver zwraca dla przechwytywanych hostów `127.80.x.y` (pętla).
7. **Trwały stan** (mapa hostów, capabilities, zainstalowane tweaki, ustawienia) w prywatnych plikach JSON
   zapisywanych atomowo (zapis do pliku tymczasowego + `rename`). Bez SQLite — prościej i wystarczy.

## Rozważane alternatywy

| Opcja | Powód odrzucenia |
|---|---|
| Wszystko w module `engine` (android-library) | testy wymagałyby Robolectric/emulatora; wolne i kruche |
| NIO (`Selector`) | błędy NIO na Dalviku 2.x, większa złożoność bez zysku |
| Leaf z osobnym kluczem per host | 3–5 s keygen na każdy nowy host na słabym telefonie |
| Tweaki widzą cały classloader aplikacji | tweak mógłby sięgnąć po klucz CA lub wnętrze silnika |

## Konsekwencje

- Kontrakty `spi` w `engine-core` to stabilny szew; zmiana wymaga aktualizacji adapterów w `engine`.
- `engine-core` zależy od OkHttp 3.12.13 (jar, Java 7) — zgodny z API 9 (zweryfikowane w Fazie 0).
