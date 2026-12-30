#!/bin/bash
# Prints the complete args.gn for one processor. Usage: make-args.sh arm|arm64|x64 [small]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
case "${1:-}" in arm) DIGIT=0;; arm64) DIGIT=5;; x64) DIGIT=6;; *) echo "usage: $0 arm|arm64|x64 [small]" >&2; exit 2;; esac
value() { sed -n "s/^$1=//p" "$ROOT/VERSION"; }
MAJOR=$(value MAJOR); MINOR=$(value MINOR); PATCH=$(value PATCH); BUILD=$(value BUILD)
[ "$BUILD" -le 9 ] && [ "$PATCH" -le 99 ] && [ "$MINOR" -le 99 ] || { echo "VERSION numbers are too large" >&2; exit 2; }
sed "s/__TARGET_CPU__/$1/" "$ROOT/args.gn"
[ "$1" = arm ] && cat "$ROOT/args.arm.gn"
# Tables that only help to read crash reports: 31 MB. Left in on 32-bit, where they are small and a later step reads them.
[ "$1" = arm64 ] && printf '\nexclude_unwind_tables = true\n'
# Google's record of which code real browsing uses most, so the compiler makes that code fast and the rest small.
echo
echo "chrome_pgo_phase = 2"
echo "pgo_data_path = \"//chrome/build/pgo_profiles/hefty-$1.profdata\""
[ "${2:-}" = small ] && cat "$ROOT/args.small-machine.gn"
echo
echo "android_override_version_code = \"$(( 100000000 + MAJOR * 1000000 + MINOR * 10000 + PATCH * 100 + BUILD * 10 + DIGIT ))\""
echo "android_override_version_name = \"$MAJOR.$MINOR.$PATCH\""
