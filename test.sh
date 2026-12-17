#!/usr/bin/env bash
# Build the core, compile the tests, run them with the home-made harness.
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
rm -rf build/test
mkdir -p build/test
find core/src/test -name '*.java' > build/test-sources.txt
javac --release 17 -Xlint:all -Werror -cp build/main -d build/test @build/test-sources.txt
java -cp build/main:build/test org.androx.testing.TestMain build/test
