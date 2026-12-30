#!/bin/bash
# For the workflows: tells the owner something as an issue, which GitHub sends on by e-mail and to its phone app.
# Usage: tell.sh title text   Says the same thing only once while the issue is open.
set -euo pipefail
R="${GITHUB_REPOSITORY:?}"
gh issue list -R "$R" --state open --limit 100 --json title -q '.[].title' | grep -qxF -- "$1" && { echo "Already told: $1"; exit 0; }
gh issue create -R "$R" --title "$1" --body "$2" --assignee "${GITHUB_REPOSITORY_OWNER:?}"
