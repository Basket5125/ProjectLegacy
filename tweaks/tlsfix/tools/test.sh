#!/bin/sh
# test.sh <adb serial> [old|app]: connects in many ways from a process of its own; changes nothing of Android.
# The phone needs the files of the tweak in /system already. With "old", the phone's own TLS is used, for comparison. With "app", an
# ordinary app does it, as after turning the tweak on and restarting; uninstall net.ple.tlstest afterwards.
set -e
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
JAVAC=javac
[ -x /usr/libexec/java_home ] && JAVAC="$(/usr/libexec/java_home -v 17)/bin/javac"
P="$SDK/platforms/android-34"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$P/android.jar" -cp "$P/optional/org.apache.http.legacy.jar" \
  -d "$T" client/test/net/ple/tlstest/*.java 2>&1 | grep -v '^Note' || true
"$SDK/build-tools/34.0.0/d8" --release --min-api 16 --lib "$P/android.jar" --classpath "$P/optional/org.apache.http.legacy.jar" \
  --output "$T/tlstest.jar" "$T"/net/ple/tlstest/*.class
if [ "$2" = app ]; then
  mkdir "$T/apk" && unzip -q "$T/tlstest.jar" -d "$T/apk"
  "$SDK/build-tools/34.0.0/aapt" package -F "$T/u.apk" -M client/test/app/AndroidManifest.xml -I "$P/android.jar" "$T/apk"
  "$SDK/build-tools/34.0.0/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$T/test.apk" "$T/u.apk"
  adb() { "$SDK/platform-tools/adb" -s "$SERIAL" "$@"; }
  SERIAL=$1
  adb install -r "$T/test.apk" > /dev/null 2>&1
  adb logcat -c
  adb shell am start -n net.ple.tlstest/.TestActivity > /dev/null
  for i in $(seq 1 40); do
    sleep 2
    adb logcat -d -s System.out:I TlsTest:E AndroidRuntime:E PLe-tls:V PLe-zygote:V > "$T/log"
    grep -q 'done, wrong' "$T/log" && break
  done
  grep -v '^-----' "$T/log"
  exit
fi
"$SDK/platform-tools/adb" -s "$1" push "$T/tlstest.jar" /data/local/tmp/tlstest.jar > /dev/null 2>&1
"$SDK/platform-tools/adb" -s "$1" shell "ANDROID_DATA=/data/local/tmp/tlstest; mkdir \$ANDROID_DATA \$ANDROID_DATA/dalvik-cache 2>/dev/null
export ANDROID_DATA; CLASSPATH=/data/local/tmp/tlstest.jar:/system/framework/ple-tls.jar \
app_process /system/bin net.ple.tlstest.TlsTest $([ "$2" = old ] || echo modern) 2>&1" | grep -v WARNING
