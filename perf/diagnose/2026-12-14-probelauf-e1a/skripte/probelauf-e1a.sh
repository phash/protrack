#!/usr/bin/env bash
# Trial run after the rebuild E-1a (G3 plan task 48, repetition, gate 3; released by E-G3-13 after the control run, task 62; not
# scored) on testbox, inside tb-run 'protrack:probelauf-e1a (cachytop)', repository mirror ~/work/protrack at main. No change to
# code, budgets, tests or profiles. Flow as perf/diagnose/2026-12-12-probelauf/skripte/probelauf.sh, with two differences:
# - the testbox is locked (decision E-G3-10, perf/scripts/testbox-lock.sh) for all load runs, not only checked at the start;
#   after each run testbox_still_locked and the tb-status samples of the run are checked. A run with a foreign slot (or one that
#   fails) is invalid and repeated (at most two repetitions per run), each attempt with its own label and results directory;
# - each run records light host counters every second (skripte/lauf.sh: pressure, /proc/stat, disk counters, Dirty/Writeback,
#   io of the PostgreSQL cgroup), without any PostgreSQL diagnosis setting.
# 1. Without the lock: pending migrations (Migrate.java), ANALYZE and dataset protocol on protrack-perf-baseline and -runtime-b.
# 2. With the lock: three warm runs S baseline, three warm runs S runtime-b, one warm run M baseline, each through
#    perf/scripts/diagnose.sh without --instrumented (cpu.stat, /proc/pressure/cpu, tb-status every 60 s).
# 3. Without the lock: dataset protocol after the runs.
# Stops below 8 GB free. No volume is removed. The scripts lie outside the mirror (MeasureGuard refuses a working tree with changes).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack
OUT=$HOME/work/protrack-diagnose/probelauf-e1a-2026-12-14
SK=$HOME/work/protrack-probelauf-e1a-skripte
TESTBOX_OWN_LABEL='protrack:probelauf-e1a (cachytop)'
MIN_FREE_GB=8
MAX_ATTEMPTS=3
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "PROBELAUF END rc=1"; exit 1; }
free_gb() { df --output=avail -BG "$HOME" | tail -1 | tr -dc '0-9'; }
check_disk() { local f; f=$(free_gb); echo "free: ${f} GB"; [ "$f" -ge "$MIN_FREE_GB" ] || fail "only ${f} GB free (minimum ${MIN_FREE_GB} GB)"; }
cd "$C" || fail "no mirror"
# shellcheck source=perf/scripts/testbox-lock.sh
source perf/scripts/testbox-lock.sh

mark "start"; tb-status; df -h ~ | tail -1; free -m | head -2
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
[ -z "$(git status --porcelain)" ] || fail "mirror has changes"
[ -z "$(ls -A "$OUT")" ] || fail "output directory $OUT is not empty"
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
for suite in baseline runtime-b; do docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"; done
docker image inspect "postgres:$(sed -n 's/^postgres-image = "\(.*\)"$/\1/p' gradle/libs.versions.toml)" > /dev/null 2>&1 || fail "postgres image missing"
check_disk
./gradlew --no-daemon -q :perf:classes || fail "classes"
CP=$(./gradlew --no-daemon -q -I "$SK/classpath.init.gradle" :app:printRuntimeClasspath | sed -n 's/^CP=//p')
[ -n "$CP" ] || fail "no classpath"

# Step 1: migrations, ANALYZE, dataset protocol per volume (no load, without the lock).
for suite in baseline runtime-b; do
  check_disk
  mark "migrate $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite migrate-$suite -- bash -c \
    'java -cp "'"$CP"'" '"$SK"'/Migrate.java > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1 && docker exec "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -c "ANALYZE" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-$DIAGNOSE_LABEL.txt" 2>&1' \
    || fail "migrate $suite"
  cat "$OUT/migrate-$suite.txt"
done

# Step 2: warm runs with the lock.
mark "lock"
lock_testbox || fail "testbox not locked"
mark "locked"
trap 'unlock_testbox' EXIT

# Foreign running slots in the tb-status samples of one run (neither own label nor placeholder).
foreign_in_samples() {
  grep "LÄUFT" "$1" 2> /dev/null | grep -vF " $TESTBOX_LOCK_LABEL " | grep -vcF " $TESTBOX_OWN_LABEL" || true
}

run_load() {
  local profile=$1 suite=$2 run=$3 attempt label rc foreign
  for attempt in $(seq 1 "$MAX_ATTEMPTS"); do
    label=$profile-$suite-warm-$run
    [ "$attempt" -gt 1 ] && label=$label-wdh$((attempt - 1))
    check_disk
    if ! testbox_still_locked; then
      mark "lock not complete before $label, locking again"; tb-status
      unlock_testbox; lock_testbox || fail "testbox not locked again"
    fi
    mark "load $label"
    rc=0
    perf/scripts/diagnose.sh --out="$OUT" "$profile" "$suite" "$label" -- bash "$SK/lauf.sh" "$profile" "$suite" "$run" "$OUT/results/$label" \
      || rc=$?
    foreign=$(foreign_in_samples "$OUT/$label-tb-status.txt")
    if [ "$rc" -eq 0 ] && [ "$foreign" -eq 0 ] && testbox_still_locked; then
      mark "VALID $label (lock held, no foreign slot in the samples)"; return 0
    fi
    mark "INVALID $label: rc=$rc, foreign slot samples=$foreign"; tb-status
  done
  mark "NO VALID RUN for $profile $suite $run after $MAX_ATTEMPTS attempts"
}
for run in 1 2 3; do run_load S baseline $run; done
for run in 1 2 3; do run_load S runtime-b $run; done
run_load M baseline 1
unlock_testbox
trap - EXIT
mark "unlocked"

# Step 3: dataset protocol after the runs (read only, without the lock).
for suite in baseline runtime-b; do
  mark "dataset protocol after $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite after-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-'"$suite"'-after.txt" 2>&1' \
    || mark "dataset protocol after $suite failed"
done
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format '{{.Names}}' | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "PROBELAUF END rc=0"
