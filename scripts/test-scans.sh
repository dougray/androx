#!/usr/bin/env bash
# Tests for the home-grown scans: dirty repos must fail, a clean repo must pass.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
fail=0

mkrepo() {
  d="$(mktemp -d)"
  git -C "$d" init -q
  echo "# clean project" > "$d/README.md"
  echo "$d"
}

expect() { # name expected_exit script repo
  "$here/$3" "$4" >/dev/null 2>&1
  code=$?
  if [ "$code" -eq "$2" ]; then echo "PASS $1"; else echo "FAIL $1: exit $code, wanted $2"; fail=1; fi
}

clean="$(mkrepo)"
for s in scan-secrets.sh scan-identifiers.sh scan-dependencies.sh; do
  expect "clean repo passes $s" 0 "$s" "$clean"
done

r="$(mkrepo)"; printf 'contact: %s%s%s\n' "someone" "@" "example.org" > "$r/notes.txt"
expect "email caught" 1 scan-identifiers.sh "$r"

r="$(mkrepo)"; printf 'server %s.%s.%s.%s\n' 203 0 113 7 > "$r/notes.txt"
expect "public ip caught" 1 scan-identifiers.sh "$r"

r="$(mkrepo)"; printf 'localhost is %s.%s.%s.%s\n' 127 0 0 1 > "$r/notes.txt"
expect "localhost ip allowed" 0 scan-identifiers.sh "$r"

r="$(mkrepo)"; printf 'mac %s:%s:%s:%s:%s:%s\n' aa bb cc dd ee ff > "$r/notes.txt"
expect "mac caught" 1 scan-identifiers.sh "$r"

r="$(mkrepo)"; printf 'host my-box.tail1234.%s\n' "ts.net" > "$r/notes.txt"
expect "tailnet name caught" 1 scan-identifiers.sh "$r"

r="$(mkrepo)"; printf -- '-----BEGIN %s KEY-----\n' "PRIVATE" > "$r/k.pem"
expect "private key caught" 1 scan-secrets.sh "$r"

r="$(mkrepo)"; printf 'api_%s = "%s"\n' "token" "abcdefghijklmnopqrstuvwxyz012345" > "$r/c.txt"
expect "token assignment caught" 1 scan-secrets.sh "$r"

r="$(mkrepo)"; touch "$r/build.gradle"
expect "gradle file caught" 1 scan-dependencies.sh "$r"

r="$(mkrepo)"; mkdir "$r/lib"; touch "$r/lib/x.jar"
expect "jar caught" 1 scan-dependencies.sh "$r"

exit $fail
