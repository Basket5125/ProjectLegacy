#!/bin/sh
# Builds libP.so for both architectures of old phones into the directory given as $1.
set -e
cd "$(dirname "$0")"
NDK=${ANDROID_NDK:-$HOME/Library/Android/sdk/ndk/25.2.9519653}
BIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin)
for t in armv7a-linux-androideabi:armeabi-v7a i686-linux-android:x86; do
  mkdir -p "$1/${t#*:}"
  "$BIN/${t%%:*}19-clang" -Os -fPIC -shared -Wall -Werror -fvisibility=hidden -fno-stack-protector -D_FORTIFY_SOURCE=0 \
    -nostdlib -Wl,-soname,libP.so -Wl,--hash-style=sysv -Wl,-z,max-page-size=4096 -Wl,--no-undefined \
    -o "$1/${t#*:}/libP.so" hook.c -lc -ldl -llog
  "$BIN/llvm-strip" "$1/${t#*:}/libP.so"
done
