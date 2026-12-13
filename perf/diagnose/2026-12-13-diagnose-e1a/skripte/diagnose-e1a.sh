#!/usr/bin/env bash
# Diagnosis after the rebuild E-1a (rebuild plan E-1a, task 59; decision E-G3-6, addendum 2026-12-12; not scored) on testbox, inside
# tb-run 'protrack:diagnose-e1a (cachytop)', repository mirror ~/work/protrack at main.
# 1. Statistics state of the volumes baseline and runtime-b (skripte/stats-check.sql), read only, without the lock.
# 2. With the testbox locked (decision E-G3-10, perf/scripts/testbox-lock.sh): one warm run S baseline and one warm run S runtime-b
#    with perf/scripts/diagnose.sh --instrumented (pg_stat_statements, auto_explain from 200 ms, lock sampler), pg_stat_statements
#    every 15 s (skripte/lauf-mit-statements.sh), /proc/stat of the host every second, docker stats before and after each run.
# 3. Without the lock: drop the extension pg_stat_statements from the database postgres again (it was created by diagnose.sh, the
#    volumes stay otherwise as they are), dataset protocol and statistics state after the runs.
# No volume is removed. The scripts lie outside the mirror (MeasureGuard refuses a working tree with changes).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack
OUT=$HOME/work/protrack-diagnose/diagnose-e1a-2026-12-13
SK=$HOME/work/protrack-diagnose-e1a-skripte
TESTBOX_OWN_LABEL='protrack:diagnose-e1a (cachytop)'
MIN_FREE_GB=5
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "DIAGNOSE-E1A END rc=1"; exit 1; }
free_gb() { df --output=avail -BG "$HOME" | tail -1 | tr -dc '0-9'; }
check_disk() { local f; f=$(free_gb); echo "free: ${f} GB"; [ "$f" -ge "$MIN_FREE_GB" ] || fail "only ${f} GB free (minimum ${MIN_FREE_GB} GB)"; }
cd "$C" || fail "no mirror"
# shellcheck source=perf/scripts/testbox-lock.sh
source perf/scripts/testbox-lock.sh

host_cpu() {
  printf "epoch_ms\tline\n"
  while true; do
    printf "%s\t%s\n" "$(date +%s%3N)" "$(head -1 /proc/stat)"
    sleep 1
  done
}

mark "start"; tb-status; df -h ~ | tail -1; free -m | head -2
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
[ -z "$(git status --porcelain)" ] || fail "mirror has changes"
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
check_disk
./gradlew --no-daemon -q :perf:classes || fail "classes"

# Step 1: statistics state before.
for suite in baseline runtime-b; do
  docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"
  mark "stats check before $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite stats-$suite-before -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/stats-check.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1' \
    || fail "stats check $suite"
done

# Step 2: instrumented warm runs, testbox locked.
mark "lock"
lock_testbox || fail "testbox not locked"
host_cpu > "$OUT/host-cpu.tsv" &
HOSTCPU=$!
trap 'kill $HOSTCPU 2> /dev/null; unlock_testbox' EXIT
lost=0
for suite in baseline runtime-b; do
  check_disk
  label=S-$suite-warm-1
  docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-before.txt" 2>&1
  mark "load S $suite warm 1"
  perf/scripts/diagnose.sh --instrumented --out="$OUT" S $suite $label -- bash "$SK/lauf-mit-statements.sh" $suite \
    || mark "load S $suite warm 1 failed rc=$?"
  docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-after.txt" 2>&1
  if testbox_still_locked; then mark "lock held ($suite)"; else mark "LOCK LOST during $suite"; lost=1; tb-status; fi
done
kill $HOSTCPU 2> /dev/null
unlock_testbox
trap - EXIT
mark "unlocked (lock lost: $lost)"

# Step 3: remove pg_stat_statements from the volumes again, dataset protocol and statistics state after the runs.
for suite in baseline runtime-b; do
  mark "after $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite after-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -v ON_ERROR_STOP=1 -c "DROP EXTENSION IF EXISTS pg_stat_statements" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-'"$suite"'-after.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/stats-check.sql > "$DIAGNOSE_DIR/stats-'"$suite"'-after.txt" 2>&1' \
    || mark "after $suite failed rc=$?"
done
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "DIAGNOSE-E1A END rc=0"
