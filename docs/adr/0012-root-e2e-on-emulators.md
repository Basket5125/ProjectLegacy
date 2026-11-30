# ADR-0012: Root-mode E2E tests on emulators — test `su` and debug hooks

- **Status:** accepted
- **Date:** 2026-11-29
- **Phase:** 2

## Context

Phase 2 criterion: E2E on API 10, 16, 19, 22 in root mode. The emulators (`default` images) have `adb root`, but
the system `su` from AOSP admits only the `root` and `shell` uids ("su: uid N not allowed to su") — **the app
will not get root**. Physical devices: Galaxy S4 (4.4.2, rooted), Xperia Arc S (2.3.4, not rooted).
The manager UI is built only in Phase 3, and E2E must install and enable a tweak without tapping.

## Decision

1. **Test `su` for emulators** (`testing/su/su.c`): a minimal program (`setgid(0)`, `setuid(0)`,
   `execv("/system/bin/sh", ...)` passing `-c` arguments through), compiled statically for `x86`
   with the **Zig** cross-compiler (`zig cc -target x86-linux-musl -static`) — a small, single-file toolchain,
   no NDK download. `scripts/e2e.sh`, after `adb root && adb remount`, replaces `/system/xbin/su`
   (keeping a copy of the original) and sets `06755`. **Emulators only** — the script refuses if
   `ro.kernel.qemu != 1`.
2. **Test hooks only in the debug build:** `engine/src/debug/AndroidManifest.xml` declares
   `TestControlReceiver` (actions: `INSTALL_FILE`, `ENABLE`, `DISABLE`, `UNINSTALL`, `STATUS`), protected
   by the `android.permission.DUMP` permission (held by `adb shell`, not by ordinary apps). In the release build
   neither the class nor the manifest entry exists.
3. **Test key:** `testing/keys/e2e.pub` trusted only in the debug build (`engine/src/debug/assets`);
   `testing/keys/e2e.key` is in the repo **on purpose** (a test key, worthless outside E2E), the exception
   in `.gitignore` is documented.
4. Physical S4 (real su) — the same script with the `--device` flag, without replacing su.

## Alternatives considered

| Option | Reason for rejection |
|---|---|
| NDK r15c/r16b to build su | ~800 MB download for 20 lines of C; the NDK will come back anyway for a static iptables (separate ADR) |
| Google APIs images + SuperSU | installing SuperSU on 2.3–5.1 emulators is manual and brittle |
| E2E through UI Automator | UI only in Phase 3; UI Automator does not exist on API < 16 |
| Test hooks in release behind a flag | attack surface in production |

## Consequences

- The test su gives root to **every** app on the emulator — acceptable only on the disposable `ple*` AVDs.
- Zig becomes a developer tool (only for building the test su); the binary goes into the repo in
  `testing/su/bin/su-x86` with a SHA-256 sum and a script to reproduce it.

## Addendum (2026-11-30, implementation findings)

- **Daemon mode is required from Android 4.3:** zygote drops capabilities from the bounding set, so a setuid `su`
  executed by an app process cannot become effective root. The test `su` (v3) therefore works like SuperSU: `su --daemon`
  is started once from the root `adb` shell, listens on an abstract Unix socket, and app-side `su` invocations pass
  their stdio over it with `SCM_RIGHTS`. `scripts/e2e.sh` starts the daemon in the background and polls for readiness
  (on 2.3 `adbd` keeps the shell session open while any child lives).
- The test `su` runs `setenforce 0` only when `ro.kernel.qemu=1` (emulators with SELinux enforcing, API 19+).
- E2E durations after fixes (one emulator at a time, reused between runs): API 10 ≈ 106–141 s (includes the
  framework soft restart), API 16/19/22 ≈ 7–33 s. Running 4 emulators in parallel on the 16 GB development host
  caused heavy swapping and is not supported; AVDs use `hw.ramSize=768`, `hw.cpu.ncore=2`.
- Known flakiness: when `scripts/e2e-all.sh` runs the AVDs back to back, the test `su` daemon occasionally fails to
  start on one AVD; the same AVD passes when run alone. Test-infrastructure issue, not an engine issue — open.
