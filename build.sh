#!/bin/bash
# Build Cloud Mail 邮箱 (app.cloudmail.mail) without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME="$PWD/toolchain/jdk"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
BT="$PWD/toolchain/android-sdk/build-tools/34.0.0"
ANDROID_JAR="$PWD/toolchain/android-sdk/platforms/android-34/android.jar"
BUILD="$PWD/build"
OUT_APK="$PWD/cloud-mail-android-v2.0.apk"

for f in "$JAVA_HOME/bin/java" "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$ANDROID_JAR"; do
  if [ ! -e "$f" ]; then echo "missing toolchain file: $f" >&2; exit 1; fi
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

mkdir -p signing
if [ ! -f signing/dyj-mail.keystore ]; then
  if [ ! -f signing/keystore-password.txt ]; then
    python3 -c "import secrets,string; print(''.join(secrets.choice(string.ascii_letters+string.digits) for _ in range(32)))" \
      > signing/keystore-password.txt
    chmod 600 signing/keystore-password.txt
  fi
  keytool -genkeypair -v \
    -keystore signing/dyj-mail.keystore \
    -alias dyj-mail \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Cloud Mail Android, O=Personal, C=CN" \
    -storepass:file signing/keystore-password.txt \
    -keypass:file signing/keystore-password.txt
fi

KS_PASS="$(cat signing/keystore-password.txt)"
export KS_PASS
"$BT/apksigner" sign \
  --ks signing/dyj-mail.keystore \
  --ks-key-alias dyj-mail \
  --ks-pass env:KS_PASS \
  --key-pass env:KS_PASS \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"
unset KS_PASS

echo "== apksigner verify =="
"$BT/apksigner" verify --verbose --print-certs "$OUT_APK"
echo "== badging =="
"$BT/aapt2" dump badging "$OUT_APK" | head -n 20
ls -lh "$OUT_APK"
sha256sum "$OUT_APK"
echo BUILD_OK
