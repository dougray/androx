#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Build android/build/androx-debug.apk with plain Android SDK tools: aapt2, javac, d8, zip, zipalign, apksigner.
# No Gradle. The debug signing key is generated once in ~/.androx and never committed.
set -euo pipefail
cd "$(dirname "$0")"
# DEBUG build (default) is debuggable and logs the pairing code for the two-emulator check.
# RELEASE=1 builds without the debuggable flag: no pairing-code log, no run-as.
DEBUG_FLAG="--debug-mode"; [ "${RELEASE:-0}" = 1 ] && DEBUG_FLAG=""
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLATFORM="$SDK/platforms/android-36"
JAR="$PLATFORM/android.jar"
for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
  [ -e "$f" ] || { echo "missing $f (set ANDROID_HOME to your SDK)" >&2; exit 2; }
done

rm -rf build
mkdir -p build/gen build/classes build/dex

"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml \
  --min-sdk-version 33 --target-sdk-version 36 $DEBUG_FLAG --java build/gen \
  $( [ -d res ] && echo "-R build/res.zip" )

find ../core/src/main/java src build/gen -name '*.java' > build/sources.txt
javac --release 17 -Xlint:-options -cp "$JAR" -d build/classes @build/sources.txt

find build/classes -name '*.class' > build/classes.txt
"$BT/d8" --release --min-api 33 --lib "$JAR" --output build/dex @build/classes.txt
( cd build/dex && zip -q ../base.apk classes.dex )

"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
# A stable debug key outside the repo, so reinstalling over an old build works. Created once.
KS="${ANDROX_DEBUG_KEYSTORE:-$HOME/.androx/debug.keystore}"
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androxdebug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Androx Debug" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out build/androx-debug.apk build/aligned.apk
"$BT/apksigner" verify build/androx-debug.apk
echo "built android/build/androx-debug.apk"
