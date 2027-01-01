#!/bin/sh
# Builds what goes into the package: the hook and ple-touchwiz.jar. Then: ple build, ple pack.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
JAVAC=javac
[ -x /usr/libexec/java_home ] && JAVAC="$(/usr/libexec/java_home -v 17)/bin/javac"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
sh ../zygote/native/build.sh "$T"
for a in armeabi-v7a x86; do mkdir -p assets/$a; cp "$T/$a/libP.so" assets/$a/; done
mkdir "$T/classes"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$SDK/platforms/android-34/android.jar" \
  -d "$T/classes" $(find client ../zygote/jar/net/ple/zygote/Start.java -name '*.java')
"$SDK/build-tools/34.0.0/d8" --release --min-api 16 --lib "$SDK/platforms/android-34/android.jar" \
  --output assets/ple-touchwiz.jar $(find "$T/classes" -name '*.class')
ls -l assets
