#!/usr/bin/env bash
# Trains a policy, or continues an interrupted training.
# usage: scripts/train.sh <output> [name=value]...   for example: scripts/train.sh runs/cem generations=20 workers=4
exec "$(dirname "$0")/lab.sh" train "$@"
