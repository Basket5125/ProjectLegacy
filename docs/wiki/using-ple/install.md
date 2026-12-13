# Install and set up PLE

## What you need

- A phone with Android 2.3 – 5.1. Newer Android may work, but is not supported.
- **Android 2.3:** root (SuperSU or similar). Android 2.3 has no VPN support.
- **Android 4.0 – 5.1:** root is optional. Without root, PLE uses VPN mode.

| | Root mode | VPN mode |
|---|---|---|
| Android | 2.3 – 5.1 | 4.0 – 5.1 |
| How it works | hosts file, traffic redirect, system certificate | a local VPN for the revived apps only |
| Root-only extras | yes (some tweaks have them) | no |
| Screen lock | not needed | Android requires one for user certificates |

## 1. Install the APK

1. On the phone, allow apps from outside the Play Store:
   - Android 2.3: **Settings → Applications → Unknown sources**.
   - Android 4.x – 5.x: **Settings → Security → Unknown sources**.
2. Download `PLE-x.y.z.apk` from [Releases](https://github.com/Basket5125/ProjectLegacy/releases/latest).
   Use the phone's browser, or copy the file from a computer.
3. Open the file and tap **Install**.

> The phone's old browser may fail on GitHub. Download on a computer, then copy the APK over USB.

## 2. Run the setup

Open PLE. The setup checks the phone and shows only the steps you need:

1. **Check this phone**: Android version and root.
2. **Grant root access** (root mode): tap the button, then **Grant** and **Remember** in SuperSU or Magisk.
3. **Allow the VPN** (VPN mode): Android shows a key icon while it runs. Another VPN app is disconnected.
4. **Install the certificate**: old apps must trust PLE. In VPN mode, Android asks you to set a screen lock.
5. **Ready.**

**Android 2.3 only:** restart the phone after the certificate step. Android 2.3 loads certificates only at boot.

## 3. Install your first tweak

1. Open the menu (☰) and tap **Browse**. The *PLE Official* repository is already there.
2. Tap **Refresh**, wait for the list.
3. Tap a tweak, then **Install**. PLE downloads it and checks its signature.
4. Go to **Tweaks** and turn the tweak on. A spinner shows while PLE applies it.
5. Open the old app.

Some tweaks need settings first, for example an account or a server. Tap the tweak to see them.

## Next

- [Everyday use](everyday.md)
- [Troubleshooting](troubleshooting.md)
