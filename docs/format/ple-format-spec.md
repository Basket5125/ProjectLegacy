# Specyfikacja formatu paczki `.ple` — wersja formatu 1

- **Status:** obowiązująca od Fazy 1
- **Implementacja referencyjna:** moduł `format` (`net.ple.format`), narzędzie `ple-cli`
- **Schemat manifestu:** [manifest.schema.json](manifest.schema.json) (pomocniczy — wiążąca jest ta specyfikacja i walidator)
- **Powiązane ADR:** 0005 (podpis), 0006 (BC), 0007 (JSON), 0009 (konflikty przechwytywania), 0010 (zakres wersji Androida)

Słowa MUSI / NIE WOLNO / POWINIEN mają znaczenie jak w RFC 2119.

---

## 1. Kontener

Paczka to archiwum ZIP z rozszerzeniem `.ple` (MIME `application/vnd.ple.tweak`).

| Ścieżka | Wymagany | Opis |
|---|---|---|
| `manifest.json` | tak | manifest (sekcja 2) |
| `classes.dex` | tak | kod tweaka, DEX `035`, skompilowany przeciw `sdk` (d8 `--min-api 9`) |
| `assets/**` | nie | dowolne pliki tweaka |
| `icon.png` | nie | ikona PNG, zalecane 96×96 |
| `CHECKSUMS` | tak | sumy SHA-256 (sekcja 3) |
| `SIGNATURE` | nie* | podpis Ed25519 `CHECKSUMS` (sekcja 4) |

\* Paczka bez `SIGNATURE` jest „niepodpisana” — instalowalna tylko w trybie deweloperskim.

### 1.1. Reguły bezpieczeństwa ZIP

Czytnik MUSI odrzucić paczkę, gdy:

1. Dwa wpisy mają tę samą nazwę (po normalizacji: dokładne porównanie bajtowe UTF-8). *Uzasadnienie: klasa błędów
   „Android master key” — różne parsery widzą różne pliki.*
2. Nazwa wpisu narusza regułę ścieżki (1.2).
3. Wpis jest zaszyfrowany albo używa metody kompresji innej niż STORED (0) lub DEFLATED (8).
4. Plik (nie katalog) znajduje się poza zbiorem `CHECKSUMS` ∪ {`CHECKSUMS`, `SIGNATURE`}.
5. Plik wymieniony w `CHECKSUMS` nie istnieje w ZIP.
6. Limity (liczone na **faktycznie odczytanych** bajtach, nie na deklaracjach z nagłówków):
   - liczba wpisów ≤ 4096,
   - pojedynczy plik po rozpakowaniu ≤ 32 MiB,
   - suma po rozpakowaniu ≤ 64 MiB,
   - `manifest.json` ≤ 256 KiB, `CHECKSUMS` ≤ 512 KiB, `SIGNATURE` ≤ 4 KiB.

Wpisy-katalogi (nazwa kończy się na `/`, rozmiar 0) są ignorowane. Jedynym źródłem prawdy o zawartości jest
**centralny katalog** ZIP (`java.util.zip.ZipFile`); silnik rozpakowuje paczkę tym samym mechanizmem,
którym ją zweryfikował.

### 1.2. Reguła ścieżki

Ścieżka pliku w paczce MUSI:

- składać się z segmentów rozdzielonych `/`, każdy segment pasuje do `[A-Za-z0-9_][A-Za-z0-9._-]*`,
- nie zawierać segmentów `.` ani `..`, nie zaczynać się od `/`, nie mieć pustych segmentów,
- mieć długość ≤ 255 bajtów.

Porównania ścieżek są wrażliwe na wielkość liter. Dwie ścieżki różniące się tylko wielkością liter
są **błędem** (systemy plików FAT na kartach SD na starym Androidzie ich nie rozróżniają).

---

## 2. `manifest.json`

Kodowanie UTF-8 bez BOM. Dokument JSON (RFC 8259) — obiekt. Duplikat klucza w obiekcie = błąd.
Głębokość zagnieżdżenia ≤ 32.

### 2.1. Pola

| Pole | Typ | Wymagane | Reguły |
|---|---|---|---|
| `formatVersion` | int | tak | `1`. Wartość > 1 → błąd „paczka wymaga nowszego P:Le” |
| `id` | string | tak | identyfikator (2.2) |
| `name` | string | tak | 1–64 znaki, bez znaków sterujących |
| `version` | string | tak | SemVer 2.0.0 (2.3) |
| `author` | object | tak | `name` string 1–64 (wymagane), `contact` string ≤ 256 (opcjonalne) |
| `description` | string | nie | ≤ 4000 znaków |
| `sdkVersion` | int | tak | ≥ 1; wersja API `sdk`, przeciw której zbudowano tweak |
| `android` | object | nie | `minSdk` int (domyślnie 9, ≥ 9), `maxSdk` int (brak = bez górnej granicy), `minSdk ≤ maxSdk` — ADR-0010 |
| `targets` | array | nie | lista docelowych aplikacji (2.5) |
| `intercept` | array | tak, ≥ 1 | przechwytywane hosty (2.6) |
| `entryPoint` | string | tak | pełna nazwa klasy Java implementującej `net.ple.sdk.Tweak` |
| `depends` | array | nie | zależności (2.7) |
| `conflicts` | array | nie | `{ "id": <id lub virtual>, "version": <zakres, opcjonalnie> }` |
| `provides` | array | nie | lista nazw wirtualnych `virtual:<nazwa>` (2.8) |
| `requires` | array | nie | capability wymagane (2.9) |
| `optional` | array | nie | capability opcjonalne (2.9) |
| `settings` | array | nie | ustawienia (2.10) |
| `remote` | object | nie | tryb zdalny (2.11) |

Nieznane pole (na dowolnym poziomie) → **ostrzeżenie** `unknown-field` (nie błąd). `ple pack` wypisuje
ostrzeżenia; `ple pack --strict` traktuje je jako błędy.

### 2.2. Identyfikator paczki

```
id      = segment 1*("." segment)
segment = lower *(lower / digit) *("-" 1*(lower / digit))
```

Co najmniej dwa segmenty, ≤ 128 znaków. Przykłady poprawne: `net.example.pinterest-legacy`, `net.ple.core-oauth`.
Niepoprawne: `Pinterest`, `net..x`, `net.-x`, `net.x-`.

### 2.3. Wersje — SemVer 2.0.0

`MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD]`, bez zer wiodących w liczbach, kolejność według SemVer 2.0.0 §11
(metadane `+BUILD` ignorowane przy porównaniu, ale dwie paczki o tym samym `id` i wersji różniące się tylko
`+BUILD` to **ta sama wersja**).

### 2.4. Zakresy wersji

```
range       = comparators *( "||" comparators )      ; alternatywa
comparators = comparator *( SP comparator )          ; koniunkcja
comparator  = [op] version / "*" / "^" version / "~" version
op          = ">=" / "<=" / ">" / "<" / "="
```

- Brak operatora = `=`.
- `^1.2.3` ≡ `>=1.2.3 <2.0.0`; `^0.2.3` ≡ `>=0.2.3 <0.3.0`; `^0.0.3` ≡ `>=0.0.3 <0.0.4`.
- `~1.2.3` ≡ `>=1.2.3 <1.3.0`.
- `*` ≡ dowolna wersja wydania (bez prerelease).
- **Prerelease:** wersja z prerelease spełnia zbiór komparatorów tylko wtedy, gdy któryś komparator w **tym samym**
  zbiorze zawiera prerelease o tym samym `MAJOR.MINOR.PATCH` (reguła npm). Przykład: `1.3.0-beta.2` spełnia
  `>=1.3.0-beta.1 <2.0.0`, ale nie `>=1.0.0 <2.0.0`.
- Pusty string, nieznany operator, niepoprawna wersja → błąd z pozycją znaku.

### 2.5. `targets`

`{ "package": <nazwa pakietu Androida>, "versionCodes": { "min": int, "max": int } }`

- `package`: segmenty `[a-zA-Z][a-zA-Z0-9_]*` rozdzielone `.`, ≥ 2 segmenty.
- `versionCodes` opcjonalne; `min`, `max` opcjonalne, ≥ 0, `min ≤ max`.
- Informacyjne (UI pokazuje, czy aplikacja jest zainstalowana i czy wersja pasuje) — nie blokuje instalacji.

### 2.6. `intercept`

```json
{ "host": "api.pinterest.com", "schemes": ["https"], "ports": [443],
  "paths": ["/v3/"], "mode": "handle", "extends": "net.ple.core-pinterest" }
```

| Pole | Domyślnie | Reguły |
|---|---|---|
| `host` | — | nazwa DNS w ASCII, małe litery (IDN jako punycode `xn--`), etykiety 1–63 znaki `[a-z0-9-]` bez `-` na brzegach, ≥ 2 etykiety, ≤ 253 znaki. Wildcard tylko jako pierwsza etykieta `*.` (`*.pinimg.com` = dowolna **jedna lub więcej** etykiet przed `pinimg.com`, nie sam `pinimg.com`). Adres IP → błąd. |
| `schemes` | `["https"]` | niepusty podzbiór `{"http","https"}`, bez duplikatów |
| `ports` | `[80]` dla http, `[443]` dla https (wg `schemes`) | 1–65535, bez duplikatów |
| `paths` | `["/"]` | prefiksy ścieżek; każdy zaczyna się od `/`; służą **wyłącznie** do wykrywania konfliktów (ADR-0009) |
| `mode` | `"handle"` | `"handle"` (handler tweaka) lub `"passthrough"` (ruch przekazywany do prawdziwego serwera) |
| `extends` | brak | `id` paczki, którą ten wpis rozszerza (ADR-0009). Paczka MUSI mieć ją w `depends`. |

Wpis z wildcardem wymaga capability obsługującej wildcardy (`vpn`) — w trybie `hosts` nie da się go
zrealizować (prompt §5.1). Walidator manifestu tego **nie** sprawdza; robi to sprawdzenie instalowalności (5.2).

### 2.7. `depends`

`{ "id": <id lub virtual:nazwa>, "version": <zakres> }`

- `version` opcjonalne (brak = `*`). Dla `virtual:` pole `version` jest **zabronione** (wirtualne nie mają wersji).
- Zależność od samego siebie → błąd. Duplikat `id` w `depends` → błąd.

### 2.8. `provides`

Lista `virtual:<nazwa>`, `nazwa` = `[a-z0-9]+(-[a-z0-9]+)*`. Paczka może zależeć od nazwy wirtualnej; spełnia ją
dowolna włączona paczka, która ją dostarcza. Paczka może jednocześnie `provides` i `conflicts` z tą samą nazwą
wirtualną — wtedy tylko jeden dostawca może być włączony (wzorzec „wzajemnie wykluczające się implementacje”,
jak w Debianie); własna paczka nie koliduje sama ze sobą.

### 2.9. Capabilities

Znane identyfikatory (formatVersion 1): `root`, `hosts`, `iptables_redirect`, `ca_trust`, `vpn`, `xposed`.
Nieznany identyfikator w `requires` → **błąd**; w `optional` → ostrzeżenie. Ten sam identyfikator w `requires`
i `optional` → błąd.

### 2.10. `settings`

Wspólne pola: `key` (`[a-zA-Z][a-zA-Z0-9_]{0,63}`, unikalny), `type`, `label` (1–64, wymagane),
`required` (bool, domyślnie `false`), `description` (≤ 500, opcjonalne).

| `type` | Dodatkowe pola | `default` |
|---|---|---|
| `string` | `maxLength` (1–4096, domyślnie 256) | string |
| `secret` | `maxLength` jak wyżej | **zabroniony** |
| `bool` | — | bool |
| `int` | `min`, `max` (opcjonalne, `min ≤ max`) | int w zakresie |
| `enum` | `values`: niepusta lista unikalnych stringów | jeden z `values` |

Wartości `secret` nigdy nie trafiają do logów ani do trybu rejestratora (prompt §4.1).

### 2.11. `remote`

`{ "allowed": bool, "defaultEndpoint": <URL https lub null>, "pins": ["sha256/<base64>"...] }`

- `allowed` domyślnie `false`.
- `defaultEndpoint` MUSI mieć schemat `https`. Jeśli jest ustawiony, `pins` MUSI zawierać ≥ 1 odcisk SPKI
  (SHA-256 z `SubjectPublicKeyInfo`, base64 standardowe z dopełnieniem, 44 znaki) — prompt §6.5.
- `defaultEndpoint` ustawiony przy `allowed: false` → błąd.

### 2.12. Raport błędów

Każdy problem walidacji ma: `severity` (`ERROR`/`WARNING`), `path` (JSONPath, np. `$.intercept[1].host`),
`code` (stały identyfikator, np. `invalid-host`, `missing-field`, `unknown-field`, `duplicate-key`), `message`
(czytelny opis, po angielsku w kodzie; UI tłumaczy po `code`). Walidator zbiera **wszystkie** problemy, nie
kończy na pierwszym.

### 2.13. Kody błędów

Kody są stałe (stała w `net.ple.format.manifest.ManifestCodes`); raz wydany kod nie zmienia znaczenia.
Wektory zgodności: `format/src/test/resources/manifests/{valid,invalid}/` — każdy `invalid/X.json` ma
`X.expected` z posortowanymi liniami `SEVERITY kod ścieżka`.

| Kod | Poziom | Kiedy |
|---|---|---|
| `too-large` | ERROR | `manifest.json` > 256 KiB (sprawdzane przed parsowaniem) |
| `invalid-encoding` | ERROR | BOM albo niepoprawne UTF-8 |
| `invalid-json` | ERROR | błąd składni JSON (tryb ścisły), zagnieżdżenie > 32, string > 64 Ki znaków, dane po dokumencie |
| `duplicate-key` | ERROR | powtórzony klucz w obiekcie (liczy się pierwsze wystąpienie) |
| `missing-field` | ERROR | brak wymaganego pola (także `values` dla `enum`) |
| `invalid-type` | ERROR | zły typ JSON (np. liczba zamiast stringa, ułamek zamiast liczby całkowitej, `null`) |
| `unknown-field` | WARNING | nieznane pole na dowolnym poziomie |
| `inapplicable-field` | WARNING | pole ustawienia nieobowiązujące dla danego `type` (np. `min` przy `bool`) — ignorowane |
| `invalid-length` | ERROR | długość tekstu (w punktach kodowych) poza dozwolonym zakresem |
| `control-character` | ERROR | znak sterujący C0/C1 (w `description` dozwolone `\n`, `\r`, `\t`) |
| `empty-list` | ERROR | pusta lista tam, gdzie wymagany ≥ 1 element (`intercept`, `schemes`, `ports`, `paths`, `values`) |
| `duplicate-value` | ERROR | powtórzona wartość na liście albo powtórzony `id`/`key`/`package` |
| `out-of-range` | ERROR | liczba poza zakresem (`formatVersion` < 1, `sdkVersion` < 1, `minSdk` < 9, port, `versionCodes`, `maxLength`, `min > max`) |
| `unsupported-format-version` | ERROR | `formatVersion` > 1 — dalsza walidacja jest pomijana |
| `invalid-id` | ERROR | `id`, `extends`, `depends[].id`, `conflicts[].id` niezgodne z gramatyką 2.2 |
| `invalid-version` | ERROR | `version` nie jest SemVer 2.0.0 |
| `invalid-range` | ERROR | niepoprawny zakres wersji (2.4) |
| `invalid-sdk-range` | ERROR | `android.maxSdk` < `android.minSdk` |
| `invalid-entry-point` | ERROR | `entryPoint` nie jest pełną nazwą klasy Java (z pakietem, bez słów kluczowych) |
| `invalid-package-name` | ERROR | `targets[].package` nie jest nazwą pakietu Androida |
| `invalid-host` | ERROR | host niezgodny z 2.6 (wielkie litery, jedna etykieta, zły wildcard, niedozwolone znaki) |
| `ip-host` | ERROR | host jest adresem IP (v4 lub v6) |
| `invalid-scheme` | ERROR | schemat inny niż `http`/`https` |
| `invalid-path` | ERROR | prefiks ścieżki nie zaczyna się od `/`, ma spacje, znaki spoza ASCII, `?` lub `#` |
| `invalid-mode` | ERROR | `mode` inny niż `handle`/`passthrough` |
| `extends-without-depends` | ERROR | `extends` wskazuje paczkę, której nie ma w `depends` (ADR-0009) |
| `extends-self` | ERROR | `extends` wskazuje własne `id` |
| `self-dependency` | ERROR | paczka zależy od samej siebie |
| `self-conflict` | ERROR | paczka koliduje sama ze sobą |
| `virtual-with-version` | ERROR | `version` przy nazwie wirtualnej (w `depends` lub `conflicts`) |
| `invalid-virtual-name` | ERROR | nazwa wirtualna niezgodna z 2.8 |
| `unknown-capability` | ERROR / WARNING | nieznana capability: w `requires` błąd, w `optional` ostrzeżenie (wpis zostaje — nowszy silnik może ją znać) |
| `capability-required-and-optional` | ERROR | ta sama capability w `requires` i `optional` |
| `invalid-setting-key` | ERROR | `key` niezgodny z `[a-zA-Z][a-zA-Z0-9_]{0,63}` |
| `invalid-setting-type` | ERROR | nieznany `type` ustawienia |
| `secret-default` | ERROR | `default` przy `secret` |
| `invalid-default` | ERROR | `default` spoza `values`, spoza `[min, max]` albo dłuższy niż `maxLength` |
| `invalid-endpoint` | ERROR | `defaultEndpoint` nie jest URL `https://host...` (bez danych logowania i fragmentu) |
| `endpoint-not-allowed` | ERROR | `defaultEndpoint` ustawiony przy `allowed: false` |
| `missing-pins` | ERROR | `defaultEndpoint` bez żadnego pinu |
| `invalid-pin` | ERROR | pin nie ma postaci `sha256/` + 44 znaki base64 kodujące dokładnie 32 bajty |

Kody instalowalności (5.2, `net.ple.format.install.Installability`): `android-too-old`, `android-too-new`,
`sdk-too-new`, `capability-unsupported`, `wildcard-needs-vpn` — zawsze ERROR.

---

## 3. `CHECKSUMS`

Kanoniczny plik tekstowy UTF-8, zgodny z wyjściem `sha256sum`:

```
<64 małe hex>␠␠<ścieżka>\n
```

- Jedna linia na każdy plik paczki poza `CHECKSUMS` i `SIGNATURE`; posortowane rosnąco po bajtach UTF-8 ścieżki.
- Separator: dokładnie dwie spacje; zakończenie linii `\n` (także po ostatniej); bez pustych linii, bez BOM.
- Plik w niekanonicznej postaci (zła kolejność, wielkie litery hex, `\r`, duplikaty) → paczka odrzucona.

## 4. `SIGNATURE`

```
ple-signature-v1
algorithm: ed25519
key-id: <16 małych hex>
signature: <base64 standardowe, 88 znaków>
```

- Linie w tej kolejności, zakończone `\n`, bez dodatkowych linii.
- `key-id` = pierwsze 8 bajtów SHA-256 z 32-bajtowego klucza publicznego Ed25519, hex.
- Podpisywana wiadomość: `"ple:checksums:v1"` ‖ `0x00` ‖ bajty pliku `CHECKSUMS`
  (separacja domen — podpisu paczki nie da się użyć jako podpisu indeksu repozytorium i odwrotnie;
  indeks w Fazie 4 użyje prefiksu `ple:index:v1`).
- Ed25519 czysty (RFC 8032 §5.1), bez prehash i bez kontekstu.

### 4.1. Pliki kluczy (`ple keygen`)

- Publiczny `<nazwa>.pub` — jedna linia: `ple-pubkey-v1 <base64 32 B> <komentarz>\n`.
- Prywatny `<nazwa>.key` — jedna linia: `ple-secretkey-v1 <base64 32 B seed>\n`, uprawnienia `0600`.
  `ple keygen` odmawia nadpisania istniejących plików.

## 5. Weryfikacja i instalowalność

### 5.1. Weryfikacja paczki (kolejność)

1. Reguły ZIP (1.1) i ścieżek (1.2).
2. Kanoniczność `CHECKSUMS`; zgodność zbioru plików; SHA-256 każdego pliku (liczone strumieniowo z limitem).
3. Manifest: parsowanie i walidacja (sekcja 2). Błędy → odrzucenie.
4. `classes.dex`: nagłówek `dex\n035\0` (inne wersje → błąd: Dalvik 2.3 ich nie wczyta).
5. Podpis (jeśli jest): format, `key-id` znany w magazynie zaufanych kluczy, poprawność Ed25519.

Wynik podpisu: `TRUSTED(keyId, label)` / `UNKNOWN_KEY(keyId)` / `UNSIGNED` / `INVALID(powód)`.
`INVALID` zawsze blokuje instalację (także w trybie deweloperskim). `UNKNOWN_KEY` i `UNSIGNED` — tylko w trybie
deweloperskim, z ostrzeżeniem.

### 5.2. Instalowalność na urządzeniu

Sprawdzana na zweryfikowanym manifeście z informacjami o urządzeniu (`DeviceProfile`: `sdkInt`, obsługiwane
`sdkVersion` silnika, stan capabilities). Powody odmowy (wszystkie zbierane):

- `android-too-old` / `android-too-new` — `sdkInt` poza `[minSdk, maxSdk]` (ADR-0010),
- `sdk-too-new` — `sdkVersion` > maksymalne wspierane przez silnik („zaktualizuj P:Le”),
- `capability-unsupported` — wymagana capability `UNSUPPORTED` (z powodem),
- `wildcard-needs-vpn` — wpis z wildcardem, a capability `vpn` niedostępna.

### 5.3. Kody błędów paczki

Kody zgłaszane przez czytnik paczki (`net.ple.format.pkg.PackageReader`), parser `CHECKSUMS`, pliki kluczy
i weryfikację podpisu (`net.ple.format.sign`). `path` w raporcie to ścieżka pliku w paczce (pusta dla problemów
całego archiwum). Wszystkie mają `severity = ERROR`.

| Kod | Etap 5.1 | Znaczenie |
|---|---|---|
| `zip-malformed` | 1 | uszkodzone archiwum: brak rekordu EOCD na końcu pliku, dane za EOCD, centralny katalog nie kończy się tuż przed EOCD, nagłówki nachodzą na siebie, katalog z treścią, błąd dekompresji |
| `zip64-unsupported` | 1 | archiwum ZIP64 (lokalizator ZIP64, liczniki `0xFFFF` lub rozmiary/przesunięcia `0xFFFFFFFF`) |
| `zip-multi-disk` | 1 | archiwum wieloczęściowe |
| `too-many-entries` | 1 | więcej niż 4096 wpisów |
| `duplicate-entry` | 1 | ta sama nazwa wpisu więcej niż raz (sprawdzane na własnym parserze centralnego katalogu — niezależnie od tego, co robi `ZipFile` danej platformy) |
| `local-header-mismatch` | 1 | nagłówek lokalny różni się od centralnego (nazwa, metoda, flagi; CRC i rozmiary, gdy brak deskryptora danych) |
| `unsupported-zip-flags` | 1 | flagi ogólnego przeznaczenia spoza dozwolonych bitów 1, 2, 3, 11 |
| `invalid-path` | 1 | nazwa narusza regułę ścieżki 1.2 (w tym bajty spoza ASCII) |
| `case-collision` | 1 | dwie ścieżki różniące się tylko wielkością liter |
| `encrypted-entry` | 1 | wpis zaszyfrowany |
| `unsupported-compression` | 1 | metoda kompresji inna niż STORED/DEFLATED |
| `entry-too-large` | 1–2 | plik ponad limit (32 MiB; `manifest.json` 256 KiB, `CHECKSUMS` 512 KiB, `SIGNATURE` 4 KiB) — według deklaracji **lub** faktycznie odczytanych bajtów |
| `package-too-large` | 1–2 | suma rozpakowanych plików ponad 64 MiB |
| `entry-size-mismatch` | 2 | liczba faktycznie odczytanych bajtów różna od rozmiaru w centralnym katalogu |
| `missing-checksums` | 2 | brak `CHECKSUMS` |
| `checksums-not-canonical` | 2 | `CHECKSUMS` nie jest w postaci kanonicznej (sekcja 3) |
| `unlisted-file` | 2 | plik w archiwum, którego nie ma w `CHECKSUMS` |
| `missing-file` | 2 | plik z `CHECKSUMS`, którego nie ma w archiwum |
| `missing-manifest` | 2 | `CHECKSUMS` nie wymienia `manifest.json` |
| `missing-dex` | 2 | `CHECKSUMS` nie wymienia `classes.dex` |
| `checksum-mismatch` | 2 | SHA-256 pliku różne od `CHECKSUMS` |
| `invalid-dex-header` | 4 | `classes.dex` nie zaczyna się od `dex\n035\0` |
| `signature-malformed` | 5 | `SIGNATURE` niezgodny z formatem sekcji 4 → `INVALID` |
| `signature-unknown-algorithm` | 5 | algorytm inny niż `ed25519` → `INVALID` |
| `signature-invalid` | 5 | klucz znany, podpis się nie zgadza → `INVALID` |
| `key-malformed` | — | plik klucza `.pub`/`.key` niezgodny z 4.1 (`ple-cli`, import kluczy w menedżerze) |

## 6. Rozwiązywanie zależności

Opisane w ADR-0009/0010; implementacja `net.ple.format.resolve`. Wejście: zainstalowane paczki (ze stanem
włączona/wyłączona), dostępne paczki (repozytoria + plik), profil urządzenia, żądanie (instaluj/aktualizuj/
włącz/wyłącz/odinstaluj, opcja kaskady). Wyjście: **plan** (uporządkowana lista akcji) albo **odmowa** z pełnym
wyjaśnieniem (łańcuch przyczyn). Resolver jest czystą funkcją — nic nie wykonuje.

Gwarancje planu:

- Kandydaci odfiltrowani wg instalowalności (5.2); spośród pasujących wybierana najwyższa wersja.
- Zależności spełnione dla każdej włączonej paczki; brak cykli w grafie zależności włączonych paczek
  (cykl → odmowa ze ścieżką cyklu).
- Brak konfliktów (`conflicts` sprawdzane w obie strony, z uwzględnieniem `provides`).
- Brak konfliktów przechwytywania (ADR-0009).
- Kolejność akcji: instalacja/włączenie w porządku topologicznym (zależności najpierw), wyłączenie/odinstalowanie
  w odwrotnym.
- Wyłączenie/odinstalowanie paczki, od której zależą włączone paczki: bez kaskady → odmowa z listą **wszystkich**
  (także pośrednio) zależnych; z kaskadą → plan wyłącza zależne, a gdy wszyscy dotychczasowi dostawcy zależności
  są odinstalowywani — odinstalowuje je. Zależny, którego zależność spełnia inny włączony dostawca (np. ta sama
  nazwa wirtualna), nie jest ruszany.
- Determinizm: ten sam stan wejścia → ten sam plan (remisy rozstrzygane leksykograficznie po `id`).

### 6.1. Szczegóły semantyki (implementacja referencyjna)

- Zależność bez `version` akceptuje każdą wersję, **także prerelease**.
- Zainstalowana wersja spełniająca zależność jest zachowywana (brak niezamówionych aktualizacji); wyłączona,
  spełniająca — jest włączana, zanim resolver sięgnie po nowszą z repozytorium. Automatycznych obniżeń wersji
  nie ma (tylko instalacja z pliku).
- Wirtualne: najpierw włączony dostawca (nic nie zmienia), potem zainstalowany wyłączony (włączenie), potem
  dostępni — wg najwyższej wersji, remis po `id`. Wybór spośród > 1 kandydata daje ostrzeżenie.
- `conflicts`, cykle i konflikty przechwytywania dotyczą tylko **włączonych** paczek (wyłączona paczka nie działa).
- Paczki, które zostają włączone i niezmienione, nie są ponownie filtrowane ani rozwiązywane: jeśli zmiana je
  psuje, odmowa (`has-dependents`/`breaks-dependent`) albo — z kaskadą — ich wyłączenie.
- `updateAll` jest „best effort": paczka, której nie da się zaktualizować bez psucia innych, zostaje
  (ostrzeżenie `update-held-back`). Pojedyncze `update` w takiej sytuacji kończy się odmową z przyczyną.
- Przeszukiwanie z nawrotami ma limit kroków (domyślnie 10 000) → `resolution-too-complex`.

### 6.2. Kody odmów i ostrzeżeń resolvera

| Kod | Rodzaj | Znaczenie |
|---|---|---|
| `unsatisfiable-dependency` | odmowa | brak wersji/dostawcy spełniającego zależność lub żądanie |
| `no-compatible-version` | odmowa | wersje istnieją, ale filtr urządzenia odrzucił wszystkie (powody w łańcuchu) |
| `dependency-cycle` | odmowa | cykl zależności w docelowym zbiorze włączonych |
| `conflict` | odmowa | `conflicts` między włączonymi paczkami |
| `intercept-conflict` | odmowa | nakładające się przechwytywanie bez `extends` (ADR-0009) |
| `has-dependents` | odmowa | wyłączenie/odinstalowanie zepsułoby włączone paczki (lista; kaskada pomaga) |
| `breaks-dependent` | odmowa | zmiana wersji zepsułaby włączoną paczkę |
| `not-installed` | odmowa | operacja na niezainstalowanej paczce |
| `not-found` | odmowa | żadne repozytorium ani plik nie oferuje paczki |
| `filtered` | odmowa | jawnie żądana wersja odrzucona przez filtr urządzenia |
| `invalid-request` | odmowa | sprzeczne operacje na tym samym `id` |
| `resolution-too-complex` | odmowa | przekroczony limit kroków |
| `already-installed`, `already-enabled`, `already-disabled`, `up-to-date` | ostrzeżenie | nic do zrobienia |
| `newer-version-incompatible` | ostrzeżenie | nowsza wersja pominięta przez filtr (np. `minSdk`) |
| `update-held-back` | ostrzeżenie | `updateAll` nie mógł zaktualizować paczki |
| `virtual-provider-chosen` | ostrzeżenie | wybrano jednego z kilku dostawców nazwy wirtualnej |
| `cascade-disabled`, `cascade-removed` | ostrzeżenie | paczka wyłączona/odinstalowana przez kaskadę |
