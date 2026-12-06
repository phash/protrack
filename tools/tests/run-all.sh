#!/usr/bin/env bash
# Runs every tools/tests/*.test.sh; exits 1 as soon as one fails.
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
for t in "$dir"/*.test.sh; do
  if ! bash "$t"; then
    echo "FAIL: $(basename "$t")"
    exit 1
  fi
done
