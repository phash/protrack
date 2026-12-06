#!/usr/bin/env bash
# Test for ci.sh: dry run prints the command sequence of each subcommand; unknown argument gives usage.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

fail() { echo "FAIL: $*"; exit 1; }

web=0
[ -f "$root/web/package.json" ] && web=1

check() { # <subcommand or empty> <expected lines...>
  local sub=$1; shift
  printf '%s\n' "$@" > "$TMP/expected"
  local rc=0
  PROTRACK_CI_DRY_RUN=1 "$root/ci.sh" $sub > "$TMP/actual" || rc=$?
  [ "$rc" -eq 0 ] || fail "ci.sh ${sub:-(none)} dry run: exit code $rc"
  diff -u "$TMP/expected" "$TMP/actual" || fail "ci.sh ${sub:-(none)} dry run: unexpected command sequence"
}

if [ "$web" -eq 1 ]; then
  check "" \
    "+ ./gradlew check" \
    "+ bash tools/tests/run-all.sh" \
    "+ pnpm --dir web install --frozen-lockfile" \
    "+ pnpm --dir web exec playwright install chromium" \
    "+ pnpm --dir web run ci"
  check fast \
    "+ ./gradlew test ktlintCheck" \
    "+ bash tools/tests/run-all.sh" \
    "+ pnpm --dir web install --frozen-lockfile" \
    "+ pnpm --dir web run lint" \
    "+ pnpm --dir web run typecheck" \
    "+ pnpm --dir web run test"
  check versions \
    "+ tools/version-report.sh --catalog gradle/libs.versions.toml --out build/reports/versions/gradle.md" \
    "+ pnpm --dir web outdated --format json > build/reports/versions/web.json"
else
  check "" \
    "+ ./gradlew check" \
    "+ bash tools/tests/run-all.sh"
  check fast \
    "+ ./gradlew test ktlintCheck" \
    "+ bash tools/tests/run-all.sh"
  check versions \
    "+ tools/version-report.sh --catalog gradle/libs.versions.toml --out build/reports/versions/gradle.md"
fi
check perf-smoke "+ bash perf/scripts/perf-smoke.sh"

# Without perf/scripts/perf-smoke.sh (until Aufgabe 13) the real run ends with a message and exit code 1.
if [ ! -f "$root/perf/scripts/perf-smoke.sh" ]; then
  rc=0
  "$root/ci.sh" perf-smoke > "$TMP/out" 2> "$TMP/err" || rc=$?
  [ "$rc" -eq 1 ] || fail "ci.sh perf-smoke without script: exit code $rc, expected 1"
  grep -qF "perf/scripts/perf-smoke.sh missing" "$TMP/err" "$TMP/out" || fail "ci.sh perf-smoke without script: message missing"
fi

rc=0
"$root/ci.sh" bogus > "$TMP/out" 2> "$TMP/err" || rc=$?
[ "$rc" -eq 2 ] || fail "ci.sh bogus: exit code $rc, expected 2"
grep -qF "usage: ci.sh [fast|versions|perf-smoke]" "$TMP/err" || fail "ci.sh bogus: usage missing on stderr"

echo "ok ci"
