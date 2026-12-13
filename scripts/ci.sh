#!/usr/bin/env bash
# Local equivalent of the CI pipeline: build, lint, JVM tests, DEX budget, APK signature check.
# Usage: scripts/ci.sh            (needs JDK 17 discoverable by Gradle and ANDROID_HOME or local.properties)
set -euo pipefail
cd "$(dirname "$0")/.."

ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
export ANDROID_HOME
BUILD_TOOLS="$ANDROID_HOME/build-tools/36.0.0"

./gradlew --stacktrace build

echo "== DEX budget (ADR-0008)"
scripts/dexcount.sh app/build/outputs/apk/release/app-release.apk
scripts/dexcount.sh app/build/outputs/apk/debug/app-debug.apk --warn 60000 --fail 65536

echo "== APK signature (v1 required for API < 24)"
"$BUILD_TOOLS/apksigner" verify --min-sdk-version 9 -v app/build/outputs/apk/release/app-release.apk \
  | grep -q 'Verified using v1 scheme (JAR signing): true' \
  || { echo "error: release APK lacks a valid v1 signature" >&2; exit 1; }
echo "v1 signature OK"
