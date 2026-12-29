#!/bin/bash
# One line that changes whenever anything Hefty does to Chromium's source changes.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
{ cat chromium.commit apply.sh ci/rename.py patches/*/*.patch; find assets -type f | LC_ALL=C sort | xargs cat; } | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1
