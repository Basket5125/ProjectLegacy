# ADR-0011: Engine architecture and module split (Phase 2)

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 2

## Context

The engine (prompt §5–§7) combines Android-independent logic (TLS, HTTP, routing, DNS, PKI) with logic that
requires Android and root (service, su, hosts, iptables, CA store, DexClassLoader). JVM tests are fast and
deterministic; on-device tests are slow and brittle. We want to test as much as possible on the JVM.

## Decision

### Modules

| Module | Type | Contents |
|---|---|---|
| `engine-core` | java-library (animal-sniffer API 9) | ClientHello/SNI parser, TLS server on `SSLEngine` (blocking sockets, thread pool), HTTP/1.1 parser/serializer, route router, implementation of `net.ple.sdk.Request`, handler isolation (timeout, 502), upstream client (OkHttp 3.12.13 + injected `SSLSocketFactory`/`X509TrustManager`), own DNS resolver (configured network DNS over UDP) |
| `pki` | java-library (API 9) | device CA, leaf certificates, cache, `subject_hash_old`, PEM export / `cacerts` format, BKS-V1 writing |
| `root` | android-library | `su` session with a marker protocol, su detection, hosts file (managed block), iptables (`PLE_OUTPUT`), system CA store; text logic in classes without Android API (JVM tests) |
| `engine` | android-library | `EngineService` (`:engine` process, foreground), boot, IPC (`Messenger`), capabilities with reference counting and reconciliation, allocation of `127.80.x.y` addresses, tweak manager (verification + resolver from `format`, `DexClassLoader`), `TweakContext`, Conscrypt probe, secret store |
| `testapps/oldclient` | android-application (minSdk 9) | the "old app" for E2E: `HttpURLConnection` and Apache `HttpClient` |

Dependency direction: `engine` → `engine-core`, `pki`, `root`, `format`, `sdk`; `engine-core` → `sdk`, `format`;
`pki` → `third-party:bouncycastle`. `engine-core`, `pki` and `root` do **not** depend on each other — `engine`
connects them through small adapters (contracts in `net.ple.engine.core.spi`).

### Key technical decisions

1. **I/O model:** a blocking socket per connection + `SSLEngine` with our own wrap/unwrap loop (prompt §5.3)
   in a bounded pool (default 8 threads, queue 32, then rejection). NIO selector rejected: it has known bugs on
   Dalvik 2.3, and the scale (one old app at a time) does not need it.
2. **Host identification:** (1) SNI from a manually parsed ClientHello (peeking the bytes before `SSLEngine`),
   (2) local socket address → `127.80.x.y` map → host, (3) close the connection with a log entry.
3. **Certificates:** one RSA-2048 key for all leaves (generated once — on the LT18i keygen takes 3–5 s),
   a separate certificate per host with SAN; an `SSLContext` per host with our own `X509KeyManager` (no keystore
   types, which differ between Android and the JVM).
4. **TLS on the local side:** TLS 1.0–1.2, cipher suites available on 2.3 (`TLS_RSA_WITH_AES_128_CBC_SHA` etc.),
   **no ALPN** — HTTP/1.1 enforced. The connection never leaves the device (only `127.0.0.0/8`).
5. **Tweak isolation:** `DexClassLoader` with a filtering parent — only `java.*`, `javax.*`,
   `android.*`, `net.ple.sdk.*` are visible; engine internals, BC, OkHttp — not visible. Handler exception → 502 + log;
   handler timeout (default 30 s) → 504; N=5 failures in 60 s → the tweak is disabled automatically.
6. **Upstream not through the system resolver:** our own UDP resolver, using the active network's configured DNS
   servers (from `LinkProperties`, or legacy DNS properties on older Android), is injected into OkHttp as `Dns` —
   the system resolver returns `127.80.x.y` for intercepted hosts (a loop). No public resolver is hardcoded.
7. **Persistent state** (host map, capabilities, installed tweaks, settings) in private JSON files written
   atomically (write to a temp file + `rename`). No SQLite — simpler and sufficient.

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| Everything in the `engine` module (android-library) | tests would need Robolectric/emulator; slow and brittle |
| NIO (`Selector`) | NIO bugs on Dalvik 2.x, more complexity with no gain |
| Leaf with a separate key per host | 3–5 s keygen for every new host on a weak phone |
| Tweaks see the whole app classloader | a tweak could reach the CA key or engine internals |

## Consequences

- The `spi` contracts in `engine-core` are a stable seam; changing them requires updating the adapters in `engine`.
- `engine-core` depends on OkHttp 3.12.13 (jar, Java 7) — compatible with API 9 (verified in Phase 0).
