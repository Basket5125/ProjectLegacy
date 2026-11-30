#!/usr/bin/env bash
# Runs scripts/e2e.sh on ple10, ple16, ple19, ple22 ONE AFTER ANOTHER (one emulator at a time: 4 parallel emulators
# pushed a 16 GB host into heavy swapping), one log per AVD, then prints a summary:
#   API | AVD | result | duration | failing step
# Usage: scripts/e2e-all.sh [--keep]   (--keep: leave the last emulator running; others are always stopped)
# Exit code: 0 only if every AVD passed.
set -uo pipefail
cd "$(dirname "$0")/.."

KEEP_LAST=0
[[ ${1:-} == "--keep" ]] && KEEP_LAST=1

AVDS=(ple10 ple16 ple19 ple22)
PORTS=(5564 5566 5568 5562)
LOG_DIR=${E2E_LOG_DIR:-build/e2e}
mkdir -p "$LOG_DIR"

# Build once, up front.
./gradlew -q :app:assembleDebug :testapps:oldclient:assembleDebug :tools:ple-cli:installDist || exit 1
PLE_CLI=tools/ple-cli/build/install/ple/bin/ple
"$PLE_CLI" build tweaks/hello-legacy >/dev/null || exit 1
PLE=$LOG_DIR/hello-legacy-e2e.ple
"$PLE_CLI" pack tweaks/hello-legacy --key testing/keys/e2e.key --output "$PLE" >/dev/null || exit 1

results=(); durations=()
last=$((${#AVDS[@]} - 1))
for i in "${!AVDS[@]}"; do
  avd=${AVDS[$i]}
  stop="--stop"
  [[ $i == "$last" && $KEEP_LAST == 1 ]] && stop=""
  start=$SECONDS
  echo "--- $avd (port ${PORTS[$i]}) ..."
  if scripts/e2e.sh "$avd" --port "${PORTS[$i]}" --ple "$PLE" $stop >"$LOG_DIR/$avd.log" 2>&1; then
    results[$i]=PASS
  else
    results[$i]=FAIL
  fi
  durations[$i]=$((SECONDS - start))
  echo "    ${results[$i]} in ${durations[$i]}s"
done

status=0
printf '\n%-5s %-6s %-6s %-9s %s\n' API AVD RESULT DURATION "FAILING STEP"
for i in "${!AVDS[@]}"; do
  avd=${AVDS[$i]}
  step="-"
  if [[ ${results[$i]} == FAIL ]]; then
    status=1
    step=$(grep -E '^E2E FAILED' "$LOG_DIR/$avd.log" | tail -1 | cut -c1-100)
    [[ -n $step ]] || step="(no E2E FAILED line; see $LOG_DIR/$avd.log)"
  fi
  printf '%-5s %-6s %-6s %-9s %s\n' "${avd#ple}" "$avd" "${results[$i]}" "${durations[$i]}s" "$step"
done
echo "logs: $LOG_DIR/<avd>.log"
exit $status
