# Everyday use

The menu (☰) has five screens.

| Screen | What you do there |
|---|---|
| **Tweaks** | turn tweaks on and off; tap one for details, settings and **Uninstall** |
| **Browse** | search, install and update tweaks; add or remove repositories |
| **System** | check root, certificate, redirect and TLS; **Repair**; **Clean up system** |
| **Logs** | see what each tweak did; **Export** or **Share log** for a bug report |
| **Settings** | trusted signing keys, developer mode, VPN preference, setup again |

## Turn a tweak on or off

Use the switch on **Tweaks**. When the last tweak goes off, PLE undoes all its system changes.

## Updates

- PLE checks repositories a few minutes after start, then every 12 hours.
- "N updates available" opens **Browse**. Tap **Update** or **Update all**.
- A new PLE version shows a notification. Tap it to download the APK, then install it over the old one.

## Repositories

A repository is a web address with a signed list of tweaks.

- **Add:** Browse → **Add repository** → paste the address → **Refresh**.
- **Remove:** **Remove repository** under its card. *PLE Official* can be removed too.
- The signature line shows **TRUSTED** only if you trust the repository's key.

## Install a tweak from a file

Copy the `.ple` file to the phone. Then either open it from a file manager, or tap **Install from file…** on
**Tweaks**. The installer lists the hosts the tweak intercepts and who signed it.

## Trusted keys and developer mode

PLE installs packages signed by a trusted key. *PLE Official*'s key is built in.

- To trust another author: **Settings → Trusted signing keys → Add key from .pub file…**.
- **Developer mode** allows unsigned packages and unknown keys. Turn it on only to test your own tweaks.

## Root-only features

Some tweaks have extras under **Features requiring root**, for example removing an app's "update required"
screen. Each one is a switch. Turning the tweak off undoes them.
