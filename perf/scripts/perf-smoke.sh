#!/usr/bin/env bash
# Smoke test of the measurement chain with dataset ci-small (entry point of ./ci.sh perf-smoke).
set -euo pipefail
./gradlew :perf:integrationTest --tests "org.protrack.perf.PerfSmokeTest"
