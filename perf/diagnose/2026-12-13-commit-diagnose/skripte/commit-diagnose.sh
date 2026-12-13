#!/usr/bin/env bash
# Commit diagnosis (rebuild plan E-1a, task 61, decision E-G3-12 variant A; not scored) on testbox, inside
# tb-run 'protrack:commit-diagnose (cachytop)', repository mirror ~/work/protrack at main (f8cd75c). No change to code, budgets, tests
# or the profile: the diagnosis settings are command line options of the diagnosis container only (docker-compose.commit-diagnose.yml).
# Everything with the testbox locked (decision E-G3-10, perf/scripts/testbox-lock.sh):
# 1. pg_test_fsync in the image postgres:18.7 against a temporary directory on the file system of /var/lib/docker (same device mapper
#    volume and disk as the data volumes, not inside a volume), before the runs; the test file is removed afterwards.
# 2. One warm run S baseline and one warm run S runtime-b as in task 60, step 5 (skripte/lauf-mit-statements.sh: pg_stat_statements
#    every 15 s, auto_explain from 200 ms, lock sampler), through skripte/diagnose-mit-io.sh (IO pressure, disk counters, pg_stat_wal,
#    pg_stat_io, pg_stat_checkpointer, wait events, checkpoint and slow statement log lines); /proc/stat of the host every second,
#    docker stats before and after each run.
# 3. pg_test_fsync again after the runs.
# 4. Afterwards, without the lock: drop the extension pg_stat_statements from the database postgres again (created by the instrumented
#    run) and write the dataset protocol after the runs.
# No volume is removed. The scripts lie outside the mirror (MeasureGuard refuses a working tree with changes); no file name in the
# output directory starts with the label of a later diagnose call (diagnose refuses existing <label>-* files).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack
OUT=$HOME/work/protrack-diagnose/commit-diagnose-2026-12-13
SK=$HOME/work/protrack-commit-diagnose-skripte
FSYNC_DIR=$HOME/work/protrack-commit-diagnose-fsync
TESTBOX_OWN_LABEL='protrack:commit-diagnose (cachytop)'
MIN_FREE_GB=5
export PROTRACK_MIRROR=$C
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; rm -rf "$FSYNC_DIR"; echo "COMMIT-DIAGNOSE END rc=1"; exit 1; }
free_gb() { df --output=avail -BG "$HOME" | tail -1 | tr -dc '0-9'; }
check_disk() { local f; f=$(free_gb); echo "free: ${f} GB"; [ "$f" -ge "$MIN_FREE_GB" ] || fail "only ${f} GB free (minimum ${MIN_FREE_GB} GB)"; }
cd "$C" || fail "no mirror"
# shellcheck source=perf/scripts/testbox-lock.sh
source perf/scripts/testbox-lock.sh
image="postgres:$(sed -n 's/^postgres-image = "\(.*\)"$/\1/p' gradle/libs.versions.toml)"

host_cpu() {
  printf "epoch_ms\tline\n"
  while true; do
    printf "%s\t%s\n" "$(date +%s%3N)" "$(head -1 /proc/stat)"
    sleep 1
  done
}

# pg_test_fsync as the invoking user in a fresh directory on the file system of the docker volumes; 5 s per test.
fsync_test() {
  local name=$1
  mark "pg_test_fsync $name"
  mkdir -p "$FSYNC_DIR"
  {
    echo "# $(date -u +%FT%TZ) image $image, directory $FSYNC_DIR"
    findmnt -no SOURCE,FSTYPE -T "$FSYNC_DIR"; findmnt -no SOURCE,FSTYPE -T /var/lib/docker
    docker run --rm --user "$(id -u):$(id -g)" -v "$FSYNC_DIR:/t" --entrypoint /usr/lib/postgresql/18/bin/pg_test_fsync "$image" \
      -f /t/pg_test_fsync.out -s 5
    local rc=$?
    echo "# end $(date -u +%FT%TZ) rc=$rc"
  } > "$OUT/pg-test-fsync-$name.txt" 2>&1
  rm -rf "$FSYNC_DIR"
}

mark "start"; tb-status; df -h ~ | tail -1; free -m | head -2
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
[ -z "$(git status --porcelain)" ] || fail "mirror has changes"
[ -z "$(ls -A "$OUT")" ] || fail "output directory $OUT is not empty"
[ -e "$FSYNC_DIR" ] && fail "$FSYNC_DIR exists already"
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
for suite in baseline runtime-b; do
  docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"
done
[ "$(findmnt -no SOURCE -T "$HOME/work")" = "$(findmnt -no SOURCE -T /var/lib/docker)" ] || fail "~/work and /var/lib/docker on different file systems"
docker image inspect "$image" > /dev/null 2>&1 || fail "image $image missing"
check_disk
./gradlew --no-daemon -q :perf:classes || fail "classes"

mark "lock"
lock_testbox || fail "testbox not locked"
mark "locked"
host_cpu > "$OUT/host-cpu.tsv" &
HOSTCPU=$!
trap 'kill $HOSTCPU 2> /dev/null; rm -rf "$FSYNC_DIR"; unlock_testbox' EXIT
lost=0

# Step 1: pg_test_fsync before the runs.
check_disk
fsync_test vorher
if testbox_still_locked; then mark "lock held (fsync vorher)"; else mark "LOCK LOST during fsync vorher"; lost=1; tb-status; fi

# Step 2: instrumented warm runs with the IO samplers.
for suite in baseline runtime-b; do
  check_disk
  label=S-$suite-warm-1
  docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-before.txt" 2>&1
  mark "load S $suite warm 1"
  bash "$SK/diagnose-mit-io.sh" --out="$OUT" S $suite $label -- bash "$SK/lauf-mit-statements.sh" $suite \
    || mark "load S $suite warm 1 failed rc=$?"
  docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-after.txt" 2>&1
  if testbox_still_locked; then mark "lock held ($suite)"; else mark "LOCK LOST during $suite"; lost=1; tb-status; fi
done

# Step 3: pg_test_fsync after the runs.
check_disk
fsync_test nachher
if testbox_still_locked; then mark "lock held (fsync nachher)"; else mark "LOCK LOST during fsync nachher"; lost=1; tb-status; fi
kill $HOSTCPU 2> /dev/null
unlock_testbox
trap - EXIT
mark "unlocked (lock lost: $lost)"

# Step 4: remove pg_stat_statements from the volumes again, dataset protocol after the runs (profile file only, no overlay).
for suite in baseline runtime-b; do
  mark "after $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite after-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -v ON_ERROR_STOP=1 -c "DROP EXTENSION IF EXISTS pg_stat_statements" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -At -c "SELECT string_agg(extname, '"','"' ORDER BY extname) FROM pg_extension" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -At -c "SELECT name, setting, source FROM pg_settings WHERE name IN ('"'track_wal_io_timing','track_io_timing','log_min_duration_statement','log_lock_waits'"')" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-'"$suite"'-after.txt" 2>&1' \
    || mark "after $suite failed rc=$?"
done
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "COMMIT-DIAGNOSE END rc=0"
