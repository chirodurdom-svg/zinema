#!/bin/sh
# Puts the APKs that were just built on GitHub, where the app looks for updates: sh android/release.sh "What is new"
set -e
cd "$(dirname "$0")"
OUT=app/build/outputs/apk/release; NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts); CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)
grep -q "\"versionCode\": $CODE," $OUT/output-metadata.json || { echo "The APKs are not version $CODE. Build first."; exit 1; }
mkdir -p ../apk; cp $OUT/app-arm64-v8a-release.apk ../apk/Zinema.apk; cp $OUT/app-armeabi-v7a-release.apk ../apk/Zinema-old-devices.apk; cd ../apk
one() { printf '{"file":"%s","size":%s,"sha256":"%s"}' "$1" "$(wc -c < "$1" | tr -d ' ')" "$(sha256sum "$1" | cut -d' ' -f1)"; }
printf '{"code":%s,"name":"%s","arm64":%s,"arm":%s}\n' "$CODE" "$NAME" "$(one Zinema.apk)" "$(one Zinema-old-devices.apk)" > version.json
cat version.json
gh release create "v$NAME" Zinema.apk Zinema-old-devices.apk version.json --repo chirodurdom-svg/zinema --title "Zinema $NAME" --notes "${1:-Fixes and improvements}"
