#!/usr/bin/env bash
# Runs the Android instrumented tests on the emulator that CI starts.
# Gradle output goes to a file, so CI can annotate compile errors, and the exit status is kept.
set -euo pipefail
cd "$(dirname "$0")/../apps/android"
status=0
./gradlew --no-daemon connectedDebugAndroidTest > ../../instrumented-output.txt 2>&1 || status=$?
tail -n 200 ../../instrumented-output.txt
exit "$status"
