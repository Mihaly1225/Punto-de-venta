#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

sdk="${ANDROID_HOME:-/workspace/android-sdk}"
zxing="${ZXING_JAR:-/workspace/android-deps/zxing-core-3.5.3.jar}"
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
output="$PWD/build"
mkdir -p "$output"
temp="$(mktemp -d "$output/android.XXXXXX")"
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/classes" "$temp/dex" "$temp/generated"
"$tools/aapt2" compile --dir app/src/main/res -o "$temp/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest app/src/main/AndroidManifest.xml \
    --version-code 9 --version-name 0.9.0 --java "$temp/generated" \
    -o "$temp/unsigned.apk" "$temp/resources.zip"
mapfile -d '' sources < <(find app/src/main/java "$temp/generated" -name '*.java' -print0)
javac -source 17 -target 17 -encoding UTF-8 -cp "$platform:$zxing" -d "$temp/classes" "${sources[@]}"
jar cf "$temp/app.jar" -C "$temp/classes" .
"$tools/d8" --lib "$platform" --min-api 23 --output "$temp/dex" "$temp/app.jar" "$zxing"

(cd "$temp/dex" && zip -q "$temp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$temp/unsigned.apk" "$temp/aligned.apk"

# Use the same development key for updates on the same device.
key="${POS_DEBUG_KEYSTORE:-$output/debug.keystore}"
if [[ ! -f "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname 'CN=Android Debug,O=Android,C=US'
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --out "$temp/signed.apk" "$temp/aligned.apk"
"$tools/apksigner" verify "$temp/signed.apk"
mv "$temp/signed.apk" "$output/punto-de-venta.apk"
echo "$output/punto-de-venta.apk"
