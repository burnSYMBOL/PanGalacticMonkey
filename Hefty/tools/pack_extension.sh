#!/bin/bash
# Packs Hefty's own helper, extension/, into assets/HeftyMonkey.crx. The key decides the extension's id, and people's saved
# passwords belong to that id, so it must stay the same: keep a copy of it, and never put it into the repository.
# Raise "version" in the manifest first, or installed copies keep the old one.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; KEY="${HEFTY_EXTENSION_KEY:-$HOME/.android/hefty-monkey-extension.pem}"
CHROME="${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}"
WORK="$(mktemp -d)"; trap 'rm -r "$WORK"' EXIT
cp -R "$ROOT/extension" "$WORK/ext"
[ -f "$KEY" ] || (umask 077; openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$KEY" 2>/dev/null)
"$CHROME" --user-data-dir="$WORK/profile" --pack-extension="$WORK/ext" --pack-extension-key="$KEY" --no-message-box >/dev/null 2>&1 || true
[ -s "$WORK/ext.crx" ] || { echo "Chrome didn't pack it" >&2; exit 1; }
cp "$WORK/ext.crx" "$ROOT/assets/HeftyMonkey.crx"
ID=$(openssl rsa -in "$KEY" -pubout -outform DER 2>/dev/null | openssl dgst -sha256 -hex | sed 's/.* //' | cut -c1-32 | tr '0-9a-f' 'a-p')
echo "$ID $(sed -n 's/.*"version": "\(.*\)".*/\1/p' "$ROOT/extension/manifest.json") $(wc -c < "$ROOT/assets/HeftyMonkey.crx") bytes"
