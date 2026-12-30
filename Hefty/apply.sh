#!/bin/bash
# Turns a Chromium checkout (at chromium.commit) into Hefty. Usage: ./apply.sh path/to/chromium/src
set -euo pipefail; shopt -s nullglob
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${1:?usage: apply.sh path/to/chromium/src}"
count=0
for patch in "$ROOT"/patches/bare/*.patch "$ROOT"/patches/hefty/*.patch; do
  git apply --index --whitespace=nowarn "$patch" || { echo "[apply] FAILED: ${patch#"$ROOT"/}" >&2; exit 3; }
  count=$((count + 1))
done
python3 "$ROOT/ci/rename.py" .
# Hefty's icons (drawn by tools/make_icons.py) over Bare's.
cp -R "$ROOT/assets/overlay/." .
# uBlock Origin, exactly as its author published and signed it.
mkdir -p chrome/browser/resources/bare
cp "$ROOT"/assets/uBlockOrigin-*.crx chrome/browser/resources/bare/ublock_origin.crx
# Hefty's own extension, made from extension/ by tools/pack_extension.sh.
HELPER=$(sed -n 's/.*"version": "\(.*\)".*/\1/p' "$ROOT/extension/manifest.json")
grep -q "kHelperVersion\[\] = \"$HELPER\"" chrome/browser/extensions/bare_bundled_extensions_loader.cc || { echo "[apply] FAILED: the helper is version $HELPER, its loader wants another" >&2; exit 3; }
cp "$ROOT/assets/HeftyMonkey.crx" chrome/browser/resources/bare/hefty_monkey.crx
echo "[apply] $count patches applied"
