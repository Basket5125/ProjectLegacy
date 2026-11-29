#!/usr/bin/env bash
# Boots an AVD headless (unless already running), installs the APK, starts the launcher activity
# and waits for the PLE_SMOKE_OK logcat marker written by MainActivity.
# Usage: scripts/emu-smoke.sh <avd-name> <apk> [port]
#   e.g. scripts/emu-smoke.sh ple10 app/build/outputs/apk/debug/app-debug.apk 5554
# Env: ANDROID_HOME (default ~/Library/Android/sdk), KEEP_EMULATOR=1 to leave it running,
#      BOOT_TIMEOUT (s, default 300), START_TIMEOUT (s, default 60).
set -euo pipefail

AVD=${1:?usage: $0 <avd> <apk> [port]}
APK=${2:?usage: $0 <avd> <apk> [port]}
PORT=${3:-5554}
SERIAL="emulator-$PORT"
PKG=net.ple.manager
ACTIVITY=net.ple.manager.MainActivity
ANDROID_HOME=${ANDROID_HOME:-$HOME/Library/Android/sdk}
BOOT_TIMEOUT=${BOOT_TIMEOUT:-300}
START_TIMEOUT=${START_TIMEOUT:-60}
ADB="adb -s $SERIAL"

[[ -f $APK ]] || { echo "error: APK not found: $APK" >&2; exit 1; }

started_here=0
if adb devices | grep -q "^$SERIAL[[:space:]]"; then
  # Never reuse an emulator running a different AVD on this port — that silently tests the wrong API.
  running=$($ADB emu avd name 2>/dev/null | head -1 | tr -d '\r')
  if [[ $running != "$AVD" ]]; then
    echo "error: $SERIAL is already running AVD '$running', expected '$AVD'; stop it or use another port" >&2
    exit 1
  fi
  echo "reusing running $AVD on $SERIAL"
else
  echo "booting $AVD on port $PORT"
  "$ANDROID_HOME/emulator/emulator" -avd "$AVD" -port "$PORT" \
    -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect \
    >"${TMPDIR:-/tmp}/ple-emu-$AVD.log" 2>&1 &
  started_here=1
fi

cleanup() {
  if [[ $started_here == 1 && ${KEEP_EMULATOR:-0} != 1 ]]; then
    $ADB emu kill >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

$ADB wait-for-device
# sys.boot_completed exists on 2.3+; dev.bootcomplete is a fallback for odd images.
deadline=$((SECONDS + BOOT_TIMEOUT))
until [[ $($ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 \
      || $($ADB shell getprop dev.bootcomplete 2>/dev/null | tr -d '\r') == 1 ]]; do
  (( SECONDS < deadline )) || { echo "error: $AVD did not boot within ${BOOT_TIMEOUT}s" >&2; exit 1; }
  sleep 3
done
sdk=$($ADB shell getprop ro.build.version.sdk | tr -d '\r')
echo "booted $AVD (API $sdk)"

$ADB install -r "$APK" | tr -d '\r' | grep -q Success \
  || { echo "error: install failed on $AVD" >&2; $ADB install -r "$APK" >&2 || true; exit 1; }

$ADB logcat -c
$ADB shell am start -n "$PKG/$ACTIVITY" >/dev/null

deadline=$((SECONDS + START_TIMEOUT))
while (( SECONDS < deadline )); do
  log=$($ADB logcat -d -v brief 2>/dev/null | tr -d '\r')
  if grep -q "FATAL EXCEPTION" <<<"$log"; then
    echo "error: crash on $AVD (API $sdk):" >&2
    grep -A 30 "FATAL EXCEPTION" <<<"$log" >&2
    exit 1
  fi
  if grep -q "PLE_SMOKE_OK" <<<"$log"; then
    grep "PLE_SMOKE_OK" <<<"$log"
    echo "smoke OK on $AVD (API $sdk)"
    exit 0
  fi
  sleep 2
done
echo "error: PLE_SMOKE_OK not seen within ${START_TIMEOUT}s on $AVD (API $sdk)" >&2
exit 1
