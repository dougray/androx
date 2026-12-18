#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Pairs two EMULATORS end to end and prints PAIRED plus the peer's status line, or a clear failure.
# Never touches a physical phone: both serials are emulator-<port>.
# Usage: android/verify-two-emulators.sh <avd-a> <avd-b> [port-a] [port-b]     (STOP=1 shuts both down afterwards)
#
# Emulators cannot see each other directly, so node A's port is exposed on the host with the emulator
# console's `redir` (host:HOSTPORT -> A's guest port) and node B reaches it at 10.0.2.2:HOSTPORT.
set -euo pipefail
cd "$(dirname "$0")"
AVD_A="${1:?usage: verify-two-emulators.sh <avd-a> <avd-b> [port-a] [port-b]}"
AVD_B="${2:?usage: verify-two-emulators.sh <avd-a> <avd-b> [port-a] [port-b]}"
PA="${3:-5560}"; PB="${4:-5562}"
A="emulator-$PA"; B="emulator-$PB"
HOSTPORT=9443
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
ADB="$SDK/platform-tools/adb"
OUT="$(mktemp -d)"
fail() { echo "FAIL: $*" >&2; exit 1; }

boot() { # serial avd port
  if ! "$ADB" devices | grep -q "^$1"; then
    nohup "$SDK/emulator/emulator" -avd "$2" -port "$3" -no-window -no-audio -no-snapshot -no-boot-anim >/dev/null 2>&1 &
  fi
  "$ADB" -s "$1" wait-for-device
  until [ "$("$ADB" -s "$1" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
}

# Tap the center of the UI element whose text (or hint) equals $2, polling up to 20 s.
tap() { # serial text
  local i x y
  for i in $(seq 1 20); do
    "$ADB" -s "$1" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    read -r x y < <("$ADB" -s "$1" shell cat /sdcard/ui.xml | python3 -c '
import re,sys
xml=sys.stdin.read(); want=sys.argv[1]
for m in re.finditer(r"<node [^>]*>", xml):
    n=m.group(0)
    t=re.search(r" text=\"([^\"]*)\"",n)
    if t and t.group(1)==want:
        b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n).groups()
        print((int(b[0])+int(b[2]))//2,(int(b[1])+int(b[3]))//2); break
' "$2") || true
    if [ -n "${x:-}" ]; then "$ADB" -s "$1" shell input tap "$x" "$y"; return 0; fi
    # Not on screen: scroll down a little, or back to the top, and look again.
    if [ $((i % 2)) = 0 ]; then "$ADB" -s "$1" shell input swipe 540 1700 540 700 300; else "$ADB" -s "$1" shell input swipe 540 600 540 1800 300; fi
    sleep 1
  done
  fail "could not find '$2' on $1"
}
screen_has() { "$ADB" -s "$1" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" -s "$1" shell cat /sdcard/ui.xml | grep -q "$2"; }

echo "booting emulators..."
boot "$A" "$AVD_A" "$PA"
boot "$B" "$AVD_B" "$PB"
for s in "$A" "$B"; do
  "$ADB" -s "$s" install -r build/androx-debug.apk >/dev/null
  "$ADB" -s "$s" shell pm grant org.androx.app android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
  "$ADB" -s "$s" shell pm clear org.androx.app >/dev/null
  "$ADB" -s "$s" shell pm grant org.androx.app android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
  "$ADB" -s "$s" logcat -c
done

"$ADB" -s "$A" shell am start -n org.androx.app/.MainActivity >/dev/null
"$ADB" -s "$B" shell am start -n org.androx.app/.MainActivity >/dev/null
sleep 6

# Learn A's port and fingerprint from its log, expose the port on the host.
LINE_A="$("$ADB" -s "$A" logcat -d -s androx-node:I | grep 'listening on' | tail -1)"
[ -n "$LINE_A" ] || fail "node A did not start"
echo "$LINE_A" | grep -q 'tls=1.3' || { echo "FAIL: node A is not using TLS: $LINE_A"; exit 1; }
GUEST_PORT="$(echo "$LINE_A" | sed -E 's/.*listening on [^ ]+:([0-9]+) .*/\1/')"
FP_A="$(echo "$LINE_A" | sed -E 's/.*fingerprint //')"
# The redirect lands on the guest's default emulator address, which is not the Wi-Fi address, but a node listens only on its LAN address (by design),
# so a small test-only relay inside A's shell forwards 18443 to the node's real address.
NODE_IP="$(echo "$LINE_A" | sed -E 's/.*listening on ([^ :]+):.*/\1/')"
RELAY_PORT=18443
"$ADB" -s "$A" shell "pkill -f 'nc -L'" >/dev/null 2>&1 || true
"$ADB" -s "$A" shell toybox nc -L -p "$RELAY_PORT" toybox nc "$NODE_IP" "$GUEST_PORT" >/dev/null 2>&1 &
RELAY_PID=$!; disown
trap 'kill $RELAY_PID 2>/dev/null || true; "$ADB" -s "$A" shell "pkill -f \"nc -L\"" >/dev/null 2>&1 || true' EXIT
sleep 2
"$ADB" -s "$A" emu redir del "tcp:$HOSTPORT" >/dev/null 2>&1 || true
"$ADB" -s "$A" emu redir add "tcp:$HOSTPORT:$RELAY_PORT" >/dev/null || fail "could not add port redirect on A"

# A: show a pairing code (read from the debug log line).
tap "$A" "Show pairing code"
sleep 2
CODE="$("$ADB" -s "$A" logcat -d -s androx-pairing-debug:I | tail -1 | awk '{print $NF}')"
[ -n "$CODE" ] || fail "no pairing code logged (is this a debug build?)"

# B: pair with A by address, enter the code.
tap "$B" "host:port"
"$ADB" -s "$B" shell input text "10.0.2.2:$HOSTPORT"
"$ADB" -s "$B" shell input keyevent KEYCODE_BACK
tap "$B" "Pair..."
sleep 2
tap "$B" "Pairing code"
"$ADB" -s "$B" shell input text "$CODE"
"$ADB" -s "$B" shell input keyevent KEYCODE_BACK
tap "$B" "Pair"
sleep 5
screen_has "$B" "Does this match the other phone" || fail "B never showed the fingerprint confirmation (pairing refused?)"
screen_has "$B" "$FP_A" || fail "B shows a different fingerprint than A reported ($FP_A)"
echo "B shows A's fingerprint: $FP_A"
tap "$B" "Confirm - it matches"
sleep 2
screen_has "$B" "Paired." || fail "B did not report Paired"
tap "$B" "Back"
sleep 2

# B: ask A for status.
tap "$B" "Refresh"
sleep 6
"$ADB" -s "$B" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
STATUS="$("$ADB" -s "$B" shell cat /sdcard/ui.xml | grep -o 'online, battery [0-9]*%' | head -1 || true)"
[ -n "$STATUS" ] || fail "B could not get a signed status reply from A"
# A: it should now list B as trusted.
sleep 3
screen_has "$A" "Trusted nodes" && ! screen_has "$A" "None yet" || fail "A does not list B as a trusted node"
echo "PAIRED  peer status: $STATUS"

if [ "${STOP:-0}" = 1 ]; then
  "$ADB" -s "$A" emu kill >/dev/null || true
  "$ADB" -s "$B" emu kill >/dev/null || true
fi
