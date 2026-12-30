#!/bin/bash
# Signs a Hefty app file. Usage: ./sign.sh dist/Hefty-arm-unsigned.apk [version]
# With a version, such as 3.4.0, the app gets that number. All editions share one, so a Hefty that didn't change
# comes out again under the new number, without the 12-hour build.
# The key makes updates install over earlier versions, so keep a copy of it. GitHub only has it if the owner added it as a secret, see docs/RELEASING.md.
set -euo pipefail
IN="${1:?usage: sign.sh app-unsigned.apk}"; OUT="${IN%-unsigned.apk}.apk"; [ "$IN" != "$OUT" ] || { echo "expected a name ending in -unsigned.apk" >&2; exit 2; }
KEY="${HEFTY_KEY:-$HOME/.android/debug.keystore}"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home)}"
TOOLS="$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/* | sort -V | tail -1)"
python3 "$(dirname "$0")/tools/smaller.py" "$IN" "$OUT.small" ${2:+"$2"}
"$TOOLS/zipalign" -P 16 -f 4 "$OUT.small" "$OUT.tmp"
"$TOOLS/apksigner" sign --ks "$KEY" --ks-pass "pass:${HEFTY_KEY_PASSWORD:-android}" --out "$OUT" "$OUT.tmp"
rm -f "$OUT.small" "$OUT.tmp" "$OUT.idsig"
"$TOOLS/apksigner" verify --print-certs "$OUT" | grep -m1 SHA-256
echo "Signed: $OUT"
