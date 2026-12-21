#!/usr/bin/env bash
# Builds a signed (debug key) installable APK without Gradle:
# aapt2 compile/link -> javac -> d8 -> zipalign -> apksigner.
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
TOOLCHAIN="$APP_DIR/../toolchain"
export JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk}"
SDK="${ANDROID_SDK_ROOT:-$TOOLCHAIN/android-sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$APP_DIR/build"
OUT_DIR="$HOME/workspace/your_files/a1-decoration-admin"
OUT_APK="${OUT_APK:-$OUT_DIR/A1-Decoration-Admin.apk}"
KEYSTORE="$APP_DIR/debug.keystore"

export PATH="$JAVA_HOME/bin:$PATH"

rm -rf "$BUILD"
mkdir -p "$BUILD/compiled" "$BUILD/classes" "$BUILD/dex" "$OUT_DIR"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir "$APP_DIR/res" -o "$BUILD/compiled/res.zip"

echo "== aapt2 link =="
"$BT/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  -A "$APP_DIR/assets" \
  --java "$BUILD/gen" \
  "$BUILD/compiled/res.zip"

echo "== javac =="
mkdir -p "$BUILD/gen"
find "$APP_DIR/src" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 \
  --output "$BUILD/dex" $(find "$BUILD/classes" -name '*.class')

echo "== package dex =="
cd "$BUILD/dex"
zip -q "$BUILD/unsigned.apk" classes.dex
cd "$APP_DIR"

echo "== zipalign =="
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  echo "== generate debug keystore =="
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=A1 Decoration Admin Debug,O=A1 Decoration,C=IN"
fi

echo "== apksigner sign =="
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --verbose --print-certs "$OUT_APK"
"$BT/aapt2" dump badging "$OUT_APK" | head -20
ls -lh "$OUT_APK"
echo "APK: $OUT_APK"
