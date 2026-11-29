# ADR-0006: Cryptography — relocated BouncyCastle 1.87 (lightweight API), BKS-V1

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 0 (implementation in Phases 1–2)

## Context

We need: generation of a CA and X.509 v3 leaf certificates with SAN (`pki` module), Ed25519 (ADR-0005),
writing the system `cacerts.bks` on Android 2.3 (root mode, prompt §6.1).

Measured in the Phase 0 spike:

- Android 2.3 has **BouncyCastle 1.45** on the boot classpath (`/system/framework/bouncycastle.jar`).
  Bundling BC under the original package names: dexopt reports "has an earlier definition;
  blocking out" (132× on the emulator, 456× on the LT18i), and at runtime `NoSuchMethodError`
  (`Arrays.concatenate`, `Arrays.validateSegment`). **Relocation is mandatory.**
- System `/system/etc/security/cacerts.bks` on the LT18i: header `00000001` = **BKS version 1**,
  133 entries. The platform reads BKS-V1 and rejects a BKS v2 file: `Wrong version of key store.`
- BC 1.87 **blocks** BKS-V1 by default (`IllegalStateException: BKS-V1 not enabled`) —
  the property `org.bouncycastle.bks.enable_v1=true` is required (after relocation: `ple.bc.bks.enable_v1`).
- Round trip on the LT18i: read `cacerts.bks` → add CA → write BKS-V1 → read with the platform:
  133 → 134 entries ✅.
- CA + leaf generation on the LT18i: 2× RSA-2048 keygen 3324 ms + certificate building 1174 ms.
  The leaf is correctly verified by the platform (SAN, EKU serverAuth, PKIX, `checkServerTrusted`).
- Method count after R8 (BC 1.87):

| Scope | Methods | DEX |
|---|---|---|
| Ed25519 only (`rfc8032`) | 192 | 48 KB |
| Ed25519 + X.509v3 with SAN + BKS-V1 (SPI directly) | **~3,930** | 825 KB |
| same + JCA provider registration (reflection) | 13,254 | — |

## Decision

1. **BouncyCastle 1.87** (`bcprov-jdk15to18`, `bcutil-jdk15to18`, `bcpkix-jdk15to18`)
   **relocated to `ple.bc.*`** (shadow/jarjar in a separate module building the JAR), Bouncy Castle licence (MIT).
2. Only the **lightweight API**: `rfc8032`, `bcpkix` certificate generators with signing
   via the platform `SHA256withRSA` or BC lightweight; `BcKeyStoreSpi.Version1` instantiated
   directly. **No JCA provider registration** (saves ~9k methods).
3. `cacerts.bks` is written only as **BKS-V1**, with the property `ple.bc.bks.enable_v1=true` set
   in the engine process; after writing — a control read with the **platform** `KeyStore.getInstance("BKS")`
   before replacing the file (as per prompt §6.1).
4. RSA-2048 key generation: always in the background with progress in the UI; the CA is generated once per install.
5. **Certificate `notBefore`:** not earlier than the P:Le build date — the device clock
   is sometimes set back (LT18i: 1980-01-06). Leaf validity ≤ CA validity.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| BC without relocation | simplicity | conflict with boot BC 1.45 — proven | does not work |
| SpongyCastle | ready-made relocation | abandoned (last release 2017), old BC | no fixes |
| Own DER/X.509 encoder + JCA | fewer methods | BKS-V1 and Ed25519 are needed anyway; cost + risk of ASN.1 bugs | ~3.9k BC methods is an acceptable price |
| System BC 1.45 | 0 methods | stripped down, differs between versions, no Ed25519 | forbidden by prompt §2 |

## Consequences

- A module building the relocated BC JAR (Phase 1) + R8 rules stripping unused classes.
- `subject_hash_old` (MD5 of the DER subject, lowest 4 bytes little-endian) — implementation
  in Phase 2, with a comparison test against `openssl x509 -subject_hash_old` (not verified in the spike).
- BC upgrade: check that BKS-V1 still works (BC signals its deprecation).

## Verification

Phase 0 spike: `spike-libs/logs/clash-api10.txt`, `bc-api10.txt`, `lt18i-*.txt` (session scratchpad),
system `cacerts.bks` from the LT18i: `scratchpad/device-lt18i/cacerts.bks` (146,509 B, v1 header).
