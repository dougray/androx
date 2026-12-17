#!/usr/bin/env bash
# Fail (exit 1) if the repo pulls in third-party dependencies (dugcanlift's no-dependency rule).
# Usage: scan-dependencies.sh [repo-dir]
set -uo pipefail
cd "${1:-.}"
out="$(git ls-files -co --exclude-standard | grep -E '(^|/)(pom\.xml|build\.gradle(\.kts)?|settings\.gradle(\.kts)?|package(-lock)?\.json|requirements\.txt|Cargo\.toml|go\.mod)$|\.jar$|(^|/)lib/')"
if [ -n "$out" ]; then echo "third-party dependency files:"; echo "$out"; exit 1; fi
exit 0
