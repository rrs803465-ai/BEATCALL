#!/usr/bin/env bash
# No-Gradle build: aapt2 + javac + d8 + apksigner straight from an Android SDK.
# Needs: JDK 17, ANDROID_HOME (or ANDROID_SDK_ROOT) with platforms;android-34 (any >=29) and build-tools.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] || { echo "Set ANDROID_HOME to your Android SDK folder"; exit 1; }
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
PL="$(ls -d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -1)"
[ -n "$BT" ] && [ -n "$PL" ] || { echo "SDK is missing build-tools or a platform"; exit 1; }
JAR="$PL/android.jar"
echo "build-tools: $BT"; echo "platform:    $PL"

OUT=build/cli
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex"

"$BT/aapt2" link -o "$OUT/base.apk" -I "$JAR" \
    --manifest app/src/main/AndroidManifest.xml \
    --min-sdk-version 29 --target-sdk-version 34 --version-code 1 --version-name 1.0

javac -source 8 -target 8 -Xlint:-options -cp "$JAR" -d "$OUT/classes" \
    $(find app/src/main/java -name '*.java')

"$BT/d8" --lib "$JAR" --min-api 29 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

cp "$OUT/base.apk" "$OUT/unsigned.apk"
( cd "$OUT/dex" && zip -q -j ../unsigned.apk classes.dex )
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS="${KEYSTORE:-$HOME/.beatcall-debug.keystore}"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias beatcall -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=BeatCall" >/dev/null
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --out BeatCall.apk "$OUT/aligned.apk"
"$BT/apksigner" verify BeatCall.apk && echo "OK -> $(pwd)/BeatCall.apk"
