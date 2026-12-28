#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Install the probe on one device, grant it the VM permission, print what it reports, uninstall it.
# Usage: android/probe/run.sh <serial>      (a physical phone asks for a typed "yes" first)
set -euo pipefail
cd "$(dirname "$0")"
SERIAL="${1:?usage: run.sh <serial>  (see: adb devices)}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
ADB="$SDK/platform-tools/adb"
[ -x "$ADB" ] || ADB="$(command -v adb)"
APK=build/androx-probe.apk
[ -f "$APK" ] || { echo "build it first: android/probe/build.sh" >&2; exit 2; }
a() { "$ADB" -s "$SERIAL" "$@"; }

# The result only means something if nothing has loosened Android's hidden-API rules on this device.
for setting in hidden_api_policy hidden_api_blacklist_exemptions; do
  value="$(a shell settings get global "$setting" | tr -d '\r')"
  echo "$setting=$value"
  [ "$value" = null ] || { echo "stopping: $setting is set on this device" >&2; exit 1; }
done

case "$SERIAL" in
  emulator-*) ;;
  *)
    echo "This installs org.androx.probe on $SERIAL, grants it MANAGE_VIRTUAL_MACHINE, starts it and removes it."
    read -r -p "Type yes to go on: " answer
    [ "$answer" = yes ] || { echo "not run"; exit 1; }
    ;;
esac

a install "$APK" >/dev/null
trap 'a uninstall org.androx.probe >/dev/null && echo "probe uninstalled"' EXIT
if a shell pm grant org.androx.probe android.permission.MANAGE_VIRTUAL_MACHINE; then
  echo "pm grant=ok"
else
  echo "pm grant=failed"
fi
a logcat -c
a shell am start -W -n org.androx.probe/.ProbeActivity >/dev/null
sleep 3
a logcat -d | grep -E 'androx-probe|Accessing hidden .*virtualmachine' | sed -E 's/^.{18} +[0-9]+ +[0-9]+ //' || true
