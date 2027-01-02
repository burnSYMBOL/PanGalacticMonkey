#!/bin/bash
# Makes and signs the F-Droid catalog. The files that come out go in catalog/, and .github/workflows/catalog.yml puts
# them online together with the apps, which it takes from the releases.
#
# GitHub runs it after every release, through tools/catalog-auto.sh. Usage by hand:
#   tools/catalog.sh V3.3.0 folder-with-its-apks
# Needs F-Droid's own tool: uv tool install fdroidserver
# The catalog's key and its password stay in ~/.android. Losing them means everyone has to add the catalog again.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SITE=https://burnsymbol.github.io/PanGalacticMonkey
FILES=https://github.com/burnSYMBOL/PanGalacticMonkey/releases/download
KEY=~/.android/pangalacticmonkey-catalog.p12; PASS=~/.android/pangalacticmonkey-catalog.pass
command -v fdroid > /dev/null || { echo "F-Droid's tool is missing: uv tool install fdroidserver" >&2; exit 1; }
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
[ $# -ge 2 ] || { sed -n '2,9p' "$0"; exit 2; }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT; cd "$WORK"; mkdir -p repo metadata
if [ ! -f "$KEY" ]; then
  (umask 077; openssl rand -hex 24 > "$PASS")
  keytool -genkeypair -storetype PKCS12 -keystore "$KEY" -storepass:file "$PASS" -alias catalog -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=PanGalactic Monkey catalog"
  chmod 600 "$KEY"
fi
: > apks.txt
while [ $# -ge 2 ]; do
  for f in "$2"/*.apk; do
    cp -cp "$f" repo/ 2>/dev/null || cp -p "$f" repo/
    echo "$(shasum -a 256 "$f" | cut -d' ' -f1) $FILES/$1/$(basename "$f")" >> apks.txt
  done
  shift 2
done
cp "$ROOT/metadata/slim/en-US/images/icon.png" icon.png
(umask 077; cat > config.yml <<C
repo_url: $SITE/fdroid/repo
repo_name: PanGalactic Monkey
repo_description: "Web browsers for Fire TV and Android TV, and for phones and tablets: Slim, Chunky with Firefox extensions, and Hefty with Chrome extensions."
repo_icon: icon.png
archive_older: 0
keystore: $KEY
keystorepass: $(cat "$PASS")
keypass: $(cat "$PASS")
repo_keyalias: catalog
keydname: CN=PanGalactic Monkey catalog
sdk_path: $ANDROID_HOME
C
)
for e in slim chunky slim.mobile chunky.mobile hefty; do
  id=com.burnsymbol.pangalacticmonkey.$e
  mkdir -p "metadata/$id"; cp -R "$ROOT/metadata/$e/en-US" "metadata/$id/"
  # F-Droid's names for the same files.
  (cd "metadata/$id/en-US"; mv title.txt name.txt; mv short_description.txt summary.txt; mv full_description.txt description.txt; mv images/* .; rmdir images)
  cat > "metadata/$id.yml" <<M
Categories: [Internet]
License: $([ $e = hefty ] && echo BSD-3-Clause || echo GPL-3.0-only)
AuthorName: burnSYMBOL
WebSite: https://github.com/burnSYMBOL/PanGalacticMonkey
SourceCode: https://github.com/burnSYMBOL/PanGalacticMonkey
IssueTracker: https://github.com/burnSYMBOL/PanGalacticMonkey/issues
Changelog: https://github.com/burnSYMBOL/PanGalacticMonkey/releases
Name: $(cat "$ROOT/metadata/$e/en-US/title.txt")
CurrentVersionCode: $(ls "$ROOT/metadata/$e/en-US/changelogs" | sed 's/\.txt//' | sort -n | tail -1)
M
  # Only so that F-Droid's tool attaches each version's change notes. Nothing is built from this.
  echo "Builds:" >> "metadata/$id.yml"
  for n in $(ls "$ROOT/metadata/$e/en-US/changelogs" | sed 's/\.txt//' | sort -n); do
    printf '  - versionName: "%s"\n    versionCode: %s\n    commit: "%s"\n' "$n" "$n" "$n" >> "metadata/$id.yml"
  done
done
fdroid update --use-date-from-apk 2>&1 | grep -v "^20.*INFO" || true
[ -s repo/entry.jar ] && [ -s repo/index-v1.jar ] || { echo "No catalog came out" >&2; exit 1; }
OUT="$ROOT/catalog"; rm -rf "$OUT/repo"; mkdir -p "$OUT/repo"
(cd repo; find . -type f ! -name "*.apk" ! -path "./status/*" ! -name "index.xml" ! -name "index.html" ! -name "index.css" ! -name "index.png" | tar -cf - -T - | tar -xf - -C "$OUT/repo")
cp apks.txt "$OUT/apks.txt"
keytool -list -v -keystore "$KEY" -storepass:file "$PASS" -alias catalog | sed -n 's/^.*SHA256: //p' | head -1 | tr -d ': ' > "$OUT/fingerprint.txt"
echo "Catalog ready: $SITE/fdroid/repo?fingerprint=$(cat "$OUT/fingerprint.txt")"
