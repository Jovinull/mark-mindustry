#!/usr/bin/env bash
# Builds the laboratory and runs one of its commands from a copy of its own, so that a later build cannot disturb a
# long run. usage: scripts/lab.sh <command> [argument]...   (see LabMain)
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
"$root/gradlew" -p "$root" --quiet :lab:installDist
version=$(git -C "$root" describe --always --dirty --abbrev=40 --exclude='*' 2>/dev/null || echo unknown-dirty)
copy=$root/lab/build/frozen/$version
if [[ $version == *-dirty ]]; then
  # Uncommitted code has no name of its own: the copy lasts only as long as the run.
  copy=$copy.$$
  trap 'rm -rf "$copy"' EXIT
fi
if [[ ! -d $copy ]]; then
  mkdir -p "$(dirname "$copy")"
  cp -r "$root/lab/build/install/lab" "$copy.part$$"
  mv "$copy.part$$" "$copy"
fi
"$copy/bin/lab" "$@"
