#!/usr/bin/env bash
# Runs scripts/e2e.sh on all four emulators IN PARALLEL (fixed ports), one log per AVD, then prints a summary:
#   API | AVD | result | duration | failing step
# Usage: scripts/e2e-all.sh [--stop]      (--stop: shut the emulators down afterwards; default keeps them for reuse)
# Exit code: 0 only if every AVD passed.
set -uo pipefail
cd "$(dirname "$0")/.."

STOP=""
[[ ${1:-} == "--stop" ]] && STOP="--stop"

AVDS=(ple10 ple16 ple19 ple22)   # ports below: same ones the single-AVD runs used
PORTS=(5564 5566 5568 5562)
LOG_DIR=${E2E_LOG_DIR:-build/e2e}
mkdir -p "$LOG_DIR"

# Build once, up front: the parallel runs must not race on Gradle.
./gradlew -q :app:assembleDebug :testapps:oldclient:assembleDebug :tools:ple-cli:installDist || exit 1
PLE_CLI=tools/ple-cli/build/install/ple/bin/ple
"$PLE_CLI" build tweaks/hello-legacy >/dev/null || exit 1
PLE=$LOG_DIR/hello-legacy-e2e.ple
"$PLE_CLI" pack tweaks/hello-legacy --key testing/keys/e2e.key --output "$PLE" >/dev/null || exit 1

pids=(); starts=()
for i in "${!AVDS[@]}"; do
  avd=${AVDS[$i]}
  starts[$i]=$SECONDS
  scripts/e2e.sh "$avd" --port "${PORTS[$i]}" --ple "$PLE" $STOP >"$LOG_DIR/$avd.log" 2>&1 &
  pids[$i]=$!
  sleep 2 # stagger emulator launches slightly
done

results=(); durations=()
for i in "${!AVDS[@]}"; do
  if wait "${pids[$i]}"; then results[$i]=PASS; else results[$i]=FAIL; fi
  durations[$i]=$((SECONDS - starts[$i]))
done

status=0
printf '\n%-5s %-6s %-6s %-9s %s\n' API AVD RESULT DURATION "FAILING STEP"
for i in "${!AVDS[@]}"; do
  avd=${AVDS[$i]}
  api=${avd#ple}
  step="-"
  if [[ ${results[$i]} == FAIL ]]; then
    status=1
    step=$(grep -E '^E2E FAILED' "$LOG_DIR/$avd.log" | tail -1 | cut -c1-90)
    [[ -n $step ]] || step="(no E2E FAILED line; see $LOG_DIR/$avd.log)"
  fi
  printf '%-5s %-6s %-6s %-9s %s\n' "$api" "$avd" "${results[$i]}" "${durations[$i]}s" "$step"
done
echo "logs: $LOG_DIR/<avd>.log"
exit $status
