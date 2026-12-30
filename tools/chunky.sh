#!/bin/bash
# Builds Chunky for a release: the usual build, then packed tighter and signed by Squeeze.java, which takes a few minutes.
# Usage: tools/chunky.sh folder version   Needs JAVA_HOME (21) and ANDROID_HOME.
set -euo pipefail
cd "$(dirname "$0")/.."; OUT="${1:?usage: chunky.sh folder version}"; N="ChunkyPanGalacticMonkey${2:?version}.apk"
./gradlew -q :Chunky:assembleRelease
T=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
FROM=Chunky/build/outputs/apk
pack() { "$JAVA_HOME/bin/java" -Xmx3g -cp "$T/lib/apksigner.jar" tools/Squeeze.java "${MONKEY_KEY:-$HOME/.android/debug.keystore}" 26 "$@"; }
# The engine is the same in the TV and the mobile app, so each pair is packed together.
for abi in "arm64-v8a ARM64" "armeabi-v7a ARM32"; do
  read -r in out <<< "$abi"
  pack $FROM/tv/release/Chunky-tv-$in-release.apk "$OUT/$out-$N" $FROM/mobile/release/Chunky-mobile-$in-release.apk "$OUT/Mobile-$out-$N"
done
for f in "$OUT"/*"$N"; do
  "$T/zipalign" -c 4 "$f"
  "$T/apksigner" verify --min-sdk-version 26 "$f"
  echo "$(stat -f%z "$f" 2>/dev/null || stat -c%s "$f") bytes: $f"
done
