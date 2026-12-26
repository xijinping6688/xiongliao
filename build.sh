#!/usr/bin/env bash
# Build 雄聊 APK without Gradle: javac + d8 + aapt2 + zipalign + apksigner.
# Requirements: JDK 17, Android SDK platform 34 + build-tools 34.0.0, curl, unzip, zip.
# Env: ANDROID_HOME (default ~/android-sdk), JAVA_HOME (default ~/jdk17 if present), OUT_APK.
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
if [ -z "${JAVA_HOME:-}" ] && [ -x "$HOME/jdk17/bin/javac" ]; then JAVA_HOME="$HOME/jdk17"; fi
export JAVA_HOME="${JAVA_HOME:-}"
if [ -n "$JAVA_HOME" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
KEYTOOL="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
BUILD_TOOLS="$ANDROID_HOME/build-tools/34.0.0"
OUT_APK="${OUT_APK:-$HOME/workspace/your_files/xiongliao-v0.1.apk}"
WORK="build"
KEYSTORE="debug.keystore"
ZXING="libs/core-3.5.3.jar"
ZXING_URL="https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar"
ZXING_SHA256="8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82"
WEBRTC_AAR="libs/webrtc-android-150.7871.10.aar"
WEBRTC_URL="https://repo1.maven.org/maven2/io/github/webrtc-sdk/android/150.7871.10/android-150.7871.10.aar"
WEBRTC_SHA256="a7fce0bd117e52e7dcf5f89a8a706ff4b7c03fb54f496fb404a03f87b215e343"

if [ ! -f "$PLATFORM" ]; then
  echo "Missing $PLATFORM" >&2
  echo "Install with: $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager 'platforms;android-34' 'build-tools;34.0.0'" >&2
  exit 1
fi

mkdir -p libs
if [ ! -f "$ZXING" ]; then
  echo "== download ZXing =="
  curl -fL -o "$ZXING" "$ZXING_URL"
fi
if [ ! -f "$WEBRTC_AAR" ]; then
  echo "== download WebRTC AAR =="
  curl -fL -o "$WEBRTC_AAR" "$WEBRTC_URL"
fi
echo "== verify dependency sha256 =="
echo "$ZXING_SHA256  $ZXING" | sha256sum -c -
echo "$WEBRTC_SHA256  $WEBRTC_AAR" | sha256sum -c -

rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/res-compiled" "$WORK/webrtc" "$(dirname "$OUT_APK")"
unzip -oq "$WEBRTC_AAR" -d "$WORK/webrtc"
WEBRTC_JAR="$WORK/webrtc/classes.jar"

echo "== compile java =="
find src -name '*.java' > "$WORK/sources.txt"
"$JAVAC" -encoding UTF-8 -source 17 -target 17 \
  -cp "$PLATFORM:$ZXING:$WEBRTC_JAR" \
  -d "$WORK/classes" @"$WORK/sources.txt"

echo "== dex =="
"$BUILD_TOOLS/d8" --lib "$PLATFORM" --min-api 26 --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class') "$ZXING" "$WEBRTC_JAR"

echo "== resources =="
"$BUILD_TOOLS/aapt2" compile --dir res -o "$WORK/res-compiled/res.zip"
ASSETS_ARG=""
if [ -d assets ]; then ASSETS_ARG="-A assets"; fi
"$BUILD_TOOLS/aapt2" link \
  -o "$WORK/unsigned.apk" \
  -I "$PLATFORM" \
  $ASSETS_ARG \
  --manifest AndroidManifest.xml \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 16 \
  --version-name "0.1" \
  "$WORK/res-compiled/res.zip"

echo "== package dex + native libs =="
cd "$WORK/dex"
zip -q -j "../unsigned.apk" classes*.dex
cd ../..
# WebRTC native libraries: arm64-v8a (primary) + armeabi-v7a only.
# x86/x86_64 skipped to keep the APK lean (120MB is a maximum, not a target).
for abi in arm64-v8a armeabi-v7a; do
  if [ -d "$WORK/webrtc/jni/$abi" ]; then
    mkdir -p "$WORK/lib/$abi"
    cp "$WORK/webrtc/jni/$abi/"*.so "$WORK/lib/$abi/"
  fi
done
cd "$WORK"
# Deflate-compress native libs in the APK (extractNativeLibs=true extracts
# them at install) to keep download size down.
zip -q -9 -r unsigned.apk lib
cd ..

"$BUILD_TOOLS/zipalign" -f -p 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -alias xiongliao-debug \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=XiongLiao Debug,O=XiongLiao,C=CN" >/dev/null 2>&1
fi

echo "== sign =="
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT_APK" "$WORK/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$OUT_APK" > "$WORK/verify.txt"
head -5 "$WORK/verify.txt"
"$BUILD_TOOLS/aapt2" dump badging "$OUT_APK" > "$WORK/badging.txt"
head -5 "$WORK/badging.txt"
ls -lh "$OUT_APK"
sha256sum "$OUT_APK"
echo "APK: $OUT_APK"
