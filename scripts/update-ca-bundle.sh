#!/usr/bin/env bash
# Downloads the Mozilla CA bundle published by curl.se, verifies its SHA-256 against the published checksum file,
# and installs it as the engine's upstream trust store (ADR-0004).
# Usage: scripts/update-ca-bundle.sh
set -euo pipefail
cd "$(dirname "$0")/.."

DEST=engine-core/src/main/resources/net/ple/engine/core/upstream/cacert.pem
URL=https://curl.se/ca/cacert.pem

WORK=$(mktemp -d "${TMPDIR:-/tmp}/ple-cabundle.XXXXXX")
trap 'rm -rf "$WORK"' EXIT

curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 -o "$WORK/cacert.pem" "$URL"
curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 -o "$WORK/cacert.pem.sha256" "$URL.sha256"

expected=$(awk '{print $1}' "$WORK/cacert.pem.sha256")
actual=$(shasum -a 256 "$WORK/cacert.pem" | awk '{print $1}')
if [[ ${#expected} -ne 64 || "$expected" != "$actual" ]]; then
  echo "error: checksum mismatch (expected '$expected', got '$actual')" >&2
  exit 1
fi

count=$(grep -c -- '-----BEGIN CERTIFICATE-----' "$WORK/cacert.pem")
if (( count < 100 )); then
  echo "error: only $count certificates in bundle; refusing" >&2
  exit 1
fi

mkdir -p "$(dirname "$DEST")"
cp "$WORK/cacert.pem" "$DEST"
echo "$actual  cacert.pem" > "$DEST.sha256"
echo "Installed $DEST: $count certificates, sha256 $actual"
grep -m1 'Certificate data from Mozilla as of' "$DEST" || true
