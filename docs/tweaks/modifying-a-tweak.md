# Modifying a tweak, building it and installing it

This guide changes an existing tweak (the example is `tweaks/youtube-gdata`), builds a new `.ple` package and
installs it on a phone. The same steps work for any tweak in `tweaks/` and for a new one made with `ple init`.
Tool reference: [../ple-cli.md](../ple-cli.md). Package format: [../format/ple-format-spec.md](../format/ple-format-spec.md).

## What you need

- JDK 17 or newer (`java -version`).
- Android SDK with build-tools (they contain `d8`). Android Studio installs it in `~/Library/Android/sdk` (macOS)
  or `~/Android/Sdk` (Linux).
- `adb` (in the SDK's `platform-tools`) and a phone with USB debugging on, or just a way to copy a file to the phone.
- PLE installed on the phone.

## 1. Install the `ple` tool (once)

From the repository root:

```sh
./gradlew :tools:ple-cli:installDist
export PATH="$PWD/tools/ple-cli/build/install/ple/bin:$PATH"
export ANDROID_HOME="$HOME/Library/Android/sdk"
```

Put the two `export` lines in `~/.zshrc` (or `~/.bashrc`) to keep them.

## 2. Create your signing key (once)

PLE checks who signed a package. Make your own key:

```sh
ple keygen ~/.ple/keys/my-key --comment "my tweaks"
```

This writes `my-key.key` (secret: do not share or commit it) and `my-key.pub` (public).

## 3. Change the code

A tweak project looks like this:

```
tweaks/youtube-gdata/
  manifest.json                 id, version, intercepted hosts, optional features
  src/main/java/net/ple/...     the tweak code (Java, runs on Android 2.3+)
  src/test/java/...             JVM tests
  assets/                       files the tweak reads at run time (optional)
```

- Edit the Java files. The code runs on the phone inside PLE, so use only Android API level 9 classes
  (no `java.nio.file`, no lambdas that need newer runtime classes; Java 8 syntax is fine).
- Raise `"version"` in `manifest.json` (for example `0.1.3` to `0.1.4`). PLE shows a same-version package as a
  reinstall; a higher version is shown as an update.
- To catch errors early, compile and run the tests on the computer:

```sh
./gradlew :tweaks:youtube-gdata:check
```

## 4. Build and pack

```sh
ple build tweaks/youtube-gdata
ple pack  tweaks/youtube-gdata --key ~/.ple/keys/my-key.key
```

The package is `tweaks/youtube-gdata/build/ple/<id>-<version>.ple`, for example
`net.ple.youtube-gdata-0.1.4.ple`. `ple inspect <file>.ple` shows what it contains and which hosts it intercepts.

## 5. Let the phone trust your key (once)

Without this, PLE refuses the package with "Signed by an unknown key".

1. Copy `my-key.pub` to the phone: `adb push ~/.ple/keys/my-key.pub /sdcard/Download/`.
2. In PLE open **Settings**, then **Trusted signing keys** and **Add key from .pub file…**.
3. Pick the file and give it a name.

Alternative: turn on **Settings > Developer mode**. It accepts unsigned packages and packages signed by unknown
keys. It is less safe: a tweak runs next to the key of the certificate the phone trusts, so only use it for your
own tweaks.

## 6. Install on the phone

Copy the package and open it with PLE:

```sh
adb push tweaks/youtube-gdata/build/ple/net.ple.youtube-gdata-0.1.4.ple /sdcard/Download/
adb shell am start -a android.intent.action.VIEW \
    -d file:///sdcard/Download/net.ple.youtube-gdata-0.1.4.ple \
    -t application/octet-stream -n net.ple.manager/.InstallActivity
```

Without `adb`: copy the `.ple` file to the phone any way you like and tap it in a file manager, or open PLE
and use **Install from file…**.

PLE shows the install screen: the intercepted hosts, what the tweak needs, and optional features (for example
features that need root). Tap **Install**. An installed version of the tweak is replaced.

## 7. Check that it works

- Close the old app completely (Settings > Apps > Force stop) and open it again.
- Watch the tweak's log in PLE (tweak details), or on the computer:

```sh
adb logcat -s PLe
```

Lines from your tweak are tagged with its id, for example `[net.ple.youtube-gdata]`.


## Common problems

| Message | Cause and fix |
|---|---|
| `ple build: Android SDK not found` | Set `ANDROID_HOME` or pass `--android-home <sdk>`. |
| `missing .../classes.dex — run: ple build` | Run `ple build` before `ple pack`. |
| "Signed by an unknown key" on the phone | Add your `.pub` key in PLE (step 5) or turn on developer mode. |
| The tweak crashes on the phone with `NoSuchMethodError` / `NoClassDefFoundError` | The code uses an API newer than the phone's Android. `ple build` does not check this yet; `./gradlew :tweaks:<name>:check` does for tweaks inside this repository. |
| "unknown-field" warning | A manifest field PLE does not know. It is only a warning; `--strict` turns it into an error. |
