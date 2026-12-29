#!/bin/bash
# Builds Slim for a release: the usual build, packed tighter by Squeeze.java, then signed again.
# Usage: tools/slim.sh out.apk   Needs JAVA_HOME (21) and ANDROID_HOME.
set -euo pipefail
cd "$(dirname "$0")/.."; OUT="${1:?usage: slim.sh out.apk}"; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
./gradlew -q :Slim:assembleRelease
cp Slim/build/outputs/apk/release/Slim-release.apk "$W/a.apk"; zip -qd "$W/a.apk" 'META-INF/*'
"$JAVA_HOME/bin/java" tools/Squeeze.java "$W/a.apk" "$W/b.apk"
T=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
"$T/zipalign" -f 4 "$W/b.apk" "$W/c.apk"
"$T/apksigner" sign --ks "${MONKEY_KEY:-$HOME/.android/debug.keystore}" --ks-pass "pass:${MONKEY_KEY_PASSWORD:-android}" \
  --v3-signing-enabled false --v4-signing-enabled false --out "$OUT" "$W/c.apk"
"$T/zipalign" -c 4 "$OUT"; "$T/apksigner" verify --min-sdk-version 21 "$OUT"
echo "$(stat -f%z "$OUT" 2>/dev/null || stat -c%s "$OUT") bytes: $OUT"
