#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}"
BT="$SDK/build-tools/35.0.0"
PLATFORM="$SDK/platforms/android-35/android.jar"
BUILD="$PROJECT_DIR/build"
if [ -f "$PROJECT_DIR/.signing.env" ]; then
  # shellcheck disable=SC1091
  source "$PROJECT_DIR/.signing.env"
fi
KEYSTORE="${NFILES_KEYSTORE:-$PROJECT_DIR/nfiles.keystore}"
KEY_ALIAS="${NFILES_KEY_ALIAS:-nfiles}"
KS_PASS="${NFILES_KEYSTORE_PASS:-}"
KEY_PASS="${NFILES_KEY_PASS:-$KS_PASS}"
VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$PROJECT_DIR/AndroidManifest.xml" | head -n 1)"
APK_OUT="${NFILES_APK_OUT:-$BUILD/NFiles-v${VERSION_NAME}-native.apk}"

rm -rf "$BUILD"
mkdir -p "$BUILD/res_compiled" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "1/6 Compiling resources with aapt2..."
"$BT/aapt2" compile --dir "$PROJECT_DIR/res" -o "$BUILD/res_compiled/resources.zip"

echo "2/6 Linking resources & packaging base APK..."
"$BT/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$PLATFORM" \
  --manifest "$PROJECT_DIR/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  "$BUILD/res_compiled/resources.zip"

echo "3/6 Compiling Java sources..."
find "$PROJECT_DIR/src" "$BUILD/gen" -name "*.java" > "$BUILD/sources.txt"
javac -source 11 -target 11 \
  -classpath "$PLATFORM" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "4/6 Converting bytecode to DEX with d8..."
find "$BUILD/classes" -name "*.class" > "$BUILD/classes.txt"
"$BT/d8" \
  --min-api 29 \
  --lib "$PLATFORM" \
  --output "$BUILD/dex" \
  $(cat "$BUILD/classes.txt")

echo "5/6 Adding classes.dex and aligning APK..."
cp "$BUILD/unsigned.apk" "$BUILD/with_dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/with_dex.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$BUILD/with_dex.apk" "$BUILD/aligned.apk"

echo "6/6 Signing and verifying APK..."
if [ -f "$KEYSTORE" ] && [ -n "$KS_PASS" ]; then
  "$BT/apksigner" sign \
    --v1-signing-enabled false \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --ks "$KEYSTORE" \
    --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KS_PASS" \
    --key-pass "pass:$KEY_PASS" \
    --out "$APK_OUT" \
    "$BUILD/aligned.apk"
else
  echo "Notice: Using ephemeral local debug keystore (set NFILES_KEYSTORE / NFILES_KEYSTORE_PASS or .signing.env for release signing)."
  DEBUG_KS="$BUILD/debug.keystore"
  if [ ! -f "$DEBUG_KS" ]; then
    keytool -genkeypair -v \
      -keystore "$DEBUG_KS" \
      -alias androiddebugkey \
      -keyalg RSA \
      -keysize 2048 \
      -validity 10000 \
      -storepass android \
      -keypass android \
      -dname "CN=NFiles Debug, OU=Mobile, O=NFiles, C=ES"
  fi
  "$BT/apksigner" sign \
    --v1-signing-enabled false \
    --v2-signing-enabled true \
    --v3-signing-enabled true \
    --ks "$DEBUG_KS" \
    --ks-key-alias androiddebugkey \
    --ks-pass pass:android \
    --key-pass pass:android \
    --out "$APK_OUT" \
    "$BUILD/aligned.apk"
fi

"$BT/apksigner" verify --verbose "$APK_OUT"
echo "--- Manifest Permissions Check ---"
"$BT/aapt2" dump permissions "$APK_OUT"
ls -lh "$APK_OUT"
