#!/usr/bin/env bash
# Control run on the NVMe copy of the volumes (decision E-G3-15, ADR 0002 Nachtrag 2026-12-14; not scored) on testbox, inside
# tb-run 'protrack:kontrolllauf-nvme (cachytop)', repository mirror ~/work/protrack at main. No change to code, budgets, tests or
# the profile. Same as the control run of task 62 (perf/diagnose/2026-12-14-kontrolllauf/skripte/kontrolllauf.sh), with two
# differences: before the lock, perf/scripts/messplatte.sh stage runtime-b copies the volume from the USB disk to the NVMe and runs
# fstrim /; at the end (also after an abort) perf/scripts/messplatte.sh release runtime-b copies it back.
# Steps with the testbox locked (decision E-G3-10): pg_test_fsync before, one warm run S runtime-b with the recordings of task 61,
# pg_test_fsync after. Afterwards without the lock: drop pg_stat_statements, check the settings, dataset protocol.
# The scripts lie outside the mirror (MeasureGuard refuses a working tree with changes).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack
OUT=$HOME/work/protrack-diagnose/kontrolllauf-nvme-2026-12-14
SK=$HOME/work/protrack-kontrolllauf-nvme-skripte
FSYNC_DIR=$HOME/work/protrack-kontrolllauf-nvme-fsync
TESTBOX_OWN_LABEL='protrack:kontrolllauf-nvme (cachytop)'
MIN_FREE_GB=5
suite=runtime-b
export PROTRACK_MIRROR=$C
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
staged=0
release_volume() { [ "$staged" -eq 1 ] || return 0; mark "release $suite"; perf/scripts/messplatte.sh release "$suite" && staged=0 || mark "RELEASE FAILED, volume stays on the NVMe"; perf/scripts/messplatte.sh status; }
fail() { mark "ABORT: $*"; rm -rf "$FSYNC_DIR"; release_volume; echo "KONTROLLLAUF END rc=1"; exit 1; }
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
perf/scripts/messplatte.sh status
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
[ -z "$(git status --porcelain)" ] || fail "mirror has changes"
[ -z "$(ls -A "$OUT")" ] || fail "output directory $OUT is not empty"
[ -e "$FSYNC_DIR" ] && fail "$FSYNC_DIR exists already"
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"
[ "$(findmnt -no SOURCE -T "$HOME/work")" = "$(findmnt -no SOURCE -T /var/lib/docker)" ] || fail "~/work and /var/lib/docker on different file systems"
docker image inspect "$image" > /dev/null 2>&1 || fail "image $image missing"
check_disk
./gradlew --no-daemon -q :perf:classes || fail "classes"

mark "stage $suite"
staged=1
perf/scripts/messplatte.sh stage "$suite" || fail "stage $suite"
perf/scripts/messplatte.sh status
check_disk

mark "lock"
lock_testbox || fail "testbox not locked"
mark "locked"
host_cpu > "$OUT/host-cpu.tsv" &
HOSTCPU=$!
trap 'kill $HOSTCPU 2> /dev/null; rm -rf "$FSYNC_DIR"; unlock_testbox; release_volume' EXIT
lost=0

check_disk
fsync_test vorher
if testbox_still_locked; then mark "lock held (fsync vorher)"; else mark "LOCK LOST during fsync vorher"; lost=1; tb-status; fi

check_disk
label=S-$suite-warm-1
docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-before.txt" 2>&1
mark "load S $suite warm 1"
bash "$SK/diagnose-mit-io.sh" --out="$OUT" S $suite $label -- bash "$SK/lauf-mit-statements.sh" $suite \
  || mark "load S $suite warm 1 failed rc=$?"
docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-after.txt" 2>&1
if testbox_still_locked; then mark "lock held ($suite)"; else mark "LOCK LOST during $suite"; lost=1; tb-status; fi

check_disk
fsync_test nachher
if testbox_still_locked; then mark "lock held (fsync nachher)"; else mark "LOCK LOST during fsync nachher"; lost=1; tb-status; fi
kill $HOSTCPU 2> /dev/null
unlock_testbox
trap - EXIT
mark "unlocked (lock lost: $lost)"

mark "after $suite"
perf/scripts/diagnose.sh --out="$OUT" S $suite after-$suite -- bash -c \
  'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -v ON_ERROR_STOP=1 -c "DROP EXTENSION IF EXISTS pg_stat_statements" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -At -c "SELECT string_agg(extname, '"','"' ORDER BY extname) FROM pg_extension" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -At -c "SELECT name, setting, source FROM pg_settings WHERE name IN ('"'track_wal_io_timing','track_io_timing','log_min_duration_statement','log_lock_waits','shared_preload_libraries'"')" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" bash -c "cat /var/lib/postgresql/18/docker/postgresql.auto.conf 2> /dev/null || cat \$PGDATA/postgresql.auto.conf" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-'"$suite"'-after.txt" 2>&1' \
  || mark "after $suite failed rc=$?"
release_volume
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "KONTROLLLAUF END rc=0"
