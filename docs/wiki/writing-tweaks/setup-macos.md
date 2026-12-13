# Set up your computer: macOS

You will install five things: a JDK, the Android SDK, the `ple` tool, apktool and a text editor.
Commands go into **Terminal** (Spotlight → "Terminal").

## 1. Homebrew

Homebrew installs developer tools with one command. Paste the install line from <https://brew.sh> into Terminal
and follow what it prints at the end ("Next steps").

## 2. Java and apktool

```sh
brew install --cask temurin@17
brew install apktool
java -version        # 17 or higher
apktool --version
```

## 3. Android SDK

1. Install Android Studio: `brew install --cask android-studio`, or download it from
   <https://developer.android.com/studio>.
2. Start it once and finish the wizard ("Standard" setup).
3. **More Actions → SDK Manager**:
   - **SDK Platforms:** check **Android 14 (API 34)**.
   - **SDK Tools:** check **Android SDK Build-Tools** and **Android SDK Platform-Tools**.
   - Click **Apply**.
4. Tell your shell where the SDK is:

   ```sh
   echo 'export ANDROID_HOME="$HOME/Library/Android/sdk"' >> ~/.zshrc
   echo 'export PATH="$PATH:$ANDROID_HOME/platform-tools:$HOME/ple/bin"' >> ~/.zshrc
   source ~/.zshrc
   adb version
   ```

## 4. The `ple` tool

1. Download `ple-cli-x.y.z.zip` from [Releases](https://github.com/Basket5125/ProjectLegacy/releases/latest).
2. Unpack it into your home folder. It creates the folder `ple`:

   ```sh
   cd ~ && unzip ~/Downloads/ple-cli-*.zip
   ple
   ```

   `ple` prints the list of commands. (The `PATH` line in step 3 already points to `~/ple/bin`.)

## 5. A text editor

`brew install --cask visual-studio-code`. Add the "Extension Pack for Java" when it asks.

## 6. The phone

1. **Settings → About phone**: tap **Build number** seven times.
2. **Settings → Developer options → USB debugging**: on.
3. Connect the cable and allow the computer on the phone.
4. `adb devices` should list the phone as `device`.

**Next:** [Your first tweak](first-tweak.md).
