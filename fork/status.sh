#!/usr/bin/env bash
# Tells what is missing in perf/integration, and what isn't pushed. Changes no branch.
# Usage: fork/status.sh UPSTREAM_REMOTE UPSTREAM_BRANCH FORK_REMOTE
set -euo pipefail
remote=$1 branch=$2 fork=$3
git fetch -q --no-tags "$remote" "refs/heads/$branch"
upstream=$(git rev-parse FETCH_HEAD)
published=$(git ls-remote --heads "$fork")
echo "Upstream $branch is at $(git log -1 --format='%h %cs' "$upstream")"
printf '%-36s %16s %16s  %s\n' branch "behind upstream" "not integrated" published
for topic in $(git for-each-ref --format='%(refname:short)' 'refs/heads/perf/*'); do
    case $topic in perf/integration-*) continue ;; esac # made for a release, not updated
    there=$(awk -v ref="refs/heads/$topic" '$2 == ref { print $1 }' <<< "$published")
    if [ -z "$there" ]; then state=no
    elif [ "$there" = "$(git rev-parse "$topic")" ]; then state=yes
    else state=different; fi
    printf '%-36s %16s %16s  %s\n' "$topic" "$(git rev-list --count "$topic..$upstream")" \
        "$(git rev-list --count "perf/integration..$topic")" "$state"
done
