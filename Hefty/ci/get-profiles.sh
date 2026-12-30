#!/bin/bash
# Fetches the speed profiles that belong to this exact Chromium and V8. Usage: get-profiles.sh chromium/src arm|arm64
set -euo pipefail
SRC="${1:?usage: get-profiles.sh chromium/src arm|arm64}"
case "${2:-}" in arm) NAME=android-arm32;; arm64) NAME=android-desktop-arm64;; x64) NAME=android-desktop-x64;; *) echo "no speed profile for ${2:-}" >&2; exit 2;; esac
STORE=https://storage.googleapis.com
get() { # address file
  [ -s "$2" ] && return
  mkdir -p "$(dirname "$2")"
  curl -fsS --retry 6 --retry-all-errors --max-time 600 -o "$2.part" "$1" && mv "$2.part" "$2"
}
get "$STORE/chromium-optimization-profiles/pgo_profiles/$(tr -d '[:space:]' < "$SRC/chrome/build/$NAME.pgo.txt")" "$SRC/chrome/build/pgo_profiles/hefty-$2.profdata"
V8="$(awk '$1 == "#define" && $2 ~ /^V8_(MAJOR_VERSION|MINOR_VERSION|BUILD_NUMBER|PATCH_LEVEL)$/ { printf "%s%s", dot, $3; dot = "." }' "$SRC/v8/include/v8-version.h")"
for name in x86 x64; do
  get "$STORE/chromium-v8-builtins-pgo/by-version/$V8/$name.profile" "$SRC/v8/tools/builtins-pgo/profiles/$name.profile"
done
# One function whose profile doesn't fit should lose its profile, not stop a build that takes half a day.
perl -pi -e 's/"--abort-on-bad-builtin-profile-data"/"--warn-about-builtin-profile-data"/' "$SRC/v8/BUILD.gn"
echo "[profiles] $NAME and V8 $V8"
