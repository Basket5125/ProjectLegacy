#!/bin/sh
# Builds what the tweak puts into /system: the hook, ple-tls.jar, Conscrypt's library and the root certificates.
# Needs the network once, for Conscrypt. Then: ple build, ple pack.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
VERSION=2.5.3 # The last one for Android before 5.0, as in the engine (ADR-0004).
SUM=551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
curl -sSfL -o "$T/conscrypt.aar" \
  "https://repo1.maven.org/maven2/org/conscrypt/conscrypt-android/$VERSION/conscrypt-android-$VERSION.aar"
echo "$SUM  $T/conscrypt.aar" | shasum -a 256 -c - > /dev/null
mkdir "$T/aar" "$T/classes" "$T/src" "$T/lib"
unzip -q "$T/conscrypt.aar" -d "$T/aar"
(cd "$T/lib" && unzip -q ../aar/classes.jar && rm org/conscrypt/NativeCryptoJni.class)
for p in Bridge41:org.apache.harmony.xnet.provider.jsse Bridge44:com.android.org.conscrypt; do
  sed -e "s/BRIDGE/${p%%:*}/g" -e "s/PLATFORM/${p#*:}/g" client/template/Bridge.java > "$T/src/${p%%:*}.java"
done
JAVAC=javac
[ -x /usr/libexec/java_home ] && JAVAC="$(/usr/libexec/java_home -v 17)/bin/javac"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$SDK/platforms/android-34/android.jar" \
  -cp "$T/lib" -sourcepath client/stubs -implicit:none -d "$T/classes" \
  $(find client/src ../zygote/jar "$T/src" -name '*.java')
(cd "$T" && jar cf all.jar -C lib org -C classes .)
"$SDK/build-tools/34.0.0/d8" --release --min-api 16 --lib "$SDK/platforms/android-34/android.jar" \
  --output "$T/ple-tls.jar" "$T/all.jar" 2>&1 | grep -v -i 'missing' || true
sh ../zygote/native/build.sh "$T"
rm -rf assets && mkdir -p assets
cp "$T/ple-tls.jar" assets/
for a in armeabi-v7a x86; do
  mkdir assets/$a
  cp "$T/$a/libP.so" assets/$a/
  cp "$T/aar/jni/$a/libconscrypt_jni.so" assets/$a/libple_tls.so
done
python3 tools/certificates.py ../../engine-core/src/main/resources/net/ple/engine/core/upstream/cacert.pem assets/cacerts
ls -l assets assets/*
