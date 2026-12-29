#!/bin/bash
# Builds Slim for a release: the usual build, then packed tighter and signed by Squeeze.java.
# Usage: tools/slim.sh out.apk   Needs JAVA_HOME (21) and ANDROID_HOME.
set -euo pipefail
cd "$(dirname "$0")/.."; OUT="${1:?usage: slim.sh out.apk}";
./gradlew -q :Slim:assembleRelease
T=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
"$JAVA_HOME/bin/java" -cp "$T/lib/apksigner.jar" tools/Squeeze.java Slim/build/outputs/apk/release/Slim-release.apk "$OUT" "${MONKEY_KEY:-$HOME/.android/debug.keystore}"
"$T/zipalign" -c 4 "$OUT"
"$T/apksigner" verify --min-sdk-version 21 "$OUT"
echo "$(stat -f%z "$OUT" 2>/dev/null || stat -c%s "$OUT") bytes: $OUT"
