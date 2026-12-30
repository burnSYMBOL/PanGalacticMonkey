#!/bin/bash
# Builds Hefty from nothing on one Linux machine: Ubuntu 22.04 or 24.04, Intel/AMD (x86-64),
# at least 32 GB of memory and 150 GB of free disk. Safe to run again: it carries on where it stopped.
#
#   ./build.sh arm          for Fire TV (32-bit; what every Fire TV stick needs)
#   ./build.sh arm64        for phones and the Mac emulator
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ARCH="${1:-arm}"
WORK="${HEFTY_WORK:-$ROOT/chromium}"
SRC="$WORK/src"
OUT="$SRC/out/Hefty-$ARCH"
COMMIT="$(tr -d '[:space:]' < "$ROOT/chromium.commit")"

[ "$(uname -s)-$(uname -m)" = Linux-x86_64 ] || { echo "Chromium for Android can only be built on 64-bit Intel/AMD Linux." >&2; exit 2; }
MEMORY=$(( $(sed -n 's/^MemTotal: *\([0-9]*\).*/\1/p' /proc/meminfo) / 1024 / 1024 ))
SMALL=""; [ "$MEMORY" -ge 30 ] || { SMALL=small; echo "Only $MEMORY GB of memory: using the lighter settings."; }
"$ROOT/ci/make-args.sh" "$ARCH" $SMALL > /dev/null

mkdir -p "$WORK"; cd "$WORK"
[ -d depot_tools ] || git clone --depth 1 https://chromium.googlesource.com/chromium/tools/depot_tools.git
export PATH="$WORK/depot_tools:$PATH" DEPOT_TOOLS_METRICS=0
cat > .gclient <<G
solutions = [{ "name": "src", "url": "https://chromium.googlesource.com/chromium/src.git", "managed": False, "custom_deps": {}, "custom_vars": {} }]
target_os = ["android"]
G
WANT="$("$ROOT/ci/fingerprint.sh")"
if [ "$(cat .hefty-state 2>/dev/null)" != "$WANT" ]; then
  if [ ! -d src/.git ]; then git init -q src; git -C src remote add origin https://chromium.googlesource.com/chromium/src.git; fi
  git -C src cat-file -e "$COMMIT^{commit}" 2>/dev/null || git -C src fetch --depth 1 origin "$COMMIT"
  git -C src rev-parse -q --verify HEAD > /dev/null && git -C src reset -q --hard
  git -C src checkout -q -f "$COMMIT"
  gclient sync -D --force --reset --no-history --nohooks
  sudo ./src/build/install-build-deps.sh --android --no-prompt
  gclient runhooks
  git -C src clean -fdq chrome components ui third_party/bare_zxing 2>/dev/null || true
  "$ROOT/apply.sh" "$SRC"
  echo "$WANT" > .hefty-state
fi
mkdir -p "$OUT"
"$ROOT/ci/make-args.sh" "$ARCH" $SMALL > "$OUT/args.gn"
"$ROOT/ci/get-profiles.sh" "$SRC" "$ARCH"
cd "$SRC"
gn gen "$OUT"
autoninja -C "$OUT" chrome_public_apk
mkdir -p "$ROOT/dist"
cp "$OUT/apks/ChromePublic.apk" "$ROOT/dist/Hefty-$ARCH-unsigned.apk"
echo "Built $ROOT/dist/Hefty-$ARCH-unsigned.apk. Copy it to the Mac and run ./sign.sh on it."
