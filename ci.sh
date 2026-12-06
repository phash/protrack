#!/usr/bin/env bash
# Single entry point for complete runs (also called by tb-ci).
#   ./ci.sh             everything except measurements
#   ./ci.sh fast        unit tests and lint only
#   ./ci.sh versions    version report against the registries (never fails)
#   ./ci.sh perf-smoke  measurement chain with dataset ci-small
# PROTRACK_CI_DRY_RUN=1 prints every command with prefix "+ " and executes nothing.
set -euo pipefail
cd "$(dirname "$0")"

dry=0
[ "${PROTRACK_CI_DRY_RUN:-}" = "1" ] && dry=1

# Runs one command line; the first failing command ends ci.sh with its exit code.
run() {
  if [ "$dry" -eq 1 ]; then
    echo "+ $1"
    return 0
  fi
  local rc=0
  eval "$1" || rc=$?
  [ "$rc" -eq 0 ] || exit "$rc"
}

# Runs one command line and ignores its exit code (subcommand versions is a report only).
report() {
  if [ "$dry" -eq 1 ]; then
    echo "+ $1"
    return 0
  fi
  eval "$1" || echo "ci.sh: report step failed, ignored: $1" >&2
}

web=0
[ -f web/package.json ] && web=1

case "${1:-}" in
  "")
    [ "$#" -eq 0 ] || { echo "usage: ci.sh [fast|versions|perf-smoke]" >&2; exit 2; }
    run "./gradlew check"
    run "bash tools/tests/run-all.sh"
    if [ "$web" -eq 1 ]; then
      run "pnpm --dir web install --frozen-lockfile"
      run "pnpm --dir web exec playwright install chromium"
      run "pnpm --dir web run ci"
    fi
    ;;
  fast)
    run "./gradlew test ktlintCheck"
    run "bash tools/tests/run-all.sh"
    if [ "$web" -eq 1 ]; then
      run "pnpm --dir web install --frozen-lockfile"
      run "pnpm --dir web run lint"
      run "pnpm --dir web run typecheck"
      run "pnpm --dir web run test"
    fi
    ;;
  versions)
    [ "$dry" -eq 1 ] || mkdir -p build/reports/versions
    report "tools/version-report.sh --catalog gradle/libs.versions.toml --out build/reports/versions/gradle.md"
    if [ "$web" -eq 1 ]; then
      report "pnpm --dir web outdated --format json > build/reports/versions/web.json"
    fi
    exit 0
    ;;
  perf-smoke)
    if [ "$dry" -eq 0 ] && [ ! -f perf/scripts/perf-smoke.sh ]; then
      echo "perf/scripts/perf-smoke.sh missing" >&2
      exit 1
    fi
    run "bash perf/scripts/perf-smoke.sh"
    ;;
  *)
    echo "usage: ci.sh [fast|versions|perf-smoke]" >&2
    exit 2
    ;;
esac
