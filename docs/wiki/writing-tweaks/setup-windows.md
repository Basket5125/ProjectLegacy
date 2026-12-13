# Set up your computer: Windows

You will install five things: a JDK, the Android SDK, the `ple` tool, apktool and a text editor.
All commands go into **PowerShell** (Start → type "PowerShell" → Enter).

## 1. Java (JDK 17 or newer)

1. Download **Temurin 17 (LTS)**, Windows x64 `.msi`, from <https://adoptium.net>.
2. Run it. On the "Custom setup" page, turn on **Set JAVA_HOME** and **Add to PATH**.
3. Check in a **new** PowerShell window:

   ```powershell
   java -version
   ```

   You should see `17` or higher.

## 2. Android SDK

The easiest way is Android Studio. It installs the SDK for you.

1. Download and install Android Studio from <https://developer.android.com/studio>.
2. Start it once and finish the wizard ("Standard" setup).
3. Open **More Actions → SDK Manager**:
   - **SDK Platforms:** check **Android 14 (API 34)**.
   - **SDK Tools:** check **Android SDK Build-Tools** and **Android SDK Platform-Tools**.
   - Click **Apply**.
4. Tell `ple` where the SDK is:

   ```powershell
   setx ANDROID_HOME "$env:LOCALAPPDATA\Android\Sdk"
   $p = [Environment]::GetEnvironmentVariable("Path", "User")
   [Environment]::SetEnvironmentVariable("Path", "$p;$env:LOCALAPPDATA\Android\Sdk\platform-tools", "User")
   ```

5. Open a new PowerShell and check: `adb version`.

## 3. The `ple` tool

1. Download `ple-cli-x.y.z.zip` from [Releases](https://github.com/Basket5125/ProjectLegacy/releases/latest).
2. Right-click the zip → **Extract All…** → `C:\`. You should have `C:\ple\bin\ple.bat`.
3. Add it to PATH:

   ```powershell
   $p = [Environment]::GetEnvironmentVariable("Path", "User")
   [Environment]::SetEnvironmentVariable("Path", "$p;C:\ple\bin", "User")
   ```

4. New PowerShell: `ple` prints the list of commands.

## 4. apktool

apktool unpacks an APK so you can read its code and find its servers.

1. Download `apktool.bat` (right-click → Save link as) and the latest `apktool_x.y.z.jar` from
   <https://apktool.org/docs/install>.
2. Rename the jar to `apktool.jar`. Put both files in `C:\ple\bin`.
3. Check: `apktool --version`.

## 5. A text editor

Install **Visual Studio Code** from <https://code.visualstudio.com>. Add the "Extension Pack for Java" when it
asks. It underlines mistakes as you type.

## 6. The phone

1. **Settings → About phone**: tap **Build number** seven times. This shows **Developer options**.
2. **Settings → Developer options → USB debugging**: on.
3. Connect the USB cable. On the phone, allow the computer.
4. `adb devices` should list the phone as `device`.

Older phones may need the maker's USB driver (Samsung, Sony, …) from the maker's website.

**Next:** [Your first tweak](first-tweak.md).
