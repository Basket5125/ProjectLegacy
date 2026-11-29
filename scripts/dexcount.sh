#!/usr/bin/env bash
# Reports DEX method/field counts, DEX format version and APK size; enforces the budget from ADR-0008.
# Usage: scripts/dexcount.sh <path/to/app.apk> [--warn N] [--fail N]
# Exit codes: 0 ok, 1 usage/IO error, 2 budget exceeded or multidex detected.
set -euo pipefail

WARN_METHODS=40000
FAIL_METHODS=55000

usage() { echo "usage: $0 <apk> [--warn N] [--fail N]" >&2; exit 1; }

[[ $# -ge 1 ]] || usage
APK=$1; shift
while [[ $# -gt 0 ]]; do
  case $1 in
    --warn) WARN_METHODS=${2:?}; shift 2 ;;
    --fail) FAIL_METHODS=${2:?}; shift 2 ;;
    *) usage ;;
  esac
done
[[ -f $APK ]] || { echo "error: APK not found: $APK" >&2; exit 1; }

TMP=$(mktemp -d "${TMPDIR:-/tmp}/ple-dexcount.XXXXXX")
trap 'rm -rf "$TMP"' EXIT

unzip -q -o "$APK" 'classes*.dex' -d "$TMP" || { echo "error: no classes*.dex in $APK" >&2; exit 1; }

# Reads a little-endian uint32 from the DEX header. Offsets per the DEX format spec:
# 0x50 field_ids_size, 0x58 method_ids_size.
u32() { od -An -t u4 -j "$2" -N 4 "$1" | tr -d ' '; }

status=0
dex_count=0
for dex in "$TMP"/classes*.dex; do
  dex_count=$((dex_count + 1))
  name=$(basename "$dex")
  version=$(dd if="$dex" bs=1 skip=4 count=3 2>/dev/null)
  methods=$(u32 "$dex" 88)
  fields=$(u32 "$dex" 80)
  printf '%s: dex_version=%s methods=%d fields=%d\n' "$name" "$version" "$methods" "$fields"

  if [[ $version != "035" ]]; then
    echo "error: $name has DEX version $version; Dalvik on API 9-13 needs 035" >&2
    status=2
  fi
  if (( methods >= FAIL_METHODS )); then
    echo "error: $name methods=$methods >= fail threshold $FAIL_METHODS (ADR-0008)" >&2
    status=2
  elif (( methods >= WARN_METHODS )); then
    echo "warning: $name methods=$methods >= warn threshold $WARN_METHODS (ADR-0008)" >&2
  fi
done

if (( dex_count > 1 )); then
  echo "error: $dex_count DEX files found; multidex is not allowed (ADR-0008)" >&2
  status=2
fi

apk_bytes=$(wc -c < "$APK" | tr -d ' ')
printf 'apk_size_bytes=%d apk_size_kib=%d\n' "$apk_bytes" $((apk_bytes / 1024))
exit $status
