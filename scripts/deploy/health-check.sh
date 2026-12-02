#!/bin/sh

set -eu

. "$(dirname "$0")/common.sh"

echo "===== DevFlow Health Check ====="

wait_for_health
