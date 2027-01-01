#!/bin/sh
# Builds ple-webview.jar (the part that runs inside apps) into the directory given as $1.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
rm -rf "$1/classes" && mkdir -p "$1/classes"
# javac 26 writes classes that this d8 cannot read.
JAVAC=javac
[ -x /usr/libexec/java_home ] && JAVAC="$(/usr/libexec/java_home -v 17)/bin/javac"
mkdir -p "$1/stubs"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$SDK/platforms/android-34/android.jar" \
  -d "$1/stubs" $(find client/stubs -name '*.java')
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$1/stubs:$SDK/platforms/android-34/android.jar" \
  -d "$1/classes" $(find client/src ../zygote/jar/net/ple/zygote/Start.java -name '*.java')
"$SDK/build-tools/34.0.0/d8" --release --min-api 16 --lib "$SDK/platforms/android-34/android.jar" --output "$1/ple-webview.jar" \
  $(find "$1/classes" -name '*.class')
