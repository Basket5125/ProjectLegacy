#!/usr/bin/env bash
# Rebuilds testing/su/bin/su-x86 (static, x86-linux-musl) with Zig (ADR-0012). EMULATOR USE ONLY.
# Usage: ZIG=/path/to/zig testing/su/build.sh
# Pinned toolchain: Zig 0.17.1, macOS x86_64 tarball SHA-256
# 9af07b20319fbd0c92ee46ad23e81d6a782b1aaea2cfb8dcbff35f1d2c7ddbb7 (ziglang.org/download/index.json).
set -euo pipefail
cd "$(dirname "$0")"
ZIG=${ZIG:-zig}
version=$("$ZIG" version)
if [[ $version != "0.17.1" ]]; then
  echo "error: need Zig 0.17.1, got $version" >&2
  exit 1
fi
mkdir -p bin
"$ZIG" cc -target x86-linux-musl -static -Os -s -Wall -Wextra -Werror -o bin/su-x86 su.c
(cd bin && shasum -a 256 su-x86 > su-x86.sha256)
cat bin/su-x86.sha256
