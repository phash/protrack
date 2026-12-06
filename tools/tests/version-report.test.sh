#!/usr/bin/env bash
# Test for tools/version-report.sh against the fixtures, without network and without Gradle.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
fx="$root/tools/tests/fixtures"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

fail() { echo "FAIL: $*"; exit 1; }

rc=0
"$root/tools/version-report.sh" --catalog "$fx/libs.versions.toml" --out "$TMP/r.md" \
  --metadata-dir "$fx/metadata" --resolved "$fx/resolved.txt" || rc=$?
[ "$rc" -eq 0 ] || fail "version-report exit code $rc, expected 0"

expect() { grep -qF -- "$1" "$TMP/r.md" || fail "report lacks line: $1"; }
expect "# Versionsbericht $(date +%F)"
expect "| Eintrag | Koordinate | Verwendet | Neueste stabile | Stand |"
expect "| kotlin-stdlib | org.jetbrains.kotlin:kotlin-stdlib | 2.4.21 | 2.5.0 | veraltet |"
expect "| archunit | com.tngtech.archunit:archunit | 1.5.1 | 1.5.1 | aktuell |"
expect "| postgresql | org.postgresql:postgresql | 42.7.14 (BOM) | 42.7.15 | veraltet |"
expect "| jackson-kotlin | tools.jackson.module:jackson-module-kotlin | – | – | nicht aufgelöst |"
expect "| ktlint | org.jlleitschuh.gradle.ktlint | 14.2.0 | – | nicht abrufbar |"
expect "## Von Hand zu prüfen"
expect "- jdk = 25"

rc=0
"$root/tools/version-report.sh" --catalog "$fx/libs.versions.toml" >/dev/null 2>&1 || rc=$?
[ "$rc" -eq 2 ] || fail "call without --out: exit code $rc, expected 2"

echo "ok version-report"
