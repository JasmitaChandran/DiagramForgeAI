#!/bin/sh
set -eu
cd "$(dirname "$0")"
action=$(basename "$0" .sh)
exec python3 scripts/cloud.py "$action" "$@"
