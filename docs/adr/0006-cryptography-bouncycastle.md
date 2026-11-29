# ADR-0006: Kryptografia — relokowany BouncyCastle 1.87 (lightweight API), BKS-V1

- **Status:** przyjęty
- **Data:** 2026-11-29
- **Faza:** 0 (implementacja w Fazie 1–2)

## Kontekst

Potrzebujemy: generowania CA i certyfikatów leaf X.509 v3 z SAN (moduł `pki`), Ed25519 (ADR-0005),
zapisu systemowego `cacerts.bks` na Androidzie 2.3 (tryb root, prompt §6.1).

Zmierzone w spike'u Fazy 0:

- Android 2.3 ma w boot classpath **BouncyCastle 1.45** (`/system/framework/bouncycastle.jar`).
  Dołączenie BC pod oryginalnymi nazwami pakietów: dexopt zgłasza „has an earlier definition;
  blocking out” (132× na emulatorze, 456× na LT18i), a w runtime `NoSuchMethodError`
  (`Arrays.concatenate`, `Arrays.validateSegment`). **Relokacja jest obowiązkowa.**
- Systemowy `/system/etc/security/cacerts.bks` na LT18i: nagłówek `00000001` = **BKS wersja 1**,
  133 wpisy. Platforma czyta BKS-V1, a plik BKS v2 odrzuca: `Wrong version of key store.`
- BC 1.87 domyślnie **blokuje** BKS-V1 (`IllegalStateException: BKS-V1 not enabled`) —
  wymagana właściwość `org.bouncycastle.bks.enable_v1=true` (po relokacji: `ple.bc.bks.enable_v1`).
- Round-trip na LT18i: odczyt `cacerts.bks` → dodanie CA → zapis BKS-V1 → odczyt platformą:
  133 → 134 wpisy ✅.
- Generowanie CA + leaf na LT18i: 2× RSA-2048 keygen 3324 ms + budowa certyfikatów 1174 ms.
  Leaf poprawnie weryfikowany przez platformę (SAN, EKU serverAuth, PKIX, `checkServerTrusted`).
- Liczba metod po R8 (BC 1.87):

| Zakres | Metody | DEX |
|---|---|---|
| tylko Ed25519 (`rfc8032`) | 192 | 48 KB |
| Ed25519 + X.509v3 z SAN + BKS-V1 (SPI bezpośrednio) | **~3 930** | 825 KB |
| j.w. + rejestracja providera JCA (refleksja) | 13 254 | — |

## Decyzja

1. **BouncyCastle 1.87** (`bcprov-jdk15to18`, `bcutil-jdk15to18`, `bcpkix-jdk15to18`)
   **relokowany do `ple.bc.*`** (shadow/jarjar w osobnym module budującym JAR), licencja Bouncy Castle (MIT).
2. Tylko **lightweight API**: `rfc8032`, generatory certyfikatów `bcpkix` z podpisem
   RSA przez platformowe `SHA256withRSA` lub BC lightweight; `BcKeyStoreSpi.Version1` tworzony
   bezpośrednio. **Bez rejestracji providera JCA** (oszczędność ~9 tys. metod).
3. Zapis `cacerts.bks` wyłącznie jako **BKS-V1**, z ustawioną właściwością `ple.bc.bks.enable_v1=true`
   w procesie silnika; po zapisie — kontrolny odczyt **platformowym** `KeyStore.getInstance("BKS")`
   przed podmianą pliku (zgodnie z prompt §6.1).
4. Generowanie kluczy RSA-2048: zawsze w tle z postępem w UI; CA generowane raz na instalację.
5. **`notBefore` certyfikatów:** nie wcześniej niż data buildu P:Le — zegar urządzenia bywa
   cofnięty (LT18i: 1980-01-06). Ważność leaf ≤ ważność CA.

## Rozważane alternatywy

| Opcja | Zalety | Wady | Powód odrzucenia |
|---|---|---|---|
| BC bez relokacji | prostota | konflikt z boot BC 1.45 — udowodniony | nie działa |
| SpongyCastle | gotowa relokacja | porzucony (ostatnie wydanie 2017), stare BC | brak poprawek |
| Własny koder DER/X.509 + JCA | mniej metod | i tak potrzebny BKS-V1 i Ed25519; koszt + ryzyko błędów ASN.1 | ~3,9 tys. metod BC to akceptowalna cena |
| Systemowy BC 1.45 | 0 metod | okrojony, różny między wersjami, brak Ed25519 | prompt §2 zabrania |

## Konsekwencje

- Moduł budujący relokowany JAR BC (Faza 1) + reguły R8 wycinające nieużywane klasy.
- `subject_hash_old` (MD5 z DER subject, 4 najniższe bajty little-endian) — implementacja
  w Fazie 2, z testem porównawczym względem `openssl x509 -subject_hash_old` (niezweryfikowane w spike'u).
- Aktualizacja BC: sprawdzić, czy BKS-V1 nadal działa (BC sygnalizuje jego wycofywanie).

## Weryfikacja

Spike Fazy 0: `spike-libs/logs/clash-api10.txt`, `bc-api10.txt`, `lt18i-*.txt` (scratchpad sesji),
systemowy `cacerts.bks` z LT18i: `scratchpad/device-lt18i/cacerts.bks` (146 509 B, nagłówek v1).
