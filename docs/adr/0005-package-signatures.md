# ADR-0005: Algorytm podpisu paczek `.ple` i indeksów repozytoriów — Ed25519

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 0 (implementacja w Fazie 1)

## Kontekst

Paczka `.ple` zawiera kod (`classes.dex`) wykonywany w procesie, który ma klucz prywatny CA
zaufanego przez system. Podpis `CHECKSUMS` (i `index.json` repozytoriów) to główna bariera
przed złośliwym tweakiem. Weryfikacja musi działać na Dalviku 2.3, w `ple-cli` (JDK) i w testach JVM.

Zmierzone w spike'u Fazy 0:

| | Ed25519 (BC `rfc8032`, relokowane) | RSA-2048 / SHA-256 (JCA platformy) |
|---|---|---|
| Dostępność na API 9 | czysta Java, działa | ✅ `SHA256withRSA` (provider BC 1.45) |
| Wektor testowy RFC 8032 TV1 na LT18i | ✅ pk, podpis, weryfikacja, wykrycie modyfikacji | — |
| Weryfikacja na LT18i | ~12–13 ms (+ jednorazowo 96–130 ms precompute) | szybka |
| Generowanie klucza na LT18i | ~110 ms (z podpisem) | **2,7–5,1 s** |
| Rozmiar podpisu / klucza publicznego | 64 B / 32 B | 256 B / ~294 B |
| Koszt w DEX po R8 | **~192 metody** | 0 (platforma) |

## Decyzja

- **Ed25519** (RFC 8032, czysty Ed25519 — bez prehash) dla `SIGNATURE` paczek i podpisu `index.json`.
- Implementacja: klasy `org.bouncycastle.math.ec.rfc8032` z BC 1.87, relokowane do `ple.bc.*`
  (ADR-0006), wspólne dla urządzenia, `ple-cli` i testów.
- Format `SIGNATURE` (szczegóły w specyfikacji formatu, Faza 1): identyfikator klucza =
  pierwsze 8 bajtów SHA-256 klucza publicznego (hex) + podpis base64 nad bajtami `CHECKSUMS`.
- Klucze zaufane: wbudowane klucze repozytoriów + klucze dodane przez użytkownika (prompt §4.2).
- Testy: wektory RFC 8032 (sekcja 7.1) uruchamiane na JVM w CI oraz na API 10 w E2E.

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| RSA-2048/SHA-256 przez JCA | 0 metod, dostępne od API 1 | duże podpisy; keygen 3–5 s na LT18i; zachowanie providerów różni się między wersjami | słabsze ergonomicznie, różnice providerów |
| ECDSA P-256 przez JCA | małe podpisy | EC w providerach 2.3 niepewne; ryzyko złego nonce | niepewna dostępność |
| Osobna biblioteka Ed25519 (np. ed25519-java) | mała | kolejna zależność; BC i tak jest w projekcie | duplikacja |

## Konsekwencje

- Weryfikacja deterministyczna i identyczna na każdym urządzeniu (nie zależy od providera systemu).
- Klucz prywatny autora: tylko w `ple-cli` (`ple keygen`), nigdy w repo (`.gitignore`: `keys/`).
- Brak wsparcia sprzętowych magazynów kluczy dla autorów — akceptowalne.

## Weryfikacja

Spike Fazy 0: `spike-libs/logs/lt18i-*.txt`, `bc-api10.txt` (scratchpad sesji). Test RFC 8032 TV1
przeszedł na emulatorze API 10 i na LT18i.
