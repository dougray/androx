#!/usr/bin/env bash
# Compile the Androx core with the JDK only.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/main
mkdir -p build/main
find core/src/main -name '*.java' > build/main-sources.txt
if [ -s build/main-sources.txt ]; then
  javac --release 17 -Xlint:all -Werror -d build/main @build/main-sources.txt
fi
