#!/usr/bin/env bash
# Fail (exit 1, file:line output) if files look like they hold secrets.
# Usage: scan-secrets.sh [repo-dir]
set -uo pipefail
cd "${1:-.}"
files="$(git ls-files -co --exclude-standard)"
[ -z "$files" ] && exit 0
out="$(printf '%s\n' "$files" | tr '\n' '\0' | xargs -0 grep -InE -e '-----BEGIN [A-Z ]*PRIVATE KEY-----' 2>/dev/null
       printf '%s\n' "$files" | tr '\n' '\0' | xargs -0 grep -InEi -e '(key|token|secret|passw(or)?d)[A-Za-z_]*[[:space:]]*[=:][[:space:]]*["'"'"']?[A-Za-z0-9+/=_-]{20,}' 2>/dev/null)"
if [ -n "$out" ]; then echo "$out"; exit 1; fi
exit 0
