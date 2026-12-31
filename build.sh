#!/bin/bash
# Build Cloud Mail 邮箱 (uk.dyj8.mail) without Gradle:
# aapt2 + javac + d8 + zipalign + apksigner.
# Required env: JAVA_HOME (JDK 17), ANDROID_SDK_ROOT (or ANDROID_HOME),
# KEYSTORE_PATH, KEYSTORE_PASSWORD. Optional: KEY_ALIAS (default mykey),
# KEY_PASSWORD (default same as KEYSTORE_PASSWORD), OUT_APK.
set -euo pipefail
cd "$(dirname "$0")"

: "${JAVA_HOME:?set JAVA_HOME to JDK 17}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${SDK:?set ANDROID_SDK_ROOT to your Android SDK}"
: "${KEYSTORE_PATH:?set KEYSTORE_PATH to your signing keystore}"
: "${KEYSTORE_PASSWORD:?set KEYSTORE_PASSWORD}"
KEY_ALIAS="${KEY_ALIAS:-mykey}"
KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"
OUT_APK="${OUT_APK:-$PWD/cloud-mail-android-v1.6.apk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$PWD/build"

for f in "$JAVA_HOME/bin/java" "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$ANDROID_JAR" "$KEYSTORE_PATH"; do
  if [ ! -e "$f" ]; then echo "missing file: $f" >&2; exit 1; fi
done

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

"$BT/aapt2" compile --dir res -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java "$BUILD/gen" \
  "$BUILD/res.zip"

find src -name '*.java' > "$BUILD/sources.txt"
javac -source 11 -target 11 -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$BUILD/dex" @"$BUILD/classes.txt"

cp "$BUILD/unsigned.apk" "$BUILD/with-dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/with-dex.apk" classes.dex)

"$BT/zipalign" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"

export KS_PASS="$KEYSTORE_PASSWORD" K_PASS="$KEY_PASSWORD"
"$BT/apksigner" sign \
  --ks "$KEYSTORE_PATH" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:KS_PASS \
  --key-pass env:K_PASS \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"
unset KS_PASS K_PASS

"$BT/apksigner" verify --verbose --print-certs "$OUT_APK"
"$BT/aapt2" dump badging "$OUT_APK" | head -n 20
ls -lh "$OUT_APK"
sha256sum "$OUT_APK" || shasum -a 256 "$OUT_APK"
echo BUILD_OK
