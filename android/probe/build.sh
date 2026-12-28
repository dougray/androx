#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Build android/probe/build/androx-probe.apk with plain Android SDK tools. Not debuggable.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
JAR="$SDK/platforms/android-36/android.jar"
for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
  [ -e "$f" ] || { echo "missing $f (set ANDROID_HOME to your SDK)" >&2; exit 2; }
done

rm -rf build
mkdir -p build/classes build/dex
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml \
  --min-sdk-version 33 --target-sdk-version 36
javac --release 17 -Xlint:-options -cp "$JAR" -d build/classes \
  src/org/androx/probe/ProbeActivity.java ../../core/src/main/java/org/androx/node/VmReadiness.java
find build/classes -name '*.class' > build/classes.txt
"$BT/d8" --release --min-api 33 --lib "$JAR" --output build/dex @build/classes.txt
( cd build/dex && zip -q ../base.apk classes.dex )
"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
KS="${ANDROX_DEBUG_KEYSTORE:-$HOME/.androx/debug.keystore}"
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androxdebug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Androx Debug" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out build/androx-probe.apk build/aligned.apk
"$BT/apksigner" verify build/androx-probe.apk
echo "built android/probe/build/androx-probe.apk"
