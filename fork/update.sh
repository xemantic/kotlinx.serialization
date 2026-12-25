#!/usr/bin/env bash
# Brings every topic branch, and then perf/integration, up to date with upstream.
# Nothing is pushed. Usage: fork/update.sh UPSTREAM_REMOTE UPSTREAM_BRANCH
set -euo pipefail
remote=$1 branch=$2
[ -z "$(git status --porcelain)" ] || { echo "There are uncommitted changes" >&2; exit 1; }
git config rerere.enabled true
git fetch "$remote" "$branch"
upstream=$(git rev-parse FETCH_HEAD)
topics=$(git for-each-ref --format='%(refname:short)' 'refs/heads/perf/*' | grep -v '^perf/integration')
merge() { # BRANCH WHAT NAME
    git merge-base --is-ancestor "$2" "$1" && return
    git switch -q "$1"
    git merge --no-ff -m "Merge $3 into $1" "$2" || {
        echo "Resolve the conflict of $3 in $1, commit it, and start again" >&2
        exit 1
    }
}
for topic in $topics; do merge "$topic" "$upstream" "upstream $branch"; done
merge perf/integration "$upstream" "upstream $branch"
for topic in $topics; do merge perf/integration "$topic" "$topic"; done
git switch -q perf/integration
echo "Up to date with $(git log -1 --format='%h %cs' "$upstream"). Test before pushing."
