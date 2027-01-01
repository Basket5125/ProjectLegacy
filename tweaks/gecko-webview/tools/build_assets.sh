#!/bin/sh
# Builds everything that goes into the package: the hook, the part that runs in apps, and engine.properties for the
# engine APKs named by ENGINE_DIR (engine-armeabi-v7a.apk, engine-x86.apk). Then: ple build, ple pack.
set -e
cd "$(dirname "$0")/.."
VERSION=$(sed -n 's/.*versionCode \([0-9]*\).*/\1/p' engine-app/app/build.gradle)
URL=https://github.com/Basket5125/ple-official/releases/download/gecko-webview-engine-$VERSION
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
mkdir -p assets
sh ../zygote/native/build.sh "$T"
sh tools/build_client.sh "$T"
for a in armeabi-v7a x86; do mkdir -p assets/$a; cp "$T/$a/libP.so" assets/$a/; done
cp "$T/ple-webview.jar" assets/
{
  echo "version=$VERSION"
  for a in armeabi-v7a x86; do
    f="$ENGINE_DIR/engine-$a.apk"
    [ -f "$f" ] || continue
    echo "$a.name=ple-webview-engine-$VERSION-$a.apk"
    echo "$a.url=$URL/ple-webview-engine-$VERSION-$a.apk"
    echo "$a.sha256=$(shasum -a 256 "$f" | cut -d' ' -f1)"
  done
} > assets/engine.properties
cat assets/engine.properties
