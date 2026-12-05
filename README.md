# PROJECT:Legacy (P:Le)

A network tweak manager for Android 2.3–5.1. A tweak brings an **original, unmodified** old app back to life
after its servers have shut down: P:Le intercepts the app's traffic, and the tweak's handler translates each
request into calls to today's API and answers in the format the old app expects.

P:Le **never modifies or redistributes** app APKs. Tweaks contain only traffic-translation logic.

> Status: **Phase 4 — repositories and updates** complete (install with dependencies, update, cascade uninstall verified on the S4). Phase 3 — manager UI complete. Phase 2 (interception engine) verified end-to-end on emulators
> (Android 2.3, 4.1, 4.4, 5.1) and a rooted Galaxy S4; Phase 3 verified by hand on the S4 (open a `.ple`, install,
> enable, old app answered, disable, uninstall — system restored). Next: Phase 5 (VPN mode without root).

## Supported systems

| | |
|---|---|
| Minimum | Android 2.3 (API 9) |
| Target / officially supported maximum | Android 5.1 (API 22) |
| 6.0+ | may work, not guaranteed |

Rationale: [ADR-0001](docs/adr/0001-supported-android-versions.md).

## Modules

| Module | Role |
|---|---|
| `app` | manager (UI) |
| `engine` | Android side of the interception engine: service (`:engine` process), capabilities, tweak loading |
| `engine-core` | platform-independent engine parts: TLS/HTTP server, router, upstream client, DNS |
| `sdk` | public API for tweak authors |
| `format` | `.ple` package format: manifest, signatures, dependency resolver |
| `pki` | on-device CA and leaf certificates |
| `root` | `su` helper: hosts file, iptables, system CA store |
| `tools/ple-cli` | desktop tool for building and signing packages |
| `third-party/bouncycastle` | BouncyCastle 1.87 relocated to `ple.bc` (ADR-0006) |
| `tweaks/hello-legacy` | example tweak |
| `testapps/oldclient` | "old app" used by end-to-end tests |

Architecture decisions: [docs/adr/](docs/adr/README.md). Dependencies: [docs/dependencies.md](docs/dependencies.md).
Package format: [docs/format/ple-format-spec.md](docs/format/ple-format-spec.md). Author tool: [docs/ple-cli.md](docs/ple-cli.md).

## Risks for users — read before use

**1. P:Le installs its own certificate authority (CA) on the phone.**
That is how it can impersonate the old apps' servers. The side effect: anyone who obtained this CA's private
key could eavesdrop on the phone's encrypted connections. Therefore:
- the CA is generated **on your phone** and is unique — there is no key shared between users;
- the CA private key never leaves the phone and is never exported;
- **only** hosts declared by enabled tweaks are intercepted.

**2. A tweak is code that sees the intercepted apps' traffic.**
A malicious tweak could read what the old app sends (e.g. logins). Install tweaks only from repositories you
trust. Unsigned packages require developer mode and an explicit confirmation.

**3. Root mode changes system files.**
With root, P:Le edits `/system/etc/hosts`, iptables rules and the system CA store. It always makes a backup and
restores the original state when the last tweak is disabled. **Before uninstalling P:Le, use the "Clean up
system" button** — Android does not notify an app that it is being uninstalled, so otherwise the changes may stay.

**4. Old systems are vulnerable.**
Android 2.3–5.1 receives no security updates. P:Le uses modern TLS for its own connections to current servers,
but it does not patch the system. Do not use such a phone for banking.

**5. Remote mode.**
Some tweaks may route requests through their author's server. The manager always shows which tweak does this and
through which server.

P:Le sends no telemetry.

## Building

Requirements: JDK 17 (Gradle selects it itself, regardless of `JAVA_HOME`), Android SDK with
`platforms;android-34` and `build-tools;36.0.0`. Versions: [ADR-0002](docs/adr/0002-toolchain.md).

```sh
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # once: path to the SDK
./gradlew build                 # debug + release (R8), lint, JVM tests, animal-sniffer
scripts/ci.sh                   # same as CI + DEX budget + v1 signature check
scripts/emu-smoke.sh ple10 app/build/outputs/apk/debug/app-debug.apk   # emulator smoke test
scripts/e2e.sh ple10            # end-to-end interception test on an emulator (ADR-0012)
```

APKs: `app/build/outputs/apk/{debug,release}/`. Release builds are currently signed with the debug key.
