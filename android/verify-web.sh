#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Checks the web UI on ONE EMULATOR (never a physical phone): login with the on-screen code over an
# adb-forwarded port, list the cluster, start and stop a (simulated) workload, and prove the refusals.
# Usage: android/verify-web.sh <avd-name> [port]      (STOP=1 shuts the emulator down afterwards)
set -euo pipefail
cd "$(dirname "$0")"
AVD="${1:?usage: verify-web.sh <avd-name> [port]}"
PORT="${2:-5560}"
SERIAL="emulator-$PORT"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
ADB="$SDK/platform-tools/adb"
BASE="http://127.0.0.1:8080"
JAR="$(mktemp)"
fail() { echo "FAIL: $*" >&2; exit 1; }
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

if ! "$ADB" devices | grep -q "^$SERIAL"; then
  nohup "$SDK/emulator/emulator" -avd "$AVD" -port "$PORT" -no-window -no-audio -no-snapshot -no-boot-anim >/dev/null 2>&1 &
fi
"$ADB" -s "$SERIAL" wait-for-device
until [ "$("$ADB" -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
"$ADB" -s "$SERIAL" install -r build/androx-debug.apk >/dev/null
"$ADB" -s "$SERIAL" shell pm clear org.androx.app >/dev/null
"$ADB" -s "$SERIAL" shell pm grant org.androx.app android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" logcat -c
"$ADB" -s "$SERIAL" shell am start -n org.androx.app/.MainActivity >/dev/null
sleep 8
"$ADB" -s "$SERIAL" forward tcp:8080 tcp:8080 >/dev/null || fail "port 8080 on this Mac is busy"

# Tap "Show web login code" (found by its text in the UI dump).
for i in $(seq 1 20); do
  "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  XY="$("$ADB" -s "$SERIAL" shell cat /sdcard/ui.xml | python3 -c '
import re,sys
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if re.search(r" text=\"Show web login code\"", n):
        b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n).groups()
        print((int(b[0])+int(b[2]))//2,(int(b[1])+int(b[3]))//2); break
')"
  [ -n "$XY" ] && break
  sleep 1
done
[ -n "$XY" ] || fail "could not find the login code button"
"$ADB" -s "$SERIAL" shell input tap $XY
sleep 2
CODE="$("$ADB" -s "$SERIAL" logcat -d -s androx-web-debug:I | tail -1 | awk '{print $NF}')"
[ -n "$CODE" ] || fail "no login code logged (is this a debug build?)"

# Refusals first.
[ "$(status "$BASE/")" = 200 ] || fail "page not served"
[ "$(status -H 'Host: evil.example:8080' "$BASE/")" = 403 ] || fail "bad Host was not refused"
[ "$(status -H 'X-Androx: 1' "$BASE/api/cluster")" = 401 ] || fail "API answered without a session"
[ "$(status "$BASE/api/cluster")" = 403 ] || fail "API read without the custom header was not refused"
[ "$(status -X POST -d "code=$CODE" "$BASE/api/login")" = 403 ] || fail "login without CSRF headers was accepted"
[ "$(status -X POST -H 'X-Androx: 1' -H 'Origin: http://evil.example' -d "code=$CODE" "$BASE/api/login")" = 403 ] || fail "cross-origin login accepted"
[ "$(status -X POST -H 'X-Androx: 1' -H "Origin: $BASE" -d "code=WRONGWRONG" "$BASE/api/login")" = 401 ] || fail "wrong code accepted"

# Real login, then use the session.
H=(-H 'X-Androx: 1' -H "Origin: $BASE")
[ "$(status -c "$JAR" -X POST "${H[@]}" -d "code=$CODE" "$BASE/api/login")" = 200 ] || fail "login failed"
[ "$(status -X POST "${H[@]}" -d "code=$CODE" "$BASE/api/login")" = 401 ] || fail "login code was reusable"
CLUSTER="$(curl -s -b "$JAR" -H 'X-Androx: 1' "$BASE/api/cluster")"
NODE="$(echo "$CLUSTER" | python3 -c 'import json,sys; print(json.load(sys.stdin)["nodes"][0]["id"])')"
echo "cluster: $(echo "$CLUSTER" | cut -c1-160)"
STARTED="$(curl -s -b "$JAR" -X POST "${H[@]}" -d "node=$NODE&name=web&image=alpine&mem_mb=64" "$BASE/api/start")"
echo "$STARTED" | grep -q '"state":"RUNNING"' || fail "start failed: $STARTED"
WID="$(echo "$STARTED" | python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')"
curl -s -b "$JAR" -H 'X-Androx: 1' "$BASE/api/workloads?node=$NODE" | grep -q '"name":"web"' || fail "workload not listed"
[ "$(status -b "$JAR" -X POST "${H[@]}" -d "node=$NODE&id=$WID" "$BASE/api/stop")" = 200 ] || fail "stop failed"
curl -s -b "$JAR" -H 'X-Androx: 1' "$BASE/api/workloads?node=$NODE" | grep -q 'STOPPED' || fail "workload not stopped"
[ "$(status -b "$JAR" -X POST "${H[@]}" -d "" "$BASE/api/logout")" = 200 ] || fail "logout failed"
[ "$(status -b "$JAR" -H 'X-Androx: 1' "$BASE/api/cluster")" = 401 ] || fail "session survived logout"
curl -s "$BASE/app.js" | { command -v node >/dev/null && node --check /dev/stdin || cat >/dev/null; } || fail "app.js has a syntax error"
echo "WEB OK  (page, refusals, login, cluster, start/stop, logout)"

"$ADB" -s "$SERIAL" forward --remove tcp:8080 >/dev/null 2>&1 || true
rm -f "$JAR"
[ "${STOP:-0}" = 1 ] && "$ADB" -s "$SERIAL" emu kill >/dev/null || true
