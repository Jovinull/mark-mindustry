#!/usr/bin/env bash
# Compares frozen policies on a fixed set of scenarios. The first policy is the reference.
# usage: scripts/evaluate.sh <output> <manifest> <policy>...   for example:
#        scripts/evaluate.sh runs/test experiments/test-1.json manual runs/cem/policies/best.json
# MINUTES of game time (30) and WORKERS (4) can be set in the environment.
set -euo pipefail
output=$1 manifest=$2
shift 2
exec "$(dirname "$0")/lab.sh" evaluate "$output" "$manifest" "${MINUTES:-30}" "${WORKERS:-4}" "$@"
