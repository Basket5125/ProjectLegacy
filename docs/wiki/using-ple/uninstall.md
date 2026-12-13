# Safe uninstall

Android does not tell an app it is being uninstalled. In root mode, PLE cannot undo its system changes after
the app is gone. Follow these steps **in order**.

## Root mode

1. Open PLE → **System**.
2. Tap **Clean up system** and confirm. PLE turns off all tweaks and restores `/system/etc/hosts`, iptables and
   the certificate store.
3. Restart the phone.
4. Uninstall PLE: **Settings → Apps → PLE → Uninstall**.

Some tweaks change other apps' settings through root features. Clean up undoes them too, because it turns
every tweak off first.

## VPN mode

1. Open PLE → **System** → **Clean up system**. This turns off all tweaks and stops the VPN.
2. Remove the PLE certificate: **Settings → Security → Trusted credentials → User**, tap the PLE certificate,
   then **Remove**.
3. Uninstall PLE.

You may now remove the screen lock that Android required for the certificate.

## If PLE is already gone

**Best way:** install PLE again, open **System**, tap **Clean up system**, then uninstall.

PLE keeps its backups in its own data folder. Android deletes that folder with the app, so a manual clean-up
cannot restore the original files. If you must do it by hand (root shell: `adb shell`, then `su`):

- `/system/etc/hosts`: delete the block between `# >>> P:Le managed` and `# <<< P:Le managed`.
- Redirect rules (`PLE_OUTPUT`, `PLE_TLSFIX` chains) disappear after a restart.
- The certificate stays in the system store. It is harmless without PLE's key, which was deleted with the app.
