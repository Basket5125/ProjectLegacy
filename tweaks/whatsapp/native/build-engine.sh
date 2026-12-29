#!/bin/sh
# Builds the WhatsApp engine (engine/, Go) for armv7 into assets/, with the CA bundle PLE already uses and the
# licences of every module linked into the binary, so `ple pack` ships them inside the tweak (ADR-0018).
# assets/ is not kept in git. Needs Go; no NDK. Usage: tweaks/whatsapp/native/build-engine.sh
set -e
cd "$(dirname "$0")/../engine"
export CGO_ENABLED=0 GOOS=linux GOARCH=arm GOARM=7
mkdir -p ../assets
go build -trimpath -ldflags='-s -w' -o ../assets/engine-armv7 .
cp ../../../engine-core/src/main/resources/net/ple/engine/core/upstream/cacert.pem ../assets/ca-bundle.crt

N=../assets/THIRD_PARTY_NOTICES.txt
{
  echo "PLE WhatsApp engine: licences"
  echo
  echo "The engine (assets/engine-armv7) is free software under the GNU General Public License, version 3."
  echo "Its source: https://github.com/Basket5125/ProjectLegacy/tree/main/tweaks/whatsapp/engine"
  echo "It links the Go modules below, each under its own licence. The source of a module at the version given"
  echo "is at https://proxy.golang.org/ (or https://pkg.go.dev/<module>@<version>). meowcaller is a modified"
  echo "copy, kept in the engine's source."
  printf '\n\n=== Go %s / LICENSE ===\n' "$(go env GOVERSION)"
  # The same text as Go's own LICENSE, which some Go packages (MacPorts) leave out.
  cat "$(go list -m -f '{{.Dir}}' golang.org/x/sys)/LICENSE"
  go list -deps -f '{{with .Module}}{{if not .Main}}{{.Path}} {{.Version}} {{.Dir}}{{end}}{{end}}' . | sort -u |
  while read -r path version dir; do
    found=
    for f in "$dir"/LICEN[SC]E* "$dir"/COPYING* "$dir"/NOTICE* "$dir"/PATENTS*; do
      [ -f "$f" ] || continue
      found=1
      printf '\n\n=== %s %s / %s ===\n' "$path" "$version" "$(basename "$f")"
      cat "$f"
    done
    [ -n "$found" ] || { echo "no licence file: $path" >&2; exit 1; }
  done
} > "$N"
ls -l ../assets
