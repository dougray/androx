#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright (C) 2026 dugcanlift
# Compile the Androx core with the JDK only.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/main
mkdir -p build/main
find core/src/main -name '*.java' > build/main-sources.txt
if [ -s build/main-sources.txt ]; then
  javac --release 17 -Xlint:all -Werror -d build/main @build/main-sources.txt
fi
