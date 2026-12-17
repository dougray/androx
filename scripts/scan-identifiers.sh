#!/usr/bin/env bash
# Fail (exit 1, file:line output) on emails, public IPv4s, MAC addresses and tailnet names.
# Allowed: 127.0.0.1, 0.0.0.0, noreply@anthropic.com, addresses at example.invalid.
# Usage: scan-identifiers.sh [repo-dir]
set -uo pipefail
cd "${1:-.}"
files="$(git ls-files -co --exclude-standard)"
[ -z "$files" ] && exit 0
list() { printf '%s\n' "$files" | tr '\n' '\0' | xargs -0 grep -InE "$@" 2>/dev/null; }
out="$({
  list -e '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}' | grep -vE 'noreply@anthropic\.com|@example\.invalid'
  list -e '([0-9]{1,3}\.){3}[0-9]{1,3}' | grep -vE '127\.0\.0\.1|0\.0\.0\.0'
  list -e '([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}'
  list -e '[A-Za-z0-9-]+\.ts\.net'
})"
if [ -n "$out" ]; then echo "$out"; exit 1; fi
exit 0
