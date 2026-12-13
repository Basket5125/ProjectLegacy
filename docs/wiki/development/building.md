# Build PLE from source

## Requirements

- JDK 17. Gradle picks it itself, whatever `JAVA_HOME` says.
- Android SDK with `platforms;android-34` and `build-tools;36.0.0`. Versions: [ADR-0002](../../adr/0002-toolchain.md).

```sh
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # once: path to the SDK
./gradlew build                 # debug + release (R8), lint, JVM tests, animal-sniffer
scripts/ci.sh                   # same as CI + DEX budget + v1 signature check
./gradlew :tools:ple-cli:distZip   # the ple tool: tools/ple-cli/build/distributions/ple.zip
```

APKs: `app/build/outputs/apk/{debug,release}/`.

## Release signing

Release builds use the key named in `~/.ple/keys/release-signing.properties` (or the file in
`PLE_RELEASE_SIGNING`):

```properties
storeFile=/path/to/ple-release.jks
storePassword=…
keyAlias=ple
keyPassword=…
```

Without that file, release builds are signed with the debug key. The keystore and the properties file never go
into the repository.

## Emulator tests

```sh
scripts/emu-smoke.sh ple10 app/build/outputs/apk/debug/app-debug.apk   # smoke test
scripts/e2e.sh ple10            # end-to-end interception test (ADR-0012)
```

Debug builds also trust the test key in `testing/keys/`, so `ple install --key testing/keys/e2e.key` works
without touching the phone's settings.

## Modules

| Module | Role |
|---|---|
| `app` | manager UI |
| `engine` | Android side of the engine: service (`:engine` process), capabilities, tweak loading |
| `engine-core` | platform-independent parts: TLS/HTTP server, router, upstream client, DNS |
| `sdk` | public API for tweak authors |
| `format` | `.ple` format: manifest, signatures, dependency resolver |
| `pki` | on-device CA and leaf certificates |
| `root` | `su` helper: hosts file, iptables, system CA store |
| `tools/ple-cli` | desktop tool for building and signing packages |
| `third-party/bouncycastle` | BouncyCastle relocated to `ple.bc` (ADR-0006) |
| `tweaks/*` | tweak sources; `hello-legacy` is the minimal example |
| `testapps/oldclient` | the "old app" used by end-to-end tests |

Decisions and their reasons: [ADR index](../../adr/README.md).
