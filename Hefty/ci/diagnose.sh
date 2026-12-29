#!/bin/bash
# Produce a compact failure summary for the log.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG="$ROOT/build.log"
KIND="$(cat "$ROOT/failure-kind" 2>/dev/null || echo unknown)"
SUMMARY="$ROOT/failure-summary.txt"

{
  echo "stage: ${STAGE:-?} arch: ${ARCH:-?} version: ${VERSION:-?}"
  echo "kind: $KIND"
  echo
  echo "=== last 120 log lines ==="
  tail -n 120 "$LOG" 2>/dev/null
  echo
  echo "=== first matching errors ==="
  grep -nE "FAILED:|error:|Error:|PATCH_FAILED|ninja: build stopped|No space left|Killed" "$LOG" 2>/dev/null | tail -n 60
} > "$SUMMARY"

cat "$SUMMARY"
