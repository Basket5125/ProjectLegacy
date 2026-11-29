# `:third-party:bouncycastle` — relocated Bouncy Castle

Bouncy Castle 1.87 (`bcprov`, `bcutil`, `bcpkix` — the `jdk15to18` variant) repackaged by Shadow from
`org.bouncycastle.*` to `ple.bc.*` (ADR-0006). Android 2.3 has BC 1.45 on the boot classpath — non-relocated classes
would be shadowed by the system version.

## Usage

```kotlin
dependencies {
    implementation(project(":third-party:bouncycastle"))
}
```

The module publishes only the relocated JAR, with no transitive dependencies. The test
`net.ple.format.sign.BouncyCastleRelocationTest` makes sure `org.bouncycastle` never reaches the classpath.

## What is stripped from the JAR

- signatures of the original JARs (`META-INF/*.SF|*.DSA|*.RSA|*.EC`) — invalid after relocation,
- `META-INF/versions/**`, `module-info.class` — irrelevant on Dalvik,
- `META-INF/services/**` — the JCA provider entries point to non-relocated classes; P:Le does not register BC as a
  provider (ADR-0006, lightweight API only).

The BC licence (MIT) is included as `META-INF/LICENSE-bouncycastle.txt`.

## Packages in use (for R8 rules in `app`)

| Package | P:Le module | Purpose |
|---|---|---|
| `ple.bc.math.ec.rfc8032` (+ `ple.bc.math.raw`, `ple.bc.crypto.digests.SHA512Digest`, `ple.bc.util`) | `format` | Ed25519 — package signatures (ADR-0005) |
| `ple.bc.cert`, `ple.bc.cert.bc`, `ple.bc.asn1.x500`, `ple.bc.asn1.x509`, `ple.bc.operator`, `ple.bc.operator.bc`, `ple.bc.crypto.util.PrivateKeyFactory` (bcpkix) | `pki` | CA and leaf certificates with SAN, SHA256withRSA signing |
| `ple.bc.crypto.macs.HMac`, `ple.bc.crypto.digests.SHA1Digest`, `ple.bc.crypto.generators.PKCS12ParametersGenerator` | `pki` (`BksV1Store`) | editing `cacerts.bks` (BKS-V1) **without** `BcKeyStoreSpi` — the latter creates a full JCA provider (~9k methods); `BcKeyStoreSpi$Version1` is used only in tests as a reference |

Everything is called directly (no reflection and no JCA provider), so R8 strips the rest by itself.
`BcKeyStoreSpi$Version1` (tests only) requires the system property **`ple.bc.bks.enable_v1=true`** (the name after
relocation — the relocator rewrites string constants too). `net.ple.pki.BksV1Store` does not need it.

## Updating

Change `bouncycastle` in `gradle/libs.versions.toml`, run `./gradlew :format:check` (RFC 8032 vectors +
relocation test) and update `docs/dependencies.md`. BC signals that BKS-V1 is being deprecated — check that
`BcKeyStoreSpi$Version1` still exists.
