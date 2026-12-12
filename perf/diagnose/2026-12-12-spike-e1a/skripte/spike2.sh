#!/usr/bin/env bash
# Spike 2 (no parallel workers on the side tables, custom and generic plans of every read path) of the rebuild E-1a (G3 rebuild plan, task 52): SQL only, on a copy of the volume protrack-perf-baseline (arch-1m), profile S.
# The copy protrack-perf-spike is created here and removed at the end; the volume protrack-perf-baseline is only read.
# Runs inside tb-run 'protrack:spike2-e1a (cachytop)'; the testbox is locked with placeholder slots (decision E-G3-10).
set -uo pipefail
C=$HOME/work/protrack-k1
OUT=$HOME/work/protrack-diagnose/spike2-e1a
TESTBOX_OWN_LABEL='protrack:spike2-e1a (cachytop)'
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "SPIKE END rc=1"; exit 1; }
cd "$C" || fail "no clone"
# shellcheck source=perf/scripts/testbox-lock.sh
source perf/scripts/testbox-lock.sh
docker volume inspect protrack-perf-spike > /dev/null 2>&1 && fail "volume protrack-perf-spike exists already"
mark "copy volume"
docker volume create protrack-perf-spike > /dev/null || fail "volume create"
docker run --rm -v protrack-perf-baseline:/from:ro -v protrack-perf-spike:/to --entrypoint sh postgres:18.7 -c 'cp -a /from/. /to/' \
  || { docker volume rm protrack-perf-spike; fail "copy"; }
mark "lock"
lock_testbox || { docker volume rm protrack-perf-spike; fail "testbox not locked"; }
mark "spike"
perf/scripts/diagnose.sh --out="$OUT" S spike spike2-e1a -- bash -c \
  'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/diagnose/2026-12-12-spike-e1a/skripte/spike2.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1'
rc=$?
if testbox_still_locked; then mark "lock held until the end"; else mark "LOCK LOST during the spike"; tb-status; fi
unlock_testbox
mark "remove copy"
docker volume rm protrack-perf-spike > /dev/null || mark "volume rm failed"
mark "end rc=$rc"; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
echo "SPIKE END rc=$rc"
