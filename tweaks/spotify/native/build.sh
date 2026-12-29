#!/bin/sh
# Builds the MP4/AAC -> Ogg Vorbis converter (a small static ffmpeg, LGPL parts only) for ARMv7 into assets/, with the
# licences of what it links. assets/ is not kept in git. Needs the Android NDK (ADR-0002), pkg-config, make and curl.
# Usage: tweaks/spotify/native/build.sh [work folder]
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
SDK=$(grep sdk.dir "$HERE/../../../local.properties" | cut -d= -f2)
NDK=${ANDROID_NDK_HOME:-$SDK/ndk/25.2.9519653}
P=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -1)
T=${1:-${TMPDIR:-/tmp}/ple-spotify-converter}
mkdir -p "$T" && T=$(cd "$T" && pwd) && cd "$T"

# The CA bundle of the repository: the one of an older macOS does not know every site below.
CA=$HERE/../../../engine-core/src/main/resources/net/ple/engine/core/upstream/cacert.pem
get() { # url sha256
  f=$(basename "$1")
  [ -f "$f" ] || { curl -fsSL --cacert "$CA" -o "$f.part" "$1" && mv "$f.part" "$f"; }
  echo "$2  $f" | shasum -a 256 -c - || { rm -f "$f"; exit 1; }
  rm -rf "${f%.tar.*}" && tar xf "$f"
}
get https://downloads.xiph.org/releases/ogg/libogg-1.3.5.tar.gz 0eb4b4b9420a0f51db142ba3f9c64b333f826532dc0f48c6410ae51f4799b664
get https://downloads.xiph.org/releases/vorbis/libvorbis-1.3.7.tar.gz 0e982409a9c3fc82ee06e08205b1355e5c6aa4c36bca58146ef399621b0ce5ab
get https://ffmpeg.org/releases/ffmpeg-7.1.1.tar.xz 733984395e0dbbe5c046abda2dc49a5544e7e0e1e2366bba849222ae9e3a03b1

export CC=$P/armv7a-linux-androideabi19-clang AR=$P/llvm-ar RANLIB=$P/llvm-ranlib STRIP=$P/llvm-strip
export CFLAGS="-O3 -mfpu=neon -mfloat-abi=softfp -ffunction-sections -fdata-sections -ffile-prefix-map=$T=."
$CC $CFLAGS -c "$HERE/compat.c" -o compat.o
# The config.guess/config.sub of these releases do not know every host; the target is given by CC anyway.
(cd libogg-1.3.5 && ./configure --host=arm-linux-androideabi --prefix="$T/out" --disable-shared -q &&
  make -s -j8 install) > ogg.log 2>&1
(cd libvorbis-1.3.7 && ./configure --host=arm-linux-androideabi --prefix="$T/out" --with-ogg="$T/out" --disable-shared \
  --disable-oggtest --disable-docs --disable-examples -q && make -s -j8 install) > vorbis.log 2>&1
cd ffmpeg-7.1.1
PKG_CONFIG_LIBDIR=$T/out/lib/pkgconfig PKG_CONFIG_PATH= ./configure --prefix="$T/out" --enable-cross-compile \
  --target-os=android --arch=arm --cpu=armv7-a --cc="$CC" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" \
  --nm="$P/llvm-nm" --pkg-config="$(command -v pkg-config)" --pkg-config-flags=--static --disable-everything \
  --disable-network --disable-doc --disable-debug --disable-ffplay --disable-ffprobe --disable-avdevice \
  --disable-swscale --disable-postproc --enable-small --disable-jni --disable-mediacodec --disable-zlib --disable-iconv \
  --enable-static --disable-shared --enable-libvorbis --enable-decoder=aac --enable-parser=aac --enable-demuxer=mov \
  --enable-encoder=libvorbis --enable-muxer=ogg --enable-protocol=pipe \
  --enable-filter=aresample,aformat,anull,atrim,volume \
  --extra-cflags="-I$T/out/include -mfpu=neon -ffile-prefix-map=$T=." \
  --extra-ldflags="-static -L$T/out/lib -Wl,--gc-sections" --extra-libs="$T/compat.o" > ../ffmpeg.log 2>&1
# Paths of the build computer do not belong in the program.
sed -i.bak -e "s|$T|.|g" -e "s|$P/||g" config.h
make -s -j8 ffmpeg >> ../ffmpeg.log 2>&1
mkdir -p "$HERE/../assets"
cp ffmpeg "$HERE/../assets/ffmpeg-armv7"
{
  echo "PLE Spotify Revival: licences"
  echo
  echo "The converter (assets/ffmpeg-armv7) is a separate program: FFmpeg 7.1.1 under the GNU Lesser General Public"
  echo "License, version 2.1 or later, linked with libvorbis 1.3.7 and libogg 1.3.5. Nothing in them was changed."
  echo "Build script: https://github.com/Basket5125/ProjectLegacy/tree/main/tweaks/spotify/native"
  echo "Sources: https://ffmpeg.org/releases/ffmpeg-7.1.1.tar.xz"
  echo "         https://downloads.xiph.org/releases/vorbis/libvorbis-1.3.7.tar.gz"
  echo "         https://downloads.xiph.org/releases/ogg/libogg-1.3.5.tar.gz"
  for f in ffmpeg-7.1.1/COPYING.LGPLv2.1 libvorbis-1.3.7/COPYING libogg-1.3.5/COPYING; do
    printf '\n\n=== %s ===\n' "$f"
    cat "$T/$f"
  done
} > "$HERE/../assets/THIRD_PARTY_NOTICES.txt"
ls -l "$HERE/../assets"
