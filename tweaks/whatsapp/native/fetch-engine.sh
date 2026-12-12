#!/bin/sh
# Copies WhatsappLegacy's engine (engine-armv7), its CA bundle and its third-party notices into assets/, so
# `ple pack` ships them inside the tweak and WhatsappLegacy no longer has to be installed (ADR-0018).
# The files are not kept in git. Usage: tweaks/whatsapp/native/fetch-engine.sh path/to/WhatsappLegacy.apk
set -e
APK=${1:?usage: fetch-engine.sh WhatsappLegacy.apk}
cd "$(dirname "$0")/.."
mkdir -p assets
for f in engine-armv7 ca-bundle.crt THIRD_PARTY_NOTICES.txt; do
  unzip -p "$APK" "assets/$f" > "assets/$f.part"
  mv "assets/$f.part" "assets/$f"
done
ls -l assets
