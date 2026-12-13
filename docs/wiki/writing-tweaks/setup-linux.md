# Set up your computer: Linux

Commands are for Debian and Ubuntu. On Fedora use `dnf`, on Arch `pacman`; package names are similar.

## 1. Java, adb and apktool

```sh
sudo apt update
sudo apt install openjdk-17-jdk adb apktool unzip
java -version        # 17 or higher
apktool --version
```

If your distribution's apktool is old (below 2.9), install the wrapper and jar from
<https://apktool.org/docs/install> into `~/ple/bin` instead.

## 2. Android SDK (command-line only, no Android Studio needed)

```sh
mkdir -p ~/Android/Sdk/cmdline-tools && cd ~/Android/Sdk/cmdline-tools
# Download "Command line tools only" for Linux from https://developer.android.com/studio, then:
unzip ~/Downloads/commandlinetools-linux-*_latest.zip && mv cmdline-tools latest
export ANDROID_HOME="$HOME/Android/Sdk"
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-34" "build-tools;34.0.0"
```

Keep the setting:

```sh
echo 'export ANDROID_HOME="$HOME/Android/Sdk"' >> ~/.bashrc
echo 'export PATH="$PATH:$HOME/ple/bin"' >> ~/.bashrc
source ~/.bashrc
```

## 3. The `ple` tool

1. Download `ple-cli-x.y.z.zip` from [Releases](https://github.com/Basket5125/ProjectLegacy/releases/latest).
2. Unpack it into your home folder. It creates the folder `ple`:

   ```sh
   cd ~ && unzip ~/Downloads/ple-cli-*.zip
   ple
   ```

   `ple` prints the list of commands.

## 4. A text editor

Any editor works. VS Code (<https://code.visualstudio.com>) with the "Extension Pack for Java" underlines
mistakes as you type.

## 5. The phone

1. **Settings → About phone**: tap **Build number** seven times.
2. **Settings → Developer options → USB debugging**: on.
3. Connect the cable and allow the computer on the phone.
4. `adb devices` should list the phone as `device`. If it says `no permissions`, install your distribution's
   `android-udev-rules` package, then unplug and plug the phone again.

**Next:** [Your first tweak](first-tweak.md).
