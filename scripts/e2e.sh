#!/usr/bin/env bash
# End-to-end test of root mode (prompt §11, ADR-0012):
#   install hello-legacy -> enable -> old client gets the answer over HTTPS -> disable -> system is clean.
#
# Usage:
#   scripts/e2e.sh <avd> [--port N] [--ple file.ple] [--stop]      emulator (ple10/ple16/ple19/ple22)
#     An emulator already running that AVD on the port is reused (no reboot); otherwise it is cold-booted.
#     Emulators keep running after the run (fast reruns); --stop shuts it down. scripts/e2e-all.sh runs all four.
#   scripts/e2e.sh --device <serial> [--ple file.ple]                real rooted device (no su swap)
#   scripts/e2e.sh <avd> --no-root                                    VPN mode (ADR-0014), API 14+ emulators
#     --no-root: no test su; the engine is switched to VPN mode (SET_PREFER_VPN), the VPN consent dialog is accepted
#     with input events (debug-only VpnConsentActivity), and the P:Le CA is placed in the USER store directly
#     (/data/misc/keychain/cacerts-added, via adb root) — a harness shortcut for the KeyChain screen a user would see.
#
# Needs: debug APKs built (./gradlew :app:assembleDebug :testapps:oldclient:assembleDebug), ANDROID_HOME, JDK 17.
# Without --ple the script builds and signs tweaks/hello-legacy with testing/keys/e2e.key (trusted in debug only).
#
# ---------------------------------------------------------------------------------------------------------------
# CONTRACT with the engine's debug-only test hooks (engine/src/debug, ADR-0012 §2). The engine must implement:
#
#   Receiver  net.ple.manager/net.ple.engine.test.TestControlReceiver   (permission android.permission.DUMP)
#   Actions   net.ple.engine.test.INSTALL_FILE   --es path <absolute .ple path, world-readable>
#             net.ple.engine.test.ENABLE         --es id <tweak id>
#             net.ple.engine.test.DISABLE        --es id <tweak id>
#             net.ple.engine.test.UNINSTALL      --es id <tweak id>
#             net.ple.engine.test.UPSTREAM_GET   --es url <https url>   (diagnostic: http/tls/cipher/provider)
#             net.ple.engine.test.STATUS
#   The receiver only accepts the request: setResultCode(1) + setResultData("accepted") (am prints result=1;
#   result=0 means no receiver handled it — default code of an unanswered broadcast). The outcome is logged
#   asynchronously, exactly one line per request, logcat tag PLE_TEST, priority I (ok) or E (error):
#       PLE_TEST result action=<ACTION> id=<id or -> status=<ok|error> message=<free text, single line>
#   STATUS additionally logs:  PLE_TEST status capability=<id> state=<AVAILABLE|NEEDS_SETUP|UNSUPPORTED|ACTIVE>
#                              PLE_TEST status tweak=<id> state=<enabled|disabled|error>
# ---------------------------------------------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")/.."

ANDROID_HOME=${ANDROID_HOME:-$HOME/Library/Android/sdk}
APP_PKG=net.ple.manager
RECEIVER=$APP_PKG/net.ple.engine.test.TestControlReceiver
CLIENT_PKG=net.ple.testapp.oldclient
TWEAK_ID=net.ple.hello-legacy
REMOTE_PLE=/data/local/tmp/ple-e2e.ple
APP_APK=app/build/outputs/apk/debug/app-debug.apk
CLIENT_APK=testapps/oldclient/build/outputs/apk/debug/oldclient-debug.apk
TEST_SU=testing/su/bin/su-x86
STEP_TIMEOUT=${STEP_TIMEOUT:-120}

AVD=""; SERIAL=""; PORT=5560; PLE=""; STOP=0; NOROOT=0
while [[ $# -gt 0 ]]; do
  case $1 in
    --device) SERIAL=${2:?}; shift 2 ;;
    --port) PORT=${2:?}; shift 2 ;;
    --ple) PLE=${2:?}; shift 2 ;;
    --keep) shift ;;   # default since the parallel runner; kept for compatibility
    --stop) STOP=1; shift ;;
    --no-root) NOROOT=1; shift ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    -*) echo "unknown option $1" >&2; exit 64 ;;
    *) AVD=$1; shift ;;
  esac
done
[[ -n $AVD || -n $SERIAL ]] || { echo "usage: $0 <avd> [--port N] | --device <serial>" >&2; exit 64; }

RUN_START=$SECONDS
CURRENT_STEP="setup"
step() { CURRENT_STEP=$*; echo; echo "=== $* (t+$((SECONDS - RUN_START))s)"; }
fail() { echo "E2E FAILED [$CURRENT_STEP] after $((SECONDS - RUN_START))s: $*" >&2; exit 1; }

if [[ -n $AVD ]]; then
  SERIAL=emulator-$PORT
fi
ADB="adb -s $SERIAL"
# Substring test that consumes ALL of stdin. Unlike `| grep -q`, it never exits early, so under pipefail the writer
# cannot die of SIGPIPE and turn a match into a failure (this made the su daemon poll flaky).
has() { local data; data=$(cat); [[ $data == *"$1"* ]]; }
# Runs a command with a time limit (macOS has no timeout(1)); returns 124 on timeout.
with_timeout() {
  local secs=$1; shift
  "$@" &
  local pid=$!
  # The watcher must not inherit our stdout: if it did, a pipe reader (`with_timeout ... | tr`) would wait for the
  # watcher's sleep to end, turning every call into a full timeout.
  ( sleep "$secs"; kill "$pid" 2>/dev/null ) </dev/null >/dev/null 2>&1 &
  local watcher=$!
  local rc=0
  wait "$pid" || rc=$?
  kill "$watcher" 2>/dev/null || true
  wait "$watcher" 2>/dev/null || true
  if (( rc == 143 )); then
    echo "TIMEOUT after ${secs}s: $*" >&2
    return 124
  fi
  return $rc
}
# Every remote shell command is bounded, so no step can hang the run.
SH_TIMEOUT=${SH_TIMEOUT:-120}
sh_() { with_timeout "$SH_TIMEOUT" $ADB shell "$@" </dev/null | tr -d '\r'; }

cleanup() {
  if [[ -n $AVD && $STOP == 1 ]]; then
    $ADB emu kill >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

# --- 1. device --------------------------------------------------------------------------------------------------
if [[ -n $AVD ]]; then
  step "boot $AVD on $SERIAL"
  if adb devices | has "$SERIAL"$'\t'; then
    running=$(with_timeout 20 $ADB emu avd name 2>/dev/null | head -1 | tr -d '\r')
    [[ $running == "$AVD" ]] || fail "$SERIAL runs AVD '$running', not '$AVD'; stop it or use another --port"
    echo "reusing running $AVD"
  else
    # -writable-system: on API 19+ images /system writes fail with EROFS without it, even after remount.
    "$ANDROID_HOME/emulator/emulator" -avd "$AVD" -port "$PORT" -writable-system -no-window -no-audio \
      -no-snapshot -no-boot-anim -gpu swiftshader_indirect >"${TMPDIR:-/tmp}/ple-e2e-$AVD.log" 2>&1 &
  fi
  $ADB wait-for-device
  deadline=$((SECONDS + 300))
  until [[ $(sh_ getprop sys.boot_completed) == 1 ]]; do
    (( SECONDS < deadline )) || fail "$AVD did not boot"
    sleep 3
  done
  [[ $(sh_ getprop ro.kernel.qemu) == 1 ]] || fail "$SERIAL is not an emulator; refusing to replace su"
fi
if [[ -n $AVD && $NOROOT == 1 ]]; then
  step "no-root mode: adb root for the harness only"
  if [[ $(sh_ id) != *"uid=0"* ]]; then
    $ADB root >/dev/null; sleep 3; $ADB wait-for-device
  fi
elif [[ -n $AVD ]]; then
  step "root + test su (emulator only)"
  if [[ $(sh_ id) != *"uid=0"* ]]; then
    $ADB root >/dev/null; sleep 3; $ADB wait-for-device
  fi
  if [[ $(sh_ /system/xbin/su -v) != "ple-test-su 3" ]]; then
    $ADB remount >/dev/null || fail "adb remount failed"
    $ADB push "$TEST_SU" /data/local/tmp/ple-test-su >/dev/null
    # Write next to it and rename: a running daemon keeps the old binary busy ("text busy" on overwrite).
    sh_ 'ls /system/xbin/su.ple-orig >/dev/null 2>&1 || cat /system/xbin/su > /system/xbin/su.ple-orig
         cat /data/local/tmp/ple-test-su > /system/xbin/su.ple-new && chown 0.0 /system/xbin/su.ple-new &&
         chmod 6755 /system/xbin/su.ple-new && mv /system/xbin/su.ple-new /system/xbin/su'
    [[ $(sh_ /system/xbin/su -v) == "ple-test-su 3" ]] || fail "test su not installed"
  fi
  # API 18+: zygote drops the capability bounding set of apps, so setuid alone cannot give them root; the test su
  # then talks to this daemon (started here as root by adbd), like SuperSU's daemonsu.
  # adbd on 2.3 never ends this shell session while the daemon lives (it waits for the session's process group),
  # so start it in the background on the host, poll for the daemon's log line, then drop the local adb client.
  # The first start right after `adb root`/remount sometimes produces no daemon (seen on API 16/19, cause not
  # found); a second attempt has always worked, so retry a few times.
  daemon_up=0
  for attempt in 1 2 3; do
    sh_ 'rm /data/local/tmp/ple-su-daemon.log' >/dev/null 2>&1 || true
    $ADB shell '/system/xbin/su --daemon </dev/null >/data/local/tmp/ple-su-daemon.log 2>&1' </dev/null >/dev/null 2>&1 &
    DAEMON_ADB=$!
    deadline=$((SECONDS + 10))
    while (( SECONDS < deadline )); do
      if sh_ cat /data/local/tmp/ple-su-daemon.log 2>/dev/null | has 'ple-test-su daemon'; then
        daemon_up=1
        break
      fi
      sleep 1
    done
    kill $DAEMON_ADB 2>/dev/null || true
    (( daemon_up == 1 )) && break
    echo "test su daemon: attempt $attempt did not start, retrying"
  done
  (( daemon_up == 1 )) || fail "test su daemon did not start"
  # ADR-0013: the test su keeps the app's untrusted_app SELinux context, which may not bind ports < 1024 or write
  # /system. Emulator only (checked above); real SuperSU/Magisk run su in a privileged context.
  sh_ 'setenforce 0 2>/dev/null; true'
else
  step "real device $SERIAL"
  [[ $(sh_ getprop ro.kernel.qemu) != 1 ]] || fail "use the <avd> form for emulators"
  sh_ 'su -c id' | has 'uid=0' || fail "su on $SERIAL did not give uid 0 (grant root to shell first)"
fi
SDK=$(sh_ getprop ro.build.version.sdk)
echo "API $SDK"

# --- 2. artifacts -----------------------------------------------------------------------------------------------
step "artifacts"
[[ -f $APP_APK ]] || fail "missing $APP_APK — run ./gradlew :app:assembleDebug"
[[ -f $CLIENT_APK ]] || fail "missing $CLIENT_APK — run ./gradlew :testapps:oldclient:assembleDebug"
if [[ -z $PLE ]]; then
  ./gradlew -q :tools:ple-cli:installDist
  PLE_CLI=tools/ple-cli/build/install/ple/bin/ple
  "$PLE_CLI" build tweaks/hello-legacy >/dev/null
  PLE=tweaks/hello-legacy/build/ple/e2e.ple
  "$PLE_CLI" pack tweaks/hello-legacy --key testing/keys/e2e.key --output "$PLE" >/dev/null
fi
[[ -f $PLE ]] || fail "missing package $PLE"
# Clean start: no engine state from an earlier run, and no P:Le leftovers in the system (they would poison the
# baseline used by the cleanup check below).
$ADB uninstall "$APP_PKG" >/dev/null 2>&1 || true
[[ $(sh_ cat /system/etc/hosts) != *"P:Le managed"* ]] || fail "dirty system: hosts already has a P:Le block"
[[ $(sh_ 'iptables -t nat -L -n 2>&1' || true) != *PLE_OUTPUT* ]] || fail "dirty system: iptables has PLE_OUTPUT"
listeners() { sh_ 'cat /proc/net/tcp /proc/net/tcp6 2>/dev/null' | awk '$4 == "0A" && ($2 ~ /:01BB$/ || $2 ~ /:0050$/)'; }
[[ -z $(listeners) ]] || fail "dirty system: something listens on 443/80 (forwarder from an earlier run?)"
$ADB install -r "$APP_APK" | has Success || fail "install $APP_APK"
$ADB install -r "$CLIENT_APK" | has Success || fail "install $CLIENT_APK"
$ADB push "$PLE" "$REMOTE_PLE" >/dev/null
sh_ "chmod 644 $REMOTE_PLE"
if [[ $NOROOT == 1 ]]; then
  SDK=$(sh_ getprop ro.build.version.sdk)
  (( SDK >= 14 )) || fail "--no-root needs API 14+"
fi

# Baseline for the cleanup check.
BASE_HOSTS=$(sh_ cat /system/etc/hosts)
BASE_CACERTS=$(sh_ ls /system/etc/security/cacerts 2>/dev/null || true)
bks_hash() {  # restore rewrites the file (new mtime), so compare content, not ls -l
  local f; f=$(mktemp "${TMPDIR:-/tmp}/ple-bks.XXXXXX")
  $ADB pull /system/etc/security/cacerts.bks "$f" >/dev/null 2>&1 && shasum -a 256 "$f" | cut -d' ' -f1 || echo none
  rm -f "$f"
}
BASE_BKS=$(bks_hash)

# --- 3. engine control ------------------------------------------------------------------------------------------
# Sends one action and waits for its PLE_TEST result line.
control() {
  local action=$1; shift
  with_timeout 30 $ADB logcat -c || true
  # logcat -c is not always effective (stale lines from a killed engine process survived it on API 22), so only a
  # result line that appears after the broadcast counts.
  local before
  before=$(with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | grep -c "PLE_TEST result action=$action" || true)
  local out
  out=$(sh_ am broadcast -n "$RECEIVER" -a "net.ple.engine.test.$action" "$@")
  [[ $out == *result=1* ]] || fail "engine test receiver did not accept $action (is the debug engine
installed and does it implement the contract in this script's header?) — am said: $out"
  local deadline=$((SECONDS + STEP_TIMEOUT)) line
  while (( SECONDS < deadline )); do
    local all
    all=$(with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | grep "PLE_TEST result action=$action" || true)
    line=$(echo "$all" | tail -1)
    if [[ -n $line && $(echo "$all" | grep -c .) -gt $before ]]; then
      echo "$line"
      [[ $line == *"status=ok"* ]] || fail "$action: $line"
      return 0
    fi
    sleep 2
  done
  fail "$action: no PLE_TEST result within ${STEP_TIMEOUT}s"
}

if [[ $NOROOT == 1 ]]; then
  step "VPN mode setup (consent + user CA)"
  control SET_PREFER_VPN --ez enabled true
  # Consent: try appops first (API 21+), else accept the system dialog with input events.
  sh_ appops set "$APP_PKG" ACTIVATE_VPN allow >/dev/null 2>&1 || true
  with_timeout 30 $ADB logcat -c || true
  # A fresh emulator shows the keyguard; the consent dialog would open behind it. MENU dismisses an insecure lock.
  sh_ input keyevent 82 >/dev/null 2>&1 || true
  sleep 1
  sh_ am start -n "$APP_PKG/net.ple.manager.VpnConsentActivity" >/dev/null
  sleep 3
  if ! with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | has 'vpn-consent already-granted'; then
    # 4.x dialog: optional "I trust this application" checkbox, then OK. uiautomator finds the widgets by text.
    for attempt in 1 2 3; do
      sh_ uiautomator dump /data/local/tmp/ple-ui.xml >/dev/null 2>&1 || true
      UI=$(sh_ cat /data/local/tmp/ple-ui.xml 2>/dev/null || true)
      tap_text() {  # taps the centre of the first node whose text matches $1
        local b
        b=$(echo "$UI" | tr '>' '\n' | grep -i "text=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' ')
        [[ -n $b ]] || return 1
        set -- $b
        sh_ input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )) >/dev/null
      }
      tap_text "I trust this application." || tap_text "I trust this application" || true
      sleep 1
      sh_ uiautomator dump /data/local/tmp/ple-ui.xml >/dev/null 2>&1 || true
      UI=$(sh_ cat /data/local/tmp/ple-ui.xml 2>/dev/null || true)
      tap_text "OK" || tap_text "Ok" || true
      sleep 2
      with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | has 'vpn-consent granted' && break
    done
  fi
  with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | grep -E 'vpn-consent (granted|already-granted)' >/dev/null \
    || fail "VPN consent not granted"
  # User CA: export the public CA, name it like Android does (subject_hash_old), place it in the user store.
  CA_LINE=$(control EXPORT_CA)
  CA_REMOTE=$(echo "$CA_LINE" | sed 's/.*message=//')
  CA_LOCAL=$(mktemp "${TMPDIR:-/tmp}/ple-ca.XXXXXX")
  $ADB pull "$CA_REMOTE" "$CA_LOCAL" >/dev/null || fail "cannot pull exported CA $CA_REMOTE"
  CA_HASH=$(openssl x509 -in "$CA_LOCAL" -noout -subject_hash_old) || fail "openssl subject_hash_old"
  openssl x509 -in "$CA_LOCAL" -outform DER -out "$CA_LOCAL.der"
  $ADB push "$CA_LOCAL.der" /data/local/tmp/ple-ca.der >/dev/null
  # Android 4.x keeps user CAs in /data/misc/keychain; 5.0+ (per-user stores) in /data/misc/user/<user>/.
  if (( SDK >= 21 )); then USER_CA_DIR=/data/misc/user/0/cacerts-added; else USER_CA_DIR=/data/misc/keychain/cacerts-added; fi
  USER_CA=$USER_CA_DIR/$CA_HASH.0
  sh_ "mkdir -p $USER_CA_DIR && chown system:system $USER_CA_DIR && chmod 755 $USER_CA_DIR; cat /data/local/tmp/ple-ca.der > $USER_CA && chown system:system $USER_CA && chmod 644 $USER_CA && rm /data/local/tmp/ple-ca.der"
  rm -f "$CA_LOCAL" "$CA_LOCAL.der"
  echo "user CA placed at $USER_CA"
fi

step "install + enable $TWEAK_ID"
control INSTALL_FILE --es path "$REMOTE_PLE"
control ENABLE --es id "$TWEAK_ID"
control STATUS
# Android 2.3 (API < 14) reads cacerts.bks once, in zygote: the engine reports restart=required after adding the CA.
# Soft-restart the framework (as a user would reboot), then let the engine restore its state.
if with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | has 'PLE_TEST status restart=required'; then
  step "framework soft restart (CA trust on API $SDK)"
  sh_ 'stop; sleep 2; start'
  deadline=$((SECONDS + 180))
  until sh_ pm path android 2>/dev/null | has package:; do
    (( SECONDS < deadline )) || fail "framework did not come back after soft restart"
    sleep 3
  done
  sleep 10 # let the package manager settle before broadcasting to the engine
  control STATUS
  with_timeout 30 $ADB logcat -d -s PLE_TEST:I | tr -d '\r' | has "PLE_TEST status tweak=$TWEAK_ID state=enabled" \
    || fail "engine did not restore $TWEAK_ID after the soft restart"
fi

# --- 4. the old app ---------------------------------------------------------------------------------------------
step "old client"
with_timeout 30 $ADB logcat -c || true
sh_ am force-stop "$CLIENT_PKG" >/dev/null 2>&1 || true   # no force-stop on API 10; the reinstall killed it
sh_ am start -n "$CLIENT_PKG/.OldClientActivity" >/dev/null
# Only lines of THIS client process count: stale lines from earlier runs can survive logcat -c.
CLIENT_PID=""
deadline=$((SECONDS + 30))
while [[ -z $CLIENT_PID ]] && (( SECONDS < deadline )); do
  CLIENT_PID=$(sh_ ps | awk -v p="$CLIENT_PKG" '$NF == p {print $2}' | tail -1)
  [[ -n $CLIENT_PID ]] || sleep 1
done
[[ -n $CLIENT_PID ]] || fail "old client process did not start"
deadline=$((SECONDS + 90)); LOG=""
while (( SECONDS < deadline )); do
  LOG=$(with_timeout 30 $ADB logcat -d -s PLE_E2E:I | tr -d '\r' | grep -E "\( *$CLIENT_PID\)" || true)
  [[ $LOG == *"PLE_E2E done"* ]] && break
  sleep 2
done
echo "$LOG" | grep 'PLE_E2E client=' || fail "old client produced no result"
for client in urlconnection apache; do
  echo "$LOG" | grep "client=$client status=200" | has 'Hello from P:Le' \
    || fail "$client did not get the hello-legacy answer"
done

# --- 5. disable and check the system is back to its original state ------------------------------------------------
step "disable + cleanup check"
control DISABLE --es id "$TWEAK_ID"
HOSTS_NOW=$(sh_ cat /system/etc/hosts)
[[ $HOSTS_NOW != *"P:Le managed"* ]] || fail "hosts still has the managed block"
[[ $HOSTS_NOW == "$BASE_HOSTS" ]] || fail "hosts differs from the original"
NAT=$(sh_ 'iptables -t nat -L -n 2>&1' || true)
[[ $NAT != *PLE_OUTPUT* ]] || fail "iptables still has PLE_OUTPUT"
# Root forwarder (ADR-0013) gone: nothing listens on port 443 (0x01BB) or 80 (0x0050) any more.
LISTEN443=$(listeners)
[[ -z $LISTEN443 ]] || fail "something still listens on 443/80 (forwarder left running?): $LISTEN443"
[[ $(sh_ ls /system/etc/security/cacerts 2>/dev/null || true) == "$BASE_CACERTS" ]] || fail "cacerts directory changed"
[[ $(bks_hash) == "$BASE_BKS" ]] || fail "cacerts.bks content changed"
if [[ $NOROOT == 1 ]]; then
  # The system removes the TUN interface asynchronously after the engine closes it.
  deadline=$((SECONDS + 15))
  while sh_ cat /proc/net/dev | has 'tun'; do
    (( SECONDS < deadline )) || fail "VPN interface still up 15 s after disable"
    sleep 1
  done
  sh_ "rm $USER_CA"   # harness cleanup of the user-store CA (a real user removes it in Settings)
fi

control UNINSTALL --es id "$TWEAK_ID"
sh_ "rm $REMOTE_PLE"
echo
echo "E2E PASSED on $SERIAL (API $SDK) in $((SECONDS - RUN_START))s"
