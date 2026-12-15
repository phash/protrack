#!/usr/bin/env bash
# Control run on the new measurement computer manuelcachyPC (decision E-G3-17, ADR 0002 Nachtrag 2026-12-15; not scored).
# Same steps as the control run of task 62 (perf/diagnose/2026-12-14-kontrolllauf/skripte/kontrolllauf.sh), adapted:
# - no tb-run and no testbox lock (E-G3-10): manuelcachyPC is a single-user computer. Instead the run starts only when no other
#   container runs and the CPU pressure of the host (some avg10) is below 5 %; the pressure is recorded every second, and the
#   run counts as invalid when another container appears or when some avg10 outside the project containers exceeds 10 %.
# - no messplatte.sh: the volumes protrack-perf-* lie in /var/lib/docker on the Samsung 990 EVO (btrfs, nvme1n1).
# - the disk is found below a btrfs partition (skripte/diagnose-mit-io.sh), the analysis reads the disk name from <label>-devices.txt.
# Steps: pg_test_fsync before, one warm run S runtime-b with the recordings of task 61, pg_test_fsync after; afterwards drop
# pg_stat_statements, check the settings, dataset protocol. No volume is removed.
# Call (from a copy of this folder outside the mirror, MeasureGuard refuses a working tree with changes):
#   bash ~/claude/protrack-kontrolllauf-skripte/kontrolllauf.sh > ~/claude/protrack-kontrolllauf-lauf.log 2>&1
set -uo pipefail
[ -d "$HOME/.local/jdks/temurin-25" ] && export JAVA_HOME=$HOME/.local/jdks/temurin-25 && export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/claude/protrack
OUT=$HOME/claude/protrack-diagnose/kontrolllauf-manuelcachypc-$(date -u +%F)
SK=$(cd "$(dirname "$0")" && pwd)
FSYNC_VOLUME=pt-kontrolllauf-fsync
MIN_FREE_GB=20
MAX_START_PRESSURE=5
suite=runtime-b
export PROTRACK_MIRROR=$C
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
cleanup_fsync() { docker volume rm "$FSYNC_VOLUME" > /dev/null 2>&1 || true; }
fail() { mark "ABORT: $*"; cleanup_fsync; echo "KONTROLLLAUF END rc=1"; exit 1; }
free_gb() { df --output=avail -BG "$HOME" | tail -1 | tr -dc '0-9'; }
check_disk() { local f; f=$(free_gb); echo "free: ${f} GB"; [ "$f" -ge "$MIN_FREE_GB" ] || fail "only ${f} GB free (minimum ${MIN_FREE_GB} GB)"; }
cpu_some10() { sed -n 's/^some avg10=\([0-9.]*\).*/\1/p' /proc/pressure/cpu; }
foreign_containers() { docker ps --format '{{.Names}}' | grep -v '^protrack-perf' || true; }
cd "$C" || fail "no mirror"
image="postgres:$(sed -n 's/^postgres-image = "\(.*\)"$/\1/p' gradle/libs.versions.toml)"

host_cpu() {
  printf "epoch_ms\tline\n"
  while true; do
    printf "%s\t%s\n" "$(date +%s%3N)" "$(head -1 /proc/stat)"
    sleep 1
  done
}
# Foreign load watch: every 10 s the foreign containers and the top processes by CPU, for the validity check afterwards.
foreign_watch() {
  while true; do
    echo "## $(date -u +%FT%TZ) cpu $(head -1 /proc/pressure/cpu)"
    echo "containers: $(foreign_containers | tr '\n' ' ')"
    ps -eo pcpu,comm --sort=-pcpu | head -6
    sleep 10
  done
}

fsync_test() {
  local name=$1
  mark "pg_test_fsync $name"
  {
    echo "# $(date -u +%FT%TZ) image $image, docker volume $FSYNC_VOLUME on $(findmnt -no SOURCE,FSTYPE -T /var/lib/docker)"
    docker volume create "$FSYNC_VOLUME" > /dev/null
    docker run --rm -v "$FSYNC_VOLUME:/t" --entrypoint /usr/lib/postgresql/18/bin/pg_test_fsync "$image" -f /t/pg_test_fsync.out -s 5
    local rc=$?
    echo "# end $(date -u +%FT%TZ) rc=$rc"
  } > "$OUT/pg-test-fsync-$name.txt" 2>&1
  cleanup_fsync
}

mark "start"; hostname; uname -r; df -h ~ | tail -1; free -m | head -2
cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2> /dev/null || true
powerprofilesctl get 2> /dev/null || true
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
[ -z "$(git status --porcelain)" ] || fail "mirror has changes"
[ -z "$(ls -A "$OUT")" ] || fail "output directory $OUT is not empty"
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
[ -z "$(foreign_containers)" ] || fail "other containers run: $(foreign_containers | tr '\n' ' ')"
docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"
docker image inspect "$image" > /dev/null 2>&1 || fail "image $image missing"
check_disk
./gradlew --no-daemon -q :perf:classes || fail "classes"

mark "wait for a quiet host (cpu some avg10 < ${MAX_START_PRESSURE} %)"
for _ in $(seq 1 60); do
  p=$(cpu_some10)
  awk -v p="$p" -v m="$MAX_START_PRESSURE" 'BEGIN { exit !(p < m) }' && break
  sleep 10
done
p=$(cpu_some10)
awk -v p="$p" -v m="$MAX_START_PRESSURE" 'BEGIN { exit !(p < m) }' || fail "host not quiet after 10 min (some avg10 $p %)"
mark "quiet (some avg10 $p %)"
host_cpu > "$OUT/host-cpu.tsv" &
HOSTCPU=$!
foreign_watch > "$OUT/fremdlast.txt" &
WATCH=$!
trap 'kill $HOSTCPU $WATCH 2> /dev/null; cleanup_fsync' EXIT

check_disk
fsync_test vorher

check_disk
label=S-$suite-warm-1
docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-before.txt" 2>&1
mark "load S $suite warm 1"
bash "$SK/diagnose-mit-io.sh" --out="$OUT" S $suite $label -- bash "$SK/lauf-mit-statements.sh" $suite \
  || mark "load S $suite warm 1 failed rc=$?"
docker stats --no-stream --format '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' > "$OUT/docker-stats-$label-after.txt" 2>&1
[ -z "$(foreign_containers)" ] && mark "no foreign container ($suite)" || mark "FOREIGN CONTAINER during $suite: $(foreign_containers | tr '\n' ' ')"

check_disk
fsync_test nachher
kill $HOSTCPU $WATCH 2> /dev/null
trap - EXIT

mark "after $suite"
perf/scripts/diagnose.sh --out="$OUT" S $suite after-$suite -- bash -c \
  'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -v ON_ERROR_STOP=1 -c "DROP EXTENSION IF EXISTS pg_stat_statements" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -At -c "SELECT string_agg(extname, '"','"' ORDER BY extname) FROM pg_extension" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -At -c "SELECT name, setting, source FROM pg_settings WHERE name IN ('"'track_wal_io_timing','track_io_timing','log_min_duration_statement','log_lock_waits','shared_preload_libraries'"')" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" bash -c "cat /var/lib/postgresql/18/docker/postgresql.auto.conf 2> /dev/null || cat \$PGDATA/postgresql.auto.conf" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-drop-extension.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-'"$suite"'-after.txt" 2>&1' \
  || mark "after $suite failed rc=$?"
mark "analysis"
python3 -I "$SK/stau-und-drosselung.py" "$OUT" "$label" > "$OUT/stau-und-drosselung.txt" 2>&1 || mark "stau-und-drosselung failed"
mark "end"; df -h ~ | tail -1; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "KONTROLLLAUF END rc=0"
