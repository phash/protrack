#!/usr/bin/env bash
# Task 48 (G3 plan) on testbox, inside one tb-run slot: migrations + ANALYZE + dataset protocol, then 3 warm S baseline,
# 3 warm S runtime-b, 1 warm M baseline, without instrumentation (passive cpu.stat, /proc/pressure/cpu via diagnose.sh, host IO).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack-a48
T=$HOME/work/protrack-a48-tools
D=$HOME/work/protrack-diagnose/probelauf-$(date -u +%F)
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$D"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "PIPELINE END rc=1"; exit 1; }

host_io() {
  printf "epoch_ms\tline\n"
  while true; do
    now=$(date +%s%3N)
    while read -r l; do printf "%s\tio %s\n" "$now" "$l"; done < /proc/pressure/io
    grep -E " (nvme0n1|dm-0) " /proc/diskstats | while read -r l; do printf "%s\tdisk %s\n" "$now" "$l"; done
    sleep 1
  done
}
host_io > "$D/host-io.tsv" &
HOSTIO=$!
trap 'kill $HOSTIO 2>/dev/null' EXIT

exclusive() {
  local start; start=$(date +%s)
  sleep 20
  while true; do
    local st n p
    st=$(tb-status 2>&1); n=$(grep -c "LÄUFT" <<< "$st"); p=$(awk '/^some/ { split($2, a, "="); print a[2] }' /proc/pressure/cpu)
    if [ "$n" -le 1 ] && awk -v v="$p" 'BEGIN { exit !(v < 10) }'; then
      echo "exclusive: $n running slot(s), cpu some avg10=$p"; echo "$st"; free -m | head -2; return 0
    fi
    if [ $(( $(date +%s) - start )) -ge 10800 ]; then echo "NOT EXCLUSIVE after 3 h: $n slot(s), avg10=$p"; echo "$st"; return 1; fi
    echo "waiting $(date -u +%T): $n running slot(s), cpu some avg10=$p"; sleep 60
  done
}

mark "start"; tb-status; df -h ~ | tail -1; free -m | head -2; docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
cd "$C" || fail "no clone"
git log --oneline -1; git status --porcelain | head
./gradlew --no-daemon -q :perf:classes || fail "classes"
CP=$(./gradlew --no-daemon -q -I "$T/classpath.init.gradle" :app:printRuntimeClasspath | sed -n 's/^CP=//p')
[ -n "$CP" ] || fail "no classpath"

# Step 1: migrations, ANALYZE, dataset protocol per volume.
for suite in baseline runtime-b; do
  docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 || fail "volume protrack-perf-$suite missing"
  mark "migrate $suite"
  perf/scripts/diagnose.sh --out="$D" S $suite migrate-$suite -- bash -c \
    'java -cp "'"$CP"'" '"$T"'/Migrate.java > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1 && docker exec "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -c "ANALYZE" >> "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$T"'/dataset-protocol.sql > "$DIAGNOSE_DIR/dataset-$DIAGNOSE_LABEL.txt"' \
    || fail "migrate $suite"
  cat "$D/migrate-$suite.txt"
done

# Step 2: warm runs without instrumentation.
run_load() {
  local profile=$1 suite=$2 run=$3
  exclusive || fail "testbox not exclusive"
  mark "load $profile $suite warm $run"
  perf/scripts/diagnose.sh --out="$D" $profile $suite $profile-$suite-warm-$run -- bash -c \
    "./gradlew --no-daemon :perf:measure -Psuite=$suite -Pdataset=arch-1m -Pprofile=$profile -Pstate=warm -Prun=$run"' -PresultsRoot="$DIAGNOSE_DIR/results"' \
    || mark "load $profile $suite warm $run failed rc=$?"
}
for run in 1 2 3; do run_load S baseline $run; done
for run in 1 2 3; do run_load S runtime-b $run; done
run_load M baseline 1

for suite in baseline runtime-b; do
  mark "dataset protocol after $suite"
  perf/scripts/diagnose.sh --out="$D" S $suite dataset-$suite-after -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$T"'/dataset-protocol.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt"' \
    || mark "dataset protocol after $suite failed"
done
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format '{{.Names}} {{.Status}}' | grep protrack || echo "no protrack container"
echo "PIPELINE END rc=0"
