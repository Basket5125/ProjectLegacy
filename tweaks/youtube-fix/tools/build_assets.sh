#!/bin/sh
# Builds assets/youtube-fix.jar, the code that runs inside the app: app/ and, unchanged, the translators of YouTube
# (GData) Revival with the few engine classes they need. Then: ple build, ple pack.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
JAVAC=javac
[ -x /usr/libexec/java_home ] && JAVAC="$(/usr/libexec/java_home -v 17)/bin/javac"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
CORE=../../engine-core/src/main/java
mkdir "$T/classes"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 \
  -bootclasspath "$SDK/platforms/android-34/android.jar:$SDK/platforms/android-34/optional/org.apache.http.legacy.jar" \
  -sourcepath "$CORE" -d "$T/classes" \
  $(find app ../youtube-gdata/src/main/java ../../sdk/src/main/java -name '*.java' ! -name package-info.java)
mkdir -p assets
"$SDK/build-tools/34.0.0/d8" --release --min-api 16 --lib "$SDK/platforms/android-34/android.jar" \
  --lib "$SDK/platforms/android-34/optional/org.apache.http.legacy.jar" \
  --output assets/youtube-fix.jar $(find "$T/classes" -name '*.class')
ls -l assets
