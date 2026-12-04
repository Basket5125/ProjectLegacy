#!/usr/bin/env bash
# Builds the signed test repositories for the Phase 4 E2E (dependency, update, cascade):
#   <outdir>/v1  demo-lib 1.0.0 + hello-repo 1.0.0
#   <outdir>/v2  v1 + hello-repo 1.1.0
# Each repository: index.json, index.json.sig, packages/*.ple — signed with testing/keys/e2e.key, which only
# debug builds of P:Le trust (ADR-0012). Serve one with e.g. `python3 -m http.server -d <outdir>/v1 8099`.
# Usage: scripts/build-test-repo.sh <outdir>
# Needs JDK 17 and ANDROID_HOME (d8) like `ple build`.
set -euo pipefail

OUT=${1:?usage: $0 <outdir>}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
KEY="$ROOT/testing/keys/e2e.key"
PUB="$ROOT/testing/keys/e2e.pub"
PLE="$ROOT/tools/ple-cli/build/install/ple/bin/ple"

(cd "$ROOT" && ./gradlew -q :tools:ple-cli:installDist)

WORK=$(mktemp -d "${TMPDIR:-/tmp}/ple-test-repo.XXXXXX")
trap 'rm -rf "$WORK"' EXIT

# pack <tweak-dir> <version> <outfile>: builds a copy with the version rewritten in manifest and sources.
pack() {
  local src=$1 version=$2 dest=$3
  local copy="$WORK/$(basename "$src")-$version"
  mkdir -p "$copy"
  (cd "$src" && tar cf - manifest.json src $( [ -d assets ] && echo assets )) | (cd "$copy" && tar xf -)
  sed -i.bak -E "s/\"version\": \"[0-9]+\.[0-9]+\.[0-9]+\"/\"version\": \"$version\"/" "$copy/manifest.json"
  find "$copy/src" -name '*.java' -exec sed -i.bak -E "s/VERSION = \"[0-9]+\.[0-9]+\.[0-9]+\"/VERSION = \"$version\"/" {} +
  find "$copy" -name '*.bak' -delete
  "$PLE" build "$copy" >/dev/null
  "$PLE" pack "$copy" --key "$KEY" --output "$dest" >/dev/null
}

rm -rf "$OUT/v1" "$OUT/v2"
mkdir -p "$OUT/v1/packages" "$OUT/v2/packages"
pack "$ROOT/tweaks/demo-lib" 1.0.0 "$OUT/v1/packages/net.ple.demo-lib-1.0.0.ple"
pack "$ROOT/tweaks/hello-repo" 1.0.0 "$OUT/v1/packages/net.ple.hello-repo-1.0.0.ple"
cp "$OUT/v1/packages/"*.ple "$OUT/v2/packages/"
pack "$ROOT/tweaks/hello-repo" 1.1.0 "$OUT/v2/packages/net.ple.hello-repo-1.1.0.ple"

for v in v1 v2; do
  "$PLE" repo index "$OUT/$v/packages" --key "$KEY" --trust "$PUB" --name "P:Le test repository ($v)" >/dev/null
  "$PLE" repo verify "$OUT/$v" --trust "$PUB" >/dev/null
  echo "$OUT/$v: $(ls "$OUT/$v/packages" | tr '\n' ' ')"
done
