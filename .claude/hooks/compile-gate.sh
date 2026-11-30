#!/bin/sh
# Stop hook: a turn can't end with code that doesn't compile.
# Compiles main and test sources only; tests are left to /verify, because a deliberately red test is a
# normal step in test-first work. Exit 2 keeps Claude working and shows it the compiler output.
# Builds from clean: an incremental build can skip unchanged test sources that no longer compile
# against changed main code, and report success.

cd "$CLAUDE_PROJECT_DIR" || exit 0
if ! out=$(./mvnw -q -B clean test-compile 2>&1); then
  echo "Compilation failed. Fix it before finishing:" >&2
  echo "$out" | tail -40 >&2
  exit 2
fi
exit 0
