#!/usr/bin/env bash
# Builds SonyHttpd.apk with the same pipeline Recipe Lab uses (aapt / javac / d8 /
# zipalign / apksigner), v1 signing only — the camera does not understand v2 or v3.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK:-$HOME/Android}"
BT="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
AJ="$SDK/platforms/${PLATFORM:-android-34}/android.jar"

[ -e "$AJ" ] || { echo "brak $AJ" >&2; exit 1; }

rm -rf out
mkdir -p out/gen out/classes out/dex

echo "[1/6] aapt: R.java"
"$BT/aapt" package -f -m -J out/gen -M AndroidManifest.xml -S res -I "$AJ"

echo "[2/6] javac"
javac -encoding UTF-8 --release 8 -Xlint:-options -cp "$AJ" -d out/classes \
  out/gen/com/rafal/sonyhttpd/R.java src/com/rafal/sonyhttpd/*.java

echo "[3/6] d8"
find out/classes -name '*.class' > out/classes.txt
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 10 \
  --lib "$AJ" --output out/dex "@out/classes.txt"

echo "[4/6] aapt: package + classes.dex"
"$BT/aapt" package -f -M AndroidManifest.xml -S res -I "$AJ" -F out/unaligned.apk
( cd out/dex && "$BT/aapt" add ../unaligned.apk classes.dex )

echo "[5/6] zipalign"
"$BT/zipalign" -f 4 out/unaligned.apk out/aligned.apk

echo "[6/6] apksigner (v1 only)"
if [ ! -e debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias sonyhttpd -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass android -keypass android -dname "CN=sonyhttpd"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --min-sdk-version 10 --v1-signing-enabled true --v2-signing-enabled false \
  --v3-signing-enabled false --out SonyHttpd.apk out/aligned.apk

"$BT/apksigner" verify --min-sdk-version 10 SonyHttpd.apk
ls -l SonyHttpd.apk
echo "BUILD OK"
