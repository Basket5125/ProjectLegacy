# TouchWiz Debloat

Makes Samsung phones with TouchWiz (Android 4.1 to 4.4, root) lighter. Every change is written down first and put back
when the tweak is turned off.

| Part | Where | What it does |
|---|---|---|
| Apps | `Apps`, `client/.../Phone` | Turns groups of system apps off in PackageManager, as the user can in Android's app list |
| Task monitor | `Apps.MONITOR` | Turns off one service of `com.sec.android.app.controlpanel` |
| Home button | `quickHome` | `double_tab_launch` = 0: TouchWiz no longer waits for a second press |
| Animations | `animations` | The three scales of the developer options |
| Alarms | `client/.../Install`, `Alarms` | Runs in the zygote (see `../zygote`): repeating alarms that wake the phone get a window of up to 5 minutes |

`Phone` is run as root with `app_process`. It changes all apps in one go, where `pm` needs about a second for each.

## What it gives

Measured on a Galaxy S4 (GT-I9505, Android 4.4.2), screen on, nothing open:

- The task monitor took 6.7 % of a core, without a pause. It takes none now.
- Home reacted 310 ms after the key was released, even with S Voice turned off. Now it takes 10 ms.

The kernel's settings stay as Samsung chose them: on this phone the I/O scheduler and the memory limits were fine.

## Never turned off

- apps opened in the last days (`dumpsys usagestats`), apps with a widget on a home screen, and the list in the settings
- an app that the user turned on again after the tweak had turned it off
- anything outside the lists in `Apps`. Add a package only when it is known what it does.

Alarms that ring once, and those that repeat after six hours or more, keep their exact time. Alarm clocks use both. The
system itself (user ids below 10000) also keeps exact times.

## Build

```sh
sh tools/build_assets.sh
ple build . && ple pack . --key ...
```
