# Architecture Decision Records

Każda istotna decyzja architektoniczna ma swój ADR (szablon: [0000-szablon.md](0000-szablon.md)).
Decyzji przyjętej nie edytujemy merytorycznie — zastępujemy ją nowym ADR-em i zmieniamy status.

| Nr | Tytuł | Status |
|---|---|---|
| [0001](0001-zakres-wersji-androida.md) | Zakres wspieranych wersji Androida (API 9–22) | przyjęty |
| [0002](0002-toolchain.md) | Toolchain: AGP 9.5.3 / Gradle 9.6.0 / JDK 17 | przyjęty |
| [0003](0003-poziom-jezyka-java-i-kontrola-api.md) | Poziom języka Java i kontrola API w modułach czysto javowych | proponowany |
| [0004](0004-tls-upstream.md) | TLS upstream: OkHttp 3.12.13 + Conscrypt 2.5.3 + bundle Mozilla CA | przyjęty |
| [0005](0005-podpis-paczek.md) | Podpis paczek i indeksów: Ed25519 | przyjęty |
| [0006](0006-kryptografia-bouncycastle.md) | Kryptografia: relokowany BouncyCastle 1.87, BKS-V1 | przyjęty |
| [0007](0007-strumieniowy-parser-json.md) | Strumieniowy parser JSON | proponowany |
| [0008](0008-budzet-dex-i-linearalloc.md) | Budżet DEX i LinearAlloc | proponowany |
| [0009](0009-konflikty-przechwytywania.md) | Konflikty przechwytywania i `extends` | przyjęty |
| [0010](0010-zakres-wersji-androida-tweakow.md) | Zakres wersji Androida tweaka i wybór wersji paczki | przyjęty |
| [0011](0011-architektura-silnika.md) | Architektura silnika i podział na moduły | przyjęty |
| [0012](0012-testy-e2e-root-na-emulatorach.md) | E2E trybu root na emulatorach: testowe su, haki debug | przyjęty |
| [0013](0013-przekierowanie-bez-nat.md) | Przekierowanie bez NAT: forwarder z rootem | przyjęty |
