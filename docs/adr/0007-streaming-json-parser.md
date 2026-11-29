# ADR-0007: Streaming JSON parser

- **Status:** proposed
- **Date:** 2026-11-29
- **Phase:** 0 (implementation in Phase 1)

## Context

- JSON is everywhere: `manifest.json`, repositories' `index.json`, responses of new APIs
  translated by handlers, responses generated for old apps.
- Devices have 256–1024 MB RAM and slow CPUs; API responses (e.g. feeds) can be
  hundreds of kB — parsing into a tree (DOM) costs memory and GC on Dalvik.
- `android.util.JsonReader`/`JsonWriter` exist only from API 11. `org.json` exists from API 1, but
  builds a tree, behaves differently between Android versions and is not available on the JVM (tests, CLI).
- The same parser must work on the device, in JVM tests and in `ple-cli`.

## Decision

**We vendor the `com.google.gson.stream` package from Gson** (classes `JsonReader`,
`JsonWriter`, `JsonToken`, `JsonScope`, `MalformedJsonException`) repackaged to
`net.ple.sdk.json`, at a pinned version, keeping the Apache-2.0 licence (headers + NOTICE).

- `android.util.JsonReader` is a port of the same code, so the API is familiar to tweak authors.
- The `sdk` module exports it as public API for tweaks; `format` and the CLI use the same code.
- The restrictions of ADR-0003 apply to the code (animal-sniffer API 9).
- Helper: a small, optional tree model only for small documents (manifest),
  built on top of the reader — not for API responses.

## Alternatives considered

| Option | Pros | Cons | Reason for rejection |
|---|---|---|---|
| `android.util.JsonReader` + fallback | 0 methods on 4.x | missing on API 9–10 and on the JVM; two code paths | own parser needed anyway |
| `org.json` | built in | DOM, version differences, no streaming | memory, inconsistency |
| Full Gson | data binding | ~1–2k methods, reflection slow on Dalvik | too heavy for the need |
| Jackson core | fast | large, newer versions require newer Java/Android | size, compatibility |
| Write from scratch | full control | risk of bugs in edge cases | proven code exists under Apache-2.0 |

## Consequences

- We maintain a copy of the code: Gson updates are reviewed manually (mainly security fixes,
  e.g. nesting depth limits).
- We add our own limits: maximum nesting depth and maximum string length —
  protection against a malicious `index.json`/upstream response.
- Entry in `docs/dependencies.md` as vendored code (not a Maven artifact).

## Verification

- To do in Phase 1: choose and pin the Gson version, check animal-sniffer API 9,
  JVM tests (including malicious inputs), test on the API 10 emulator.
