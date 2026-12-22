#!/bin/sh
# Wakes the Claude session when there is work; costs no tokens while waiting (a plain shell loop).
#  - new in-app notes: feedback/*.json with "status": "new" in the private repo MShemur/libretube-feedback
#    (local clone: $FEEDBACK_DIR, default ../libretube-feedback next to this repo);
#  - code changes in the original LibreTube (remote "upstream", branch master) that were not looked at yet.
#    Translations (res/values-*, fastlane) are ignored. "Looked at" = refs/msh/upstream-seen, moved by
#    `git update-ref refs/msh/upstream-seen upstream/master` after merging or deciding to skip.
# Usage: sh tools/watch.sh [seconds between note checks, default 900 = 15 min] [seconds between upstream checks, default 86400]
# Checks right away, then every interval. Prints what it found and exits; Claude handles it and starts it again.
I=${1:-900}
U=${2:-86400}
next_up=0
R="$(cd "$(dirname "$0")/.." && pwd)"
F="${FEEDBACK_DIR:-$R/../libretube-feedback}"
export GIT_TERMINAL_PROMPT=0 GCM_INTERACTIVE=never
while true; do
  out=""
  if git -C "$F" fetch -q origin main 2>/dev/null; then
    new=""
    for f in $(git -C "$F" ls-tree --name-only origin/main feedback/ 2>/dev/null | grep '\.json$'); do
      git -C "$F" show "origin/main:$f" | grep -q '"status": *"new"' && new="$new $f"
    done
    [ -n "$new" ] && out="NEW:$new"
  else
    echo "warning: cannot fetch $F" >&2
  fi
  now=$(date +%s)
  if [ "$now" -lt "$next_up" ]; then :
  elif git -C "$R" fetch -q upstream master 2>/dev/null; then
    next_up=$((now + U))
    seen=$(git -C "$R" rev-parse -q --verify refs/msh/upstream-seen || git -C "$R" merge-base master upstream/master)
    n=$(git -C "$R" rev-list --count "$seen..upstream/master" -- . ':(exclude)app/src/main/res/values-*' ':(exclude)fastlane')
    [ "${n:-0}" -gt 0 ] && out="$out UPSTREAM: $n code commits ($seen..upstream/master)"
  else
    echo "warning: cannot fetch upstream" >&2
  fi
  if [ -n "$out" ]; then echo "$out"; exit 0; fi
  sleep "$I"
done
