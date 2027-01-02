#!/bin/bash
# Makes the F-Droid catalog for the newest published release, all by itself. "After a release" runs it on GitHub.
# An app that only got a new number is taken from the release in which it last changed, as its hidden line there says:
# F-Droid goes by the number alone and would offer everyone an update that holds nothing new.
# Works on the owner's Mac too: tools/catalog-auto.sh, then commit catalog/ and push.
set -euo pipefail
cd "$(dirname "$0")/.."
R="${GITHUB_REPOSITORY:-burnSYMBOL/PanGalacticMonkey}"
tag=$(gh release view -R "$R" --json tagName -q .tagName)
[[ "$tag" =~ ^V[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "The newest release, $tag, isn't a version" >&2; exit 1; }
names=$(gh release view "$tag" -R "$R" --json assets -q '.assets[].name' | grep -E 'PanGalacticMonkey[0-9.]+\.apk$')
line=$(gh release view "$tag" -R "$R" --json body -q .body | sed -n 's/.*<!-- changed \(.*\) -->.*/\1/p' | head -1)
new="$(mktemp -d)"; trap 'rm -rf "$new"' EXIT
for f in $names; do
  n="${f%%PanGalacticMonkey*}"; v=$(tr ' ' '\n' <<< "$line" | sed -n "s/^$n=//p"); v="${v:-${tag#V}}"
  mkdir -p "$new/V$v"; echo "$n: from V$v"
  gh release download "V$v" -R "$R" -p "${n}PanGalacticMonkey$v.apk" -D "$new/V$v"
done
# The catalog shows a file's date as the day the version came out.
args=(); for d in "$new"/V*; do
  v=$(basename "$d"); touch -d "$(gh release view "$v" -R "$R" --json publishedAt -q .publishedAt)" "$d"/*.apk; args+=("$v" "$d")
done
was=$(cat catalog/fingerprint.txt)
bash tools/catalog.sh "${args[@]}"
# Another key would lock out everyone who has added the catalog.
[ "$(cat catalog/fingerprint.txt)" = "$was" ] || { echo "This is not the catalog's key" >&2; git checkout -q -- catalog; exit 1; }
[ "$(wc -l < catalog/apks.txt)" -eq "$(wc -w <<< "$names")" ] || { echo "An app is missing" >&2; exit 1; }
