#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Install and launch the debug APK on an EMULATOR only (never a physical phone), then print the self-test result.
# Usage: android/run-on-emulator.sh <avd-name> [port]     (set STOP=1 to shut the emulator down afterwards)
set -euo pipefail
cd "$(dirname "$0")"
AVD="${1:?usage: run-on-emulator.sh <avd-name> [port]}"
PORT="${2:-5560}"
SERIAL="emulator-$PORT"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
ADB="$SDK/platform-tools/adb"

if ! "$ADB" devices | grep -q "^$SERIAL"; then
  nohup "$SDK/emulator/emulator" -avd "$AVD" -port "$PORT" -no-window -no-audio -no-snapshot -no-boot-anim >/dev/null 2>&1 &
fi
"$ADB" -s "$SERIAL" wait-for-device
until [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done

"$ADB" -s "$SERIAL" install -r build/androx-debug.apk
"$ADB" -s "$SERIAL" shell pm grant org.androx.app android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" logcat -c
"$ADB" -s "$SERIAL" shell am start -n org.androx.app/.MainActivity >/dev/null
sleep 4
"$ADB" -s "$SERIAL" logcat -d -s androx-selftest:I androx-node:I androx-node:E
[ "${STOP:-0}" = 1 ] && "$ADB" -s "$SERIAL" emu kill >/dev/null || true
