#!/usr/bin/env bash
# Brings every topic branch, and then perf/integration, up to date with upstream.
# Nothing is pushed. Usage: fork/update.sh UPSTREAM_REMOTE UPSTREAM_BRANCH
set -euo pipefail
remote=$1 branch=$2
[ -z "$(git status --porcelain)" ] || { echo "There are uncommitted changes" >&2; exit 1; }
git config rerere.enabled true
# The local copy of the upstream branch only ever moves forward. This fetches it even if the clone is limited to some refs.
git fetch "$remote" "refs/heads/$branch:refs/heads/$branch"
upstream=$(git rev-parse "refs/heads/$branch")
topics=$(git for-each-ref --format='%(refname:short)' 'refs/heads/perf/*' | grep -v '^perf/integration')
here=$(git rev-parse --show-toplevel)
for topic in $topics perf/integration; do
    other=$(git for-each-ref --format='%(worktreepath)' "refs/heads/$topic")
    [ -z "$other" ] || [ "$other" = "$here" ] || { echo "$topic is checked out in $other: switch that to another branch first" >&2; exit 1; }
done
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
echo "Up to date with $(git log -1 --format='%h %cs' "$upstream"). Test before pushing, then:"
echo "git push FORK_REMOTE $branch perf/integration" $topics
