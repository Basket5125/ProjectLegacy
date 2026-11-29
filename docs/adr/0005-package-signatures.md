# ADR-0005: Signature algorithm for `.ple` packages and repository indexes — Ed25519

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 0 (implementation in Phase 1)

## Context

A `.ple` package contains code (`classes.dex`) executed in a process that holds the private key of a CA
trusted by the system. The signature over `CHECKSUMS` (and over repositories' `index.json`) is the main barrier
against a malicious tweak. Verification must work on Dalvik 2.3, in `ple-cli` (JDK) and in JVM tests.

Measured in the Phase 0 spike:

| | Ed25519 (BC `rfc8032`, relocated) | RSA-2048 / SHA-256 (platform JCA) |
|---|---|---|
| Availability on API 9 | pure Java, works | ✅ `SHA256withRSA` (provider BC 1.45) |
| RFC 8032 test vector TV1 on LT18i | ✅ pk, signature, verification, tamper detection | — |
| Verification on LT18i | ~12–13 ms (+ one-off 96–130 ms precompute) | fast |
| Key generation on LT18i | ~110 ms (incl. signing) | **2.7–5.1 s** |
| Signature / public key size | 64 B / 32 B | 256 B / ~294 B |
| DEX cost after R8 | **~192 methods** | 0 (platform) |

## Decision

- **Ed25519** (RFC 8032, pure Ed25519 — no prehash) for package `SIGNATURE` and for signing `index.json`.
- Implementation: classes `org.bouncycastle.math.ec.rfc8032` from BC 1.87, relocated to `ple.bc.*`
  (ADR-0006), shared by the device, `ple-cli` and tests.
- `SIGNATURE` format (details in the format specification, Phase 1): key identifier =
  first 8 bytes of SHA-256 of the public key (hex) + base64 signature over the bytes of `CHECKSUMS`.
- Trusted keys: built-in repository keys + keys added by the user (prompt §4.2).
- Tests: RFC 8032 vectors (section 7.1) run on the JVM in CI and on API 10 in E2E.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| RSA-2048/SHA-256 via JCA | 0 methods, available since API 1 | large signatures; keygen 3–5 s on LT18i; provider behaviour differs between versions | worse ergonomics, provider differences |
| ECDSA P-256 via JCA | small signatures | EC in 2.3 providers uncertain; risk of a bad nonce | uncertain availability |
| Separate Ed25519 library (e.g. ed25519-java) | small | yet another dependency; BC is in the project anyway | duplication |

## Consequences

- Verification is deterministic and identical on every device (does not depend on the system provider).
- Author's private key: only in `ple-cli` (`ple keygen`), never in the repo (`.gitignore`: `keys/`).
- No support for hardware key stores for authors — acceptable.

## Verification

Phase 0 spike: `spike-libs/logs/lt18i-*.txt`, `bc-api10.txt` (session scratchpad). The RFC 8032 TV1 test
passed on the API 10 emulator and on the LT18i.
