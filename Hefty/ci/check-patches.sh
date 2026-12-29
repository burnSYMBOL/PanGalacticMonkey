#!/bin/bash
# Proves, in about a minute and without a full 50 GB checkout, that every patch applies to this Chromium release.
# Usage: check-patches.sh work-folder (case-sensitive disk). Leaves the patched files in work-folder/tree.
set -euo pipefail; shopt -s nullglob
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mkdir -p "${1:?usage: check-patches.sh work-folder}"; cd "$1"
VERSION=$(tr -d '[:space:]' < "$ROOT/chromium.pin")
TREE="cache-$VERSION"; mkdir -p "$TREE"
# The files the patches expect to find: every file named, except those that a patch creates itself.
{ cat "$ROOT"/patches/bare/*.patch "$ROOT"/patches/hefty/*.patch | LC_ALL=C awk '
    /^diff --git a\// { path = $0; sub(/^diff --git a\//, "", path); sub(/ b\/.*/, "", path); check = 1; next }
    check { check = 0; if (!(path in seen)) { seen[path] = 1; if ($0 !~ /^new file/) print path } }
    /^rename to / { path = substr($0, 11); seen[path] = 1 }'
  echo chrome/VERSION; } | sort -u > named.txt
(cd "$TREE" && find . -type f | sed 's#^\./##') | sort > have.txt
comm -23 named.txt have.txt | sed 's#^\(.*\)$#url = "https://raw.githubusercontent.com/chromium/chromium/'"$VERSION"'/\1"\noutput = "\1"#' > get.cfg
[ ! -s get.cfg ] || (cd "$TREE" && curl -sS --fail --create-dirs --parallel --parallel-max 24 --retry 3 --max-time 60 -K ../get.cfg)
rm -rf tree; cp -R "$TREE" tree; cd tree
git init -q; git config core.fsmonitor false; git config user.name check; git config user.email check@localhost; git add -Af .; git commit -qm chromium
"$ROOT/apply.sh" .
