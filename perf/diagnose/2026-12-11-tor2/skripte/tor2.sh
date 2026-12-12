#!/usr/bin/env bash
# Tor 2 (G3 plan, task 47 step 5): explain-all.sql at branch state spur/j3 (45 wording A + 46) on arch-1m, both volumes, profile S.
# V0017 is not yet applied to the volumes; the index is created before and dropped after explain-all, so the volume stays as it was.
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack-j3-tor2
OUT=$HOME/work/protrack-diagnose/tor2-2026-12-11
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "TOR2 END rc=1"; exit 1; }
# Waits up to 3 h until only this slot runs and the CPU pressure (some avg10) is below 10 %.
exclusive() {
  local start; start=$(date +%s)
  sleep 20
  while true; do
    local st n p
    st=$(tb-status 2>&1); n=$(grep -c "LÄUFT" <<< "$st"); p=$(awk '/^some/ { split($2, a, "="); print a[2] }' /proc/pressure/cpu)
    if [ "$n" -le 1 ] && awk -v v="$p" 'BEGIN { exit !(v < 10) }'; then
      echo "exclusive: $n running slot(s), cpu some avg10=$p"; echo "$st"; return 0
    fi
    if [ $(( $(date +%s) - start )) -ge 10800 ]; then echo "NOT EXCLUSIVE after 3 h"; return 1; fi
    echo "waiting $(date -u +%T): $n running slot(s), cpu some avg10=$p"; sleep 60
  done
}
cd "$C" || fail "no clone"
for suite in baseline runtime-b; do
  exclusive || fail "testbox not exclusive"
  mark "tor2 explain S $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite tor2-explain-S-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < app/src/main/resources/db/migration/workflow/V0017__workflow_item_definition_version_idx.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-index.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/scripts/explain-all.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1; rc=$?; docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -c "DROP INDEX IF EXISTS work_item_workflow_definition_version_idx" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-index.txt" 2>&1; exit $rc' \
    || mark "tor2 explain S $suite failed rc=$?"
done
mark "end"; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
echo "TOR2 END rc=0"
