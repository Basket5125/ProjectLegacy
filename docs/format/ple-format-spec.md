# `.ple` package format specification — format version 1

- **Status:** in force since Phase 1
- **Reference implementation:** module `format` (`net.ple.format`), tool `ple-cli`
- **Manifest schema:** [manifest.schema.json](manifest.schema.json) (a helper — this specification and the validator are binding)
- **Related ADRs:** 0005 (signature), 0006 (BC), 0007 (JSON), 0009 (interception conflicts), 0010 (Android version range)

The key words MUST, MUST NOT and SHOULD are to be interpreted as described in RFC 2119.

---

## 1. Container

A package is a ZIP archive with the `.ple` extension (MIME `application/vnd.ple.tweak`).

| Path | Required | Description |
|---|---|---|
| `manifest.json` | yes | manifest (section 2) |
| `classes.dex` | yes | tweak code, DEX `035`, compiled against `sdk` (d8 `--min-api 9`) |
| `assets/**` | no | any tweak files |
| `icon.png` | no | PNG icon shown in the tweak lists, 96×96 recommended, at most 64 KiB |
| `CHECKSUMS` | yes | SHA-256 sums (section 3) |
| `SIGNATURE` | no* | Ed25519 signature of `CHECKSUMS` (section 4) |

\* A package without `SIGNATURE` is "unsigned" — installable only in developer mode.

### 1.1. ZIP safety rules

A reader MUST reject the package when:

1. Two entries have the same name (after normalisation: exact UTF-8 byte comparison). *Rationale: the
   "Android master key" class of bugs — different parsers see different files.*
2. An entry name violates the path rule (1.2).
3. An entry is encrypted or uses a compression method other than STORED (0) or DEFLATED (8).
4. A file (not a directory) is outside the set `CHECKSUMS` ∪ {`CHECKSUMS`, `SIGNATURE`}.
5. A file listed in `CHECKSUMS` does not exist in the ZIP.
6. Limits (counted on the bytes **actually read**, not on header declarations):
   - number of entries ≤ 4096,
   - a single file after decompression ≤ 32 MiB,
   - total after decompression ≤ 64 MiB,
   - `manifest.json` ≤ 256 KiB, `CHECKSUMS` ≤ 512 KiB, `SIGNATURE` ≤ 4 KiB.

Directory entries (name ends with `/`, size 0) are ignored. The only source of truth about the contents is
the ZIP **central directory** (`java.util.zip.ZipFile`); the engine extracts the package with the same mechanism
it used to verify it.

### 1.2. Path rule

A file path in the package MUST:

- consist of segments separated by `/`, each segment matching `[A-Za-z0-9_][A-Za-z0-9._-]*`,
- not contain `.` or `..` segments, not start with `/`, not have empty segments,
- be ≤ 255 bytes long.

Path comparisons are case-sensitive. Two paths that differ only in letter case
are an **error** (FAT file systems on SD cards in old Android do not distinguish them).

---

## 2. `manifest.json`

UTF-8 encoding without BOM. A JSON document (RFC 8259) — an object. A duplicate key in an object = error.
Nesting depth ≤ 32.

### 2.1. Fields

| Field | Type | Required | Rules |
|---|---|---|---|
| `formatVersion` | int | yes | `1`. A value > 1 → error "package requires a newer PLE" |
| `id` | string | yes | identifier (2.2) |
| `name` | string | yes | 1–64 characters, no control characters |
| `version` | string | yes | SemVer 2.0.0 (2.3) |
| `author` | object | yes | `name` string 1–64 (required), `contact` string ≤ 256 (optional) |
| `description` | string | no | ≤ 4000 characters |
| `sdkVersion` | int | yes | ≥ 1; version of the `sdk` API the tweak was built against |
| `android` | object | no | `minSdk` int (default 9, ≥ 9), `maxSdk` int (absent = no upper bound), `minSdk ≤ maxSdk` — ADR-0010 |
| `targets` | array | no | list of target apps (2.5) |
| `intercept` | array | yes, ≥ 1 (may be empty when `requires` lists `intercept_all_tls`) | intercepted hosts (2.6) |
| `entryPoint` | string | yes | fully qualified name of a Java class implementing `net.ple.sdk.Tweak` |
| `depends` | array | no | dependencies (2.7) |
| `conflicts` | array | no | `{ "id": <id or virtual>, "version": <range, optional> }` |
| `provides` | array | no | list of virtual names `virtual:<name>` (2.8) |
| `requires` | array | no | required capabilities (2.9) |
| `optional` | array | no | optional capabilities (2.9) |
| `settings` | array | no | settings (2.10) |
| `remote` | object | no | remote mode (2.11) |

An unknown field (at any level) → **warning** `unknown-field` (not an error). `ple pack` prints
warnings; `ple pack --strict` treats them as errors.

### 2.2. Package identifier

```
id      = segment 1*("." segment)
segment = lower *(lower / digit) *("-" 1*(lower / digit))
```

At least two segments, ≤ 128 characters. Valid examples: `net.example.pinterest-legacy`, `net.ple.core-oauth`.
Invalid: `Pinterest`, `net..x`, `net.-x`, `net.x-`.

### 2.3. Versions — SemVer 2.0.0

`MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD]`, no leading zeros in numbers, ordering per SemVer 2.0.0 §11
(`+BUILD` metadata is ignored in comparison, but two packages with the same `id` and versions differing only in
`+BUILD` are **the same version**).

### 2.4. Version ranges

```
range       = comparators *( "||" comparators )      ; alternative
comparators = comparator *( SP comparator )          ; conjunction
comparator  = [op] version / "*" / "^" version / "~" version
op          = ">=" / "<=" / ">" / "<" / "="
```

- No operator = `=`.
- `^1.2.3` ≡ `>=1.2.3 <2.0.0`; `^0.2.3` ≡ `>=0.2.3 <0.3.0`; `^0.0.3` ≡ `>=0.0.3 <0.0.4`.
- `~1.2.3` ≡ `>=1.2.3 <1.3.0`.
- `*` ≡ any release version (no prerelease).
- **Prerelease:** a prerelease version satisfies a comparator set only if some comparator in **the same**
  set contains a prerelease with the same `MAJOR.MINOR.PATCH` (the npm rule). Example: `1.3.0-beta.2` satisfies
  `>=1.3.0-beta.1 <2.0.0`, but not `>=1.0.0 <2.0.0`.
- Empty string, unknown operator, invalid version → error with the character position.

### 2.5. `targets`

`{ "package": <Android package name>, "versionCodes": { "min": int, "max": int } }`

- `package`: segments `[a-zA-Z][a-zA-Z0-9_]*` separated by `.`, ≥ 2 segments.
- `versionCodes` optional; `min`, `max` optional, ≥ 0, `min ≤ max`.
- Informational (the UI shows whether the app is installed and whether the version matches) — does not block installation.

### 2.6. `intercept`

```json
{ "host": "api.pinterest.com", "schemes": ["https"], "ports": [443],
  "paths": ["/v3/"], "mode": "handle", "extends": "net.ple.core-pinterest" }
```

| Field | Default | Rules |
|---|---|---|
| `host` | — | ASCII DNS name, lower case (IDN as punycode `xn--`), labels of 1–63 characters `[a-z0-9-]` without `-` at the edges, ≥ 2 labels, ≤ 253 characters. A wildcard only as the first label `*.` (`*.pinimg.com` = any **one or more** labels before `pinimg.com`, not `pinimg.com` itself). An IP address → error. |
| `schemes` | `["https"]` | non-empty subset of `{"http","https"}`, no duplicates |
| `ports` | `[80]` for http, `[443]` for https (per `schemes`) | 1–65535, no duplicates |
| `paths` | `["/"]` | path prefixes; each starts with `/`; used **only** for conflict detection (ADR-0009) |
| `mode` | `"handle"` | `"handle"` (tweak handler) or `"passthrough"` (traffic forwarded to the real server) |
| `extends` | none | `id` of the package this entry extends (ADR-0009). The package MUST have it in `depends`. |
| `apps` | `[]` | Extra Android packages (or `@mediaserver`) whose connections to `host` are intercepted besides the `targets`. Used only when the engine scopes redirects per app (ADR-0019, root + iptables). |

A tweak may watch the passthrough traffic of a non-wildcard host it declares here with
`TweakContext.observePassthrough` (request headers, status and response headers only, read-only; ADR-0017).
`TweakContext.notifyUser(title, text, url)` shows a notification that opens an http(s) URL in the browser
(at most one per tweak every 10 minutes).

An entry with a wildcard requires a capability that supports wildcards (`vpn`) — in `hosts` mode it cannot be
realised (prompt §5.1). The manifest validator does **not** check this; the installability check does (5.2).

### 2.7. `depends`

`{ "id": <id or virtual:name>, "version": <range> }`

- `version` optional (absent = `*`). For `virtual:` the `version` field is **forbidden** (virtual names have no versions).
- A dependency on itself → error. A duplicate `id` in `depends` → error.

### 2.8. `provides`

A list of `virtual:<name>`, `name` = `[a-z0-9]+(-[a-z0-9]+)*`. A package may depend on a virtual name; it is
satisfied by any enabled package that provides it. A package may both `provides` and `conflicts` with the same
virtual name — then only one provider can be enabled (the "mutually exclusive implementations" pattern,
as in Debian); a package does not conflict with itself.

### 2.9. Capabilities

Known identifiers (formatVersion 1):

| Id | What it lets the engine do |
|---|---|
| `root` | run commands as root (through `su`) |
| `hosts` | point intercepted hosts at `127.80.x.y` in the system hosts file |
| `iptables_redirect` | redirect ports 443/80 of those addresses to the engine (ADR-0013) |
| `ca_trust` | install PLE's CA in the system trust store |
| `vpn` | VPN mode without root (ADR-0014) |
| `xposed` | Xposed bridge (not available yet) |
| `intercept_all_tls` | **system-wide TLS upgrade** (ADR-0016): every app's port-443 connection that no tweak handles is re-encrypted by the engine with TLS 1.2/1.3 and strict verification. Root mode only. Allowed only in packages signed by a trusted key; installing or enabling needs two explicit user confirmations and the request flag `allowAllTraffic`. A manifest that requires it may have an empty `intercept`. |

An unknown identifier in `requires` → **error**; in `optional` → warning. The same identifier in `requires`
and `optional` → error.

### 2.10. `settings`

Common fields: `key` (`[a-zA-Z][a-zA-Z0-9_]{0,63}`, unique), `type`, `label` (1–64, required),
`required` (bool, default `false`), `description` (≤ 500, optional).

| `type` | Additional fields | `default` |
|---|---|---|
| `string` | `maxLength` (1–4096, default 256) | string |
| `secret` | `maxLength` as above | **forbidden** |
| `bool` | — | bool |
| `int` | `min`, `max` (optional, `min ≤ max`) | int within range |
| `enum` | `values`: non-empty list of unique strings | one of `values` |

`secret` values never reach the logs or the recorder mode (prompt §4.1).

### 2.11. `remote`

`{ "allowed": bool, "defaultEndpoint": <https URL or null>, "pins": ["sha256/<base64>"...] }`

- `allowed` defaults to `false`.
- `defaultEndpoint` MUST have the `https` scheme. If it is set, `pins` MUST contain ≥ 1 SPKI fingerprint
  (SHA-256 of `SubjectPublicKeyInfo`, standard base64 with padding, 44 characters) — prompt §6.5.
- `defaultEndpoint` set with `allowed: false` → error.

### 2.12. Error report

Every validation problem has: `severity` (`ERROR`/`WARNING`), `path` (JSONPath, e.g. `$.intercept[1].host`),
`code` (a stable identifier, e.g. `invalid-host`, `missing-field`, `unknown-field`, `duplicate-key`), `message`
(a readable description, in English in the code; the UI translates by `code`). The validator collects **all**
problems, it does not stop at the first one.

### 2.13. Error codes

Codes are stable (constants in `net.ple.format.manifest.ManifestCodes`); once issued, a code never changes meaning.
Conformance vectors: `format/src/test/resources/manifests/{valid,invalid}/` — every `invalid/X.json` has
`X.expected` with sorted lines `SEVERITY code path`.

| Code | Level | When |
|---|---|---|
| `too-large` | ERROR | `manifest.json` > 256 KiB (checked before parsing) |
| `invalid-encoding` | ERROR | BOM or invalid UTF-8 |
| `invalid-json` | ERROR | JSON syntax error (strict mode), nesting > 32, string > 64 Ki characters, data after the document |
| `duplicate-key` | ERROR | repeated key in an object (the first occurrence counts) |
| `missing-field` | ERROR | a required field is missing (also `values` for `enum`) |
| `invalid-type` | ERROR | wrong JSON type (e.g. a number instead of a string, a fraction instead of an integer, `null`) |
| `unknown-field` | WARNING | unknown field at any level |
| `inapplicable-field` | WARNING | a setting field not applicable to the given `type` (e.g. `min` with `bool`) — ignored |
| `invalid-length` | ERROR | text length (in code points) outside the allowed range |
| `control-character` | ERROR | a C0/C1 control character (`\n`, `\r`, `\t` allowed in `description`) |
| `empty-list` | ERROR | empty list where ≥ 1 element is required (`intercept`, `schemes`, `ports`, `paths`, `values`) |
| `duplicate-value` | ERROR | a repeated value in a list or a repeated `id`/`key`/`package` |
| `out-of-range` | ERROR | number out of range (`formatVersion` < 1, `sdkVersion` < 1, `minSdk` < 9, port, `versionCodes`, `maxLength`, `min > max`) |
| `unsupported-format-version` | ERROR | `formatVersion` > 1 — further validation is skipped |
| `invalid-id` | ERROR | `id`, `extends`, `depends[].id`, `conflicts[].id` do not match the grammar in 2.2 |
| `invalid-version` | ERROR | `version` is not SemVer 2.0.0 |
| `invalid-range` | ERROR | invalid version range (2.4) |
| `invalid-sdk-range` | ERROR | `android.maxSdk` < `android.minSdk` |
| `invalid-entry-point` | ERROR | `entryPoint` is not a fully qualified Java class name (with a package, without keywords) |
| `invalid-package-name` | ERROR | `targets[].package` is not an Android package name |
| `invalid-host` | ERROR | host not compliant with 2.6 (upper case, a single label, bad wildcard, disallowed characters) |
| `ip-host` | ERROR | host is an IP address (v4 or v6) |
| `invalid-scheme` | ERROR | scheme other than `http`/`https` |
| `invalid-path` | ERROR | path prefix does not start with `/`, contains spaces, non-ASCII characters, `?` or `#` |
| `invalid-mode` | ERROR | `mode` other than `handle`/`passthrough` |
| `extends-without-depends` | ERROR | `extends` names a package that is not in `depends` (ADR-0009) |
| `extends-self` | ERROR | `extends` names the package's own `id` |
| `self-dependency` | ERROR | the package depends on itself |
| `self-conflict` | ERROR | the package conflicts with itself |
| `virtual-with-version` | ERROR | `version` on a virtual name (in `depends` or `conflicts`) |
| `invalid-virtual-name` | ERROR | virtual name not compliant with 2.8 |
| `unknown-capability` | ERROR / WARNING | unknown capability: an error in `requires`, a warning in `optional` (the entry stays — a newer engine may know it) |
| `capability-required-and-optional` | ERROR | the same capability in `requires` and `optional` |
| `invalid-setting-key` | ERROR | `key` does not match `[a-zA-Z][a-zA-Z0-9_]{0,63}` |
| `invalid-setting-type` | ERROR | unknown setting `type` |
| `secret-default` | ERROR | `default` on a `secret` |
| `invalid-default` | ERROR | `default` outside `values`, outside `[min, max]` or longer than `maxLength` |
| `invalid-endpoint` | ERROR | `defaultEndpoint` is not an `https://host...` URL (without credentials and fragment) |
| `endpoint-not-allowed` | ERROR | `defaultEndpoint` set with `allowed: false` |
| `missing-pins` | ERROR | `defaultEndpoint` without any pin |
| `invalid-pin` | ERROR | the pin is not of the form `sha256/` + 44 base64 characters encoding exactly 32 bytes |
| `invalid-feature-id` | ERROR | a `features[].id` does not match `[a-z0-9]+(-[a-z0-9]+)*` or is longer than 64 characters (§8); unknown capabilities in `features[].requires` are `unknown-capability` errors |

Installability codes (5.2, `net.ple.format.install.Installability`): `android-too-old`, `android-too-new`,
`sdk-too-new`, `capability-unsupported`, `wildcard-needs-vpn` — always ERROR.

---

## 3. `CHECKSUMS`

A canonical UTF-8 text file, compatible with the output of `sha256sum`:

```
<64 lowercase hex>␠␠<path>\n
```

- One line for every package file except `CHECKSUMS` and `SIGNATURE`; sorted ascending by the UTF-8 bytes of the path.
- Separator: exactly two spaces; line ending `\n` (also after the last line); no empty lines, no BOM.
- A file in non-canonical form (wrong order, upper-case hex, `\r`, duplicates) → package rejected.

## 4. `SIGNATURE`

```
ple-signature-v1
algorithm: ed25519
key-id: <16 lowercase hex>
signature: <standard base64, 88 characters>
```

- Lines in this order, terminated by `\n`, no additional lines.
- `key-id` = first 8 bytes of SHA-256 of the 32-byte Ed25519 public key, hex.
- Signed message: `"ple:checksums:v1"` ‖ `0x00` ‖ bytes of the `CHECKSUMS` file
  (domain separation — a package signature cannot be used as a repository index signature and vice versa;
  the index in Phase 4 will use the prefix `ple:index:v1`).
- Pure Ed25519 (RFC 8032 §5.1), no prehash and no context.

### 4.1. Key files (`ple keygen`)

- Public `<name>.pub` — one line: `ple-pubkey-v1 <base64 32 B> <comment>\n`.
- Private `<name>.key` — one line: `ple-secretkey-v1 <base64 32 B seed>\n`, permissions `0600`.
  `ple keygen` refuses to overwrite existing files.

## 5. Verification and installability

### 5.1. Package verification (order)

1. ZIP rules (1.1) and path rules (1.2).
2. Canonical `CHECKSUMS`; matching file set; SHA-256 of every file (computed in a streaming fashion with a limit).
3. Manifest: parsing and validation (section 2). Errors → rejection.
4. `classes.dex`: header `dex\n035\0` (other versions → error: Dalvik 2.3 will not load them).
5. Signature (if present): format, `key-id` known in the trusted-key store, Ed25519 validity.

Signature result: `TRUSTED(keyId, label)` / `UNKNOWN_KEY(keyId)` / `UNSIGNED` / `INVALID(reason)`.
`INVALID` always blocks installation (also in developer mode). `UNKNOWN_KEY` and `UNSIGNED` — only in developer
mode, with a warning.

### 5.2. Installability on the device

Checked on a verified manifest with information about the device (`DeviceProfile`: `sdkInt`, the engine's supported
`sdkVersion`, capability state). Reasons for refusal (all collected):

- `android-too-old` / `android-too-new` — `sdkInt` outside `[minSdk, maxSdk]` (ADR-0010),
- `sdk-too-new` — `sdkVersion` > the maximum supported by the engine ("update PLE"),
- `capability-unsupported` — a required capability is `UNSUPPORTED` (with a reason),
- `wildcard-needs-vpn` — an entry with a wildcard while the `vpn` capability is unavailable.

### 5.3. Package error codes

Codes reported by the package reader (`net.ple.format.pkg.PackageReader`), the `CHECKSUMS` parser, key files
and signature verification (`net.ple.format.sign`). `path` in the report is the file path in the package (empty for
problems of the whole archive). All have `severity = ERROR`.

| Code | Step in 5.1 | Meaning |
|---|---|---|
| `zip-malformed` | 1 | damaged archive: no EOCD record at the end of the file, data after EOCD, central directory does not end right before EOCD, overlapping headers, a directory with content, decompression error |
| `zip64-unsupported` | 1 | ZIP64 archive (ZIP64 locator, counters `0xFFFF` or sizes/offsets `0xFFFFFFFF`) |
| `zip-multi-disk` | 1 | multi-part archive |
| `too-many-entries` | 1 | more than 4096 entries |
| `duplicate-entry` | 1 | the same entry name more than once (checked with our own central-directory parser — regardless of what the platform's `ZipFile` does) |
| `local-header-mismatch` | 1 | the local header differs from the central one (name, method, flags; CRC and sizes when there is no data descriptor) |
| `unsupported-zip-flags` | 1 | general-purpose flags outside the allowed bits 1, 2, 3, 11 |
| `invalid-path` | 1 | the name violates path rule 1.2 (including non-ASCII bytes) |
| `case-collision` | 1 | two paths differing only in letter case |
| `encrypted-entry` | 1 | encrypted entry |
| `unsupported-compression` | 1 | compression method other than STORED/DEFLATED |
| `entry-too-large` | 1–2 | file over the limit (32 MiB; `manifest.json` 256 KiB, `CHECKSUMS` 512 KiB, `SIGNATURE` 4 KiB) — by declaration **or** by bytes actually read |
| `package-too-large` | 1–2 | total of decompressed files over 64 MiB |
| `entry-size-mismatch` | 2 | the number of bytes actually read differs from the size in the central directory |
| `missing-checksums` | 2 | no `CHECKSUMS` |
| `checksums-not-canonical` | 2 | `CHECKSUMS` is not in canonical form (section 3) |
| `unlisted-file` | 2 | a file in the archive that is not in `CHECKSUMS` |
| `missing-file` | 2 | a file from `CHECKSUMS` that is not in the archive |
| `missing-manifest` | 2 | `CHECKSUMS` does not list `manifest.json` |
| `missing-dex` | 2 | `CHECKSUMS` does not list `classes.dex` |
| `checksum-mismatch` | 2 | a file's SHA-256 differs from `CHECKSUMS` |
| `invalid-dex-header` | 4 | `classes.dex` does not start with `dex\n035\0` |
| `signature-malformed` | 5 | `SIGNATURE` does not match the format of section 4 → `INVALID` |
| `signature-unknown-algorithm` | 5 | algorithm other than `ed25519` → `INVALID` |
| `signature-invalid` | 5 | key known, the signature does not match → `INVALID` |
| `key-malformed` | — | a `.pub`/`.key` key file not compliant with 4.1 (`ple-cli`, key import in the manager) |

## 6. Dependency resolution

Described in ADR-0009/0010; implementation `net.ple.format.resolve`. Input: installed packages (with
enabled/disabled state), available packages (repositories + file), the device profile, a request (install/update/
enable/disable/uninstall, cascade option). Output: a **plan** (an ordered list of actions) or a **refusal** with a full
explanation (a chain of causes). The resolver is a pure function — it executes nothing.

Plan guarantees:

- Candidates are filtered by installability (5.2); among the matching ones the highest version is chosen.
- Dependencies are satisfied for every enabled package; no cycles in the dependency graph of enabled packages
  (cycle → refusal with the cycle path).
- No conflicts (`conflicts` checked in both directions, taking `provides` into account).
- No interception conflicts (ADR-0009).
- Action order: installation/enabling in topological order (dependencies first), disabling/uninstalling
  in reverse.
- Disabling/uninstalling a package that enabled packages depend on: without cascade → refusal listing **all**
  (also indirect) dependents; with cascade → the plan disables the dependents, and when all current providers of a
  dependency are being uninstalled — uninstalls them. A dependent whose dependency is satisfied by another enabled
  provider (e.g. the same virtual name) is left alone.
- Determinism: the same input state → the same plan (ties broken lexicographically by `id`).

### 6.1. Semantic details (reference implementation)

- A dependency without `version` accepts any version, **including prerelease**.
- An installed version satisfying a dependency is kept (no unrequested updates); a disabled one that satisfies it
  is enabled before the resolver reaches for a newer one from a repository. There are no automatic downgrades
  (only installation from a file).
- Virtual names: first an enabled provider (changes nothing), then an installed disabled one (enabling), then
  available ones — by highest version, ties by `id`. Choosing among > 1 candidate produces a warning.
- `conflicts`, cycles and interception conflicts apply only to **enabled** packages (a disabled package does not run).
- Packages that stay enabled and unchanged are not re-filtered or re-resolved: if a change breaks them,
  refusal (`has-dependents`/`breaks-dependent`) or — with cascade — they are disabled.
- `updateAll` is "best effort": a package that cannot be updated without breaking others stays
  (warning `update-held-back`). A single `update` in such a situation ends with a refusal stating the cause.
- The backtracking search has a step limit (default 10,000) → `resolution-too-complex`.

### 6.2. Resolver refusal and warning codes

| Code | Kind | Meaning |
|---|---|---|
| `unsatisfiable-dependency` | refusal | no version/provider satisfies the dependency or the request |
| `no-compatible-version` | refusal | versions exist, but the device filter rejected all of them (reasons in the chain) |
| `dependency-cycle` | refusal | dependency cycle in the target set of enabled packages |
| `conflict` | refusal | `conflicts` between enabled packages |
| `intercept-conflict` | refusal | overlapping interception without `extends` (ADR-0009) |
| `has-dependents` | refusal | disabling/uninstalling would break enabled packages (list; cascade helps) |
| `breaks-dependent` | refusal | a version change would break an enabled package |
| `not-installed` | refusal | operation on a package that is not installed |
| `not-found` | refusal | no repository or file offers the package |
| `filtered` | refusal | an explicitly requested version rejected by the device filter |
| `invalid-request` | refusal | contradictory operations on the same `id` |
| `resolution-too-complex` | refusal | step limit exceeded |
| `already-installed`, `already-enabled`, `already-disabled`, `up-to-date` | warning | nothing to do |
| `newer-version-incompatible` | warning | a newer version skipped by the filter (e.g. `minSdk`) |
| `update-held-back` | warning | `updateAll` could not update the package |
| `virtual-provider-chosen` | warning | one of several providers of a virtual name was chosen |
| `cascade-disabled`, `cascade-removed` | warning | package disabled/uninstalled by the cascade |

---

## 7. Repositories (Phase 4)

A repository is a base URL `B` (HTTPS; plain HTTP is accepted because the index is signed and every package is
pinned by SHA-256, but the UI warns). It serves:

| Path | Content |
|---|---|
| `B/index.json` | repository index (7.1), UTF-8 JSON |
| `B/index.json.sig` | detached signature of the exact `index.json` bytes (7.2) |
| any path named by an entry's `url` | the `.ple` files |

### 7.1. `index.json`

```json
{
  "formatVersion": 1,
  "name": "PLE demo repository",
  "description": "Optional one-paragraph description of the repository",
  "generated": "2026-12-04T12:00:00Z",
  "packages": [
    { "manifest": { ...the package's manifest.json object, verbatim... },
      "url": "packages/net.ple.hello-repo-1.0.0.ple",
      "size": 3190,
      "sha256": "<64 lowercase hex of the .ple file>",
      "icon": "icons/net.ple.hello-repo-1.0.0.png",
      "iconSha256": "<64 lowercase hex of the PNG>" }
  ]
}
```

- `description` (optional, ≤ 1024 characters) and the per-entry `icon` + `iconSha256` (optional, together) are
  display data: an invalid value is a WARNING and the value is ignored. `icon` follows the `url` rules; the PNG is
  the package's `icon.png` (≤ 64 KiB). Clients download it only up to 64 KiB and show it only if its SHA-256
  matches `iconSha256` (the signed index pins it like a package). Clients that predate these fields report them as
  `unknown-field` warnings and otherwise ignore them.

- `url` is relative to `B` or absolute (`https://` / `http://`). `size` ≤ 64 MiB.
- `manifest` MUST validate exactly like a package's `manifest.json` (section 2); it lets the resolver plan installs
  and updates without downloading packages (ADR-0010 selection by Android range).
- Several entries may share an `id` with different versions; `(id, version)` MUST be unique.
- After download the client MUST check `size` and `sha256`, then run full package verification (5.1); the
  package's own manifest MUST equal the index entry's manifest (same id, version, depends, conflicts, provides,
  intercept, android range), otherwise the package is rejected (`index-mismatch`).
- Limits: index ≤ 4 MiB, ≤ 10,000 entries.

### 7.2. `index.json.sig`

Same text format as `SIGNATURE` (4), with the signed message `"ple:index:v1"` ‖ `0x00` ‖ bytes of `index.json`
(domain separation from package signatures). The key MUST be in the client's trusted keys; an index signed by an
unknown key is refused (developer mode may override, with a warning).

### 7.3. Index issue codes

Issues use the same `severity`/`path`/`code`/`message` shape as manifests (2.12). Problems inside an embedded
manifest are reported with the manifest codes (2.13) at `$.packages[i].manifest.<field>`.

| Code | Severity | Meaning |
|---|---|---|
| `too-large` | ERROR | `index.json` exceeds 4 MiB |
| `invalid-encoding`, `invalid-json`, `duplicate-key` | ERROR | not strict UTF-8 JSON / duplicate member |
| `missing-field` / `invalid-type` | ERROR | required field absent / wrong JSON type |
| `unknown-field` | WARNING | field not defined in §7.1 |
| `unsupported-format-version` | ERROR | `formatVersion` ≠ 1 |
| `invalid-name` | ERROR | `name` empty, > 128 characters or with control characters |
| `invalid-date` | ERROR | `generated` is not `yyyy-MM-ddTHH:mm:ssZ` (UTC) |
| `too-many-packages` | ERROR | more than 10,000 entries |
| `invalid-url` | ERROR | not a relative path (no leading `/`, no `.`/`..`/empty segments, no `?`/`#`/`:`) or absolute `http(s)://host/...`; ≤ 2048 characters |
| `invalid-size` | ERROR | `size` not an integer in 1 … 64 MiB |
| `invalid-sha256` | ERROR | `sha256` not 64 lower-case hex characters |
| `duplicate-package` | ERROR | the same `(id, version)` appears twice |
| `index-mismatch` | ERROR | (client side, after download) the package's manifest differs from its index entry |

Implementation: `net.ple.format.repo` (`RepoIndex.parse/write/resolveUrl`, `RepoEntry.matchesPackage`,
`RepoSignature.sign/verify`).

---

## 8. Optional features (`features`)

```json
"features": [
  { "id": "bypass-update-check",
    "label": "Skip the 'new version available' screen",
    "description": "Sets YouTube's minimum app version in Google Play services so YouTube 4.4+ opens.",
    "requires": ["root"],
    "withoutNote": "Without root, YouTube 4.4 and newer shows 'A new version is available' and does not open. YouTube 2.x works normally." }
]
```

- `id`: `[a-z0-9]+(-[a-z0-9]+)*`, unique in the manifest. `label` 1–64 chars, `description` ≤ 500, `withoutNote` ≤ 500
  (plain-language text shown when the feature cannot run on this phone).
- `requires`: capability ids (2.9). Unlike top-level `requires`, a feature's requirements never block installation:
  if any is unavailable the feature is installed **disabled** and the install screen shows `withoutNote`.
- A feature that requires `root` may use `TweakContext.root(featureId)`; the install screen lists these features under
  "Features requiring root" so the user sees what the tweak will run as root (ADR-0015).
