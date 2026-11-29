# `:third-party:bouncycastle` — relokowany Bouncy Castle

Bouncy Castle 1.87 (`bcprov`, `bcutil`, `bcpkix` — wariant `jdk15to18`) przepakowany przez Shadow z
`org.bouncycastle.*` do `ple.bc.*` (ADR-0006). Android 2.3 ma w boot classpath BC 1.45 — nierelokowane klasy
zostałyby przesłonięte wersją systemową.

## Użycie

```kotlin
dependencies {
    implementation(project(":third-party:bouncycastle"))
}
```

Moduł publikuje wyłącznie relokowany JAR, bez zależności przechodnich. Test
`net.ple.format.sign.BouncyCastleRelocationTest` pilnuje, żeby `org.bouncycastle` nie trafił na classpath.

## Co jest wycinane z JAR-a

- podpisy oryginalnych JAR-ów (`META-INF/*.SF|*.DSA|*.RSA|*.EC`) — po relokacji są nieważne,
- `META-INF/versions/**`, `module-info.class` — bez znaczenia na Dalviku,
- `META-INF/services/**` — wpisy providera JCA wskazują nierelokowane klasy; P:Le nie rejestruje BC jako
  providera (ADR-0006, tylko lightweight API).

Licencja BC (MIT) jest dołączona jako `META-INF/LICENSE-bouncycastle.txt`.

## Używane pakiety (dla reguł R8 w `app`)

| Pakiet | Moduł P:Le | Po co |
|---|---|---|
| `ple.bc.math.ec.rfc8032` (+ `ple.bc.math.raw`, `ple.bc.crypto.digests.SHA512Digest`, `ple.bc.util`) | `format` | Ed25519 — podpisy paczek (ADR-0005) |
| `ple.bc.cert`, `ple.bc.asn1.x509`, `ple.bc.operator` (bcpkix) | `pki` (Faza 2) | CA i certyfikaty leaf z SAN |
| `ple.bc.jcajce.provider.keystore.bc.BcKeyStoreSpi$Version1` | `pki`/`root` (Faza 2) | zapis `cacerts.bks` w formacie BKS-V1 |

Wszystko jest wywoływane bezpośrednio (bez refleksji i bez providera JCA), więc R8 sam wycina resztę.
BKS-V1 wymaga właściwości systemowej **`ple.bc.bks.enable_v1=true`** (nazwa po relokacji — relokator przepisuje
też stałe tekstowe).

## Aktualizacja

Zmień `bouncycastle` w `gradle/libs.versions.toml`, uruchom `./gradlew :format:check` (wektory RFC 8032 +
test relokacji) i zaktualizuj `docs/dependencies.md`. BC sygnalizuje wycofywanie BKS-V1 — sprawdź, czy
`BcKeyStoreSpi$Version1` nadal istnieje.
