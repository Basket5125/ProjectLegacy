# `ple` — the tweak author's tool

A desktop tool for creating, building, packing, signing and checking `.ple` packages
(specification: [format/ple-format-spec.md](format/ple-format-spec.md)). Requires JDK 17+ and — for `ple build` —
an Android SDK with build-tools (d8).

## Installing from the repository

```sh
./gradlew :tools:ple-cli:installDist
export PATH="$PWD/tools/ple-cli/build/install/ple/bin:$PATH"
export ANDROID_HOME="$HOME/Library/Android/sdk"     # or --android-home with ple build
```

### Updates

`ple` ships with every PLE release as `ple-cli-<version>.zip`. Started in a terminal, it checks GitHub for a newer
release first ("Checking for updates..."); when there is one it asks `Download and install it now? [y/n]`, and on `y`
downloads the zip, checks it against the release's `SHA256SUMS.txt`, replaces its own `bin/` and `lib/` and runs your
command again with the new version. Scripts and pipes are never asked; `PLE_NO_UPDATE_CHECK=1` turns the check off.
On Windows it only prints the download link.

## From zero to a signed package

```sh
ple keygen ~/.ple/keys/my-key --comment "Jane Doe"          # once; .key has 0600 permissions — never commit it
ple init my-tweak --id net.example.my-tweak --host api.example.com
#   … edit my-tweak/manifest.json and src/main/java/… …
ple build my-tweak                                          # → my-tweak/build/ple/classes.dex
ple pack  my-tweak --key ~/.ple/keys/my-key.key             # → my-tweak/build/ple/<id>-<version>.ple
ple verify my-tweak/build/ple/*.ple --trust ~/.ple/keys/my-key.pub
ple inspect my-tweak/build/ple/*.ple
ple install my-tweak --key ~/.ple/keys/my-key.key           # build, pack and install on the USB device
```

## Commands

| Command | What it does |
|---|---|
| `ple init <dir> --id <id> [--name] [--host] [--author]` | project skeleton: `manifest.json`, entry-point class, `assets/` |
| `ple build <dir> [--android-home <sdk>] [--strict]` | manifest validation, `javac --release 8` against the SDK, `d8 --min-api <android.minSdk>` → `build/ple/classes.dex` (one DEX `035`) |
| `ple pack <dir> [--output <file>] [--key <key.key>] [--strict]` | deterministic package (same files → identical bytes), optionally signed; self-check at the end |
| `ple sign <file.ple> --key <key.key> [--output <file>]` | adds/replaces `SIGNATURE` (in place by default, atomically) |
| `ple verify <file.ple> [--trust <key.pub>]… [--allow-untrusted]` | full verification per spec §5.1; exit code 0 only for a trusted signature (or with `--allow-untrusted` — developer-mode semantics) |
| `ple inspect <file.ple> [--trust <key.pub>]…` | readable summary: intercepted hosts, capabilities, dependencies, settings, signature, files |
| `ple repo init <repo-dir> --name <name> --key <secret.key> [--description <text>]` | creates a managed repository: `packages/`, `ple-repo.json` (name, description and the absolute *path* of the signing key — never the key itself) and an empty signed index |
| `ple repo add <repo-dir> <tweak.ple>... [--key <secret.key>] [--trust <key.pub>]... [--force]` | verifies each package (with `--trust`: requires a trusted signature), copies it to `packages/<id>-<version>.ple`, copies its `icon.png` to `icons/` and re-signs the index; the same `id@version` with different bytes is refused unless `--force` |
| `ple repo remove <repo-dir> <id>[@<version>] [--key <secret.key>]` | deletes every version (or the given one) of a package and re-signs the index |
| `ple repo list <repo-dir>` | prints the repository name, description and packages (id, version, name, author, icon) from `index.json` |
| `ple repo index <packages-dir> --key <secret.key> [--name <name>] [--description <text>] [--url-prefix <prefix/>] [--trust <key.pub>]...` | verifies every `.ple` in the directory (with `--trust`: requires a trusted signature) and writes a signed `index.json` + `index.json.sig` (and `icons/`) into the directory's parent, the repository base (spec §7) |
| `ple repo verify <repo-dir\|base-url> --trust <key.pub>...` | checks the index signature, the index, and every package (size, SHA-256, full verification, index-mismatch); works on a local directory or over HTTP(S) |
| `ple install <file.ple\|dir> [--serial <serial>] [--key <key.key>] [--android-home <sdk>] [--ui]` | like `adb install`: builds and packs a project directory first, pushes the package over adb and installs it through the PLE manager without the on-device wizard. The same checks apply as on the device (signature policy, compatibility); a tweak that intercepts all TLS traffic is refused and must be confirmed on the device (`--ui` opens the installer). Only the adb shell and root may use this path (Android 4.1+; older devices get the installer) |
| `ple list [--serial <serial>]` | the tweaks installed on the device: name, id, version, state and the apps they change. Asks the PLE manager over adb (0.1.5+); with an older manager it reads the engine's state as root |
| `ple logs [tweak-id] [--level verbose\|debug\|info\|warn\|error] [--serial <serial>] [--dump] [--no-color]` | the PLE log live from `adb logcat`, one aligned, coloured line per entry (time, level, tweak, message). A tweak id, or part of one (`ple logs youtube`), shows only that tweak; `--level warn` shows warnings and errors only; `--dump` prints what is buffered and exits |
| `ple --version` | the version of `ple` |
| `ple keygen <path/name> [--comment <text>]` | Ed25519 key pair: `<name>.key` (0600) and `<name>.pub`; does not overwrite existing files |

`--strict` treats manifest warnings (e.g. `unknown-field`) as errors.

### Managing a repository

```sh
ple keygen ~/keys/myrepo
ple repo init site/repo --name "My tweaks" --description "Tweaks for old phones" --key ~/keys/myrepo.key
ple repo add site/repo build/net.example.foo-1.2.0.ple --trust ~/keys/myrepo.pub
ple repo list site/repo
ple repo remove site/repo net.example.foo@1.1.0
```

`add`/`remove` take the key from `--key` or from `ple-repo.json`. Publish the whole directory (`index.json`,
`index.json.sig`, `packages/`, `icons/`) at the repository URL; `ple-repo.json` holds only a local path and may be
left out. Package icons are listed in the index (`icon` + `iconSha256`, spec §7.1), so the app shows them in Browse
without downloading packages.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | success |
| 1 | verification failed (package errors or untrusted signature) |
| 64 | usage error (arguments) |
| 65 | invalid data (manifest, compilation error, damaged key) |
| 66 | missing input file (manifest, `classes.dex`, key, SDK) |
| 70 | internal error |
| 73 | cannot create the output (e.g. refused to overwrite) |
| 74 | input/output error |

## Limitations (Phase 1)

- `ple build` does not yet check the tweak code for API above `android.minSdk` (d8 does not do that);
  such errors show up only on the device. Planned: checking with an API signature, like animal-sniffer in the repo (ADR-0003).
- Test repositories for the Phase 4 E2E: `scripts/build-test-repo.sh <outdir>` builds `<outdir>/v1` (demo-lib 1.0.0,
  hello-repo 1.0.0) and `<outdir>/v2` (+ hello-repo 1.1.0), signed with the E2E key trusted only by debug builds.
