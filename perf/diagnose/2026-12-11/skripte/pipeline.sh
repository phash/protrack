#!/usr/bin/env bash
# Task 44 (G3 plan) on testbox, inside one tb-run slot: datasets, dataset protocol, EXPLAIN, 12 instrumented warm runs, cost probe.
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack-j2-clone
PR=$HOME/work/protrack-j2-probe
T=$HOME/work/protrack-j2-tools
D=$HOME/work/protrack-diagnose/2026-12-11
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$D"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "PIPELINE END rc=1"; exit 1; }

# Passive host sampler: /proc/pressure/io and the disk lines of nvme0n1 and dm-0 (Docker volumes) every second.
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

# Waits up to 3 h until only this slot runs and the CPU pressure (some avg10) is below 10 %.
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
(cd "$PR" && ./gradlew --no-daemon -q -I cost-probe.init.gradle :perf:classes) || fail "probe classes"

for suite in baseline runtime-b; do
  docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1 && fail "volume protrack-perf-$suite exists already"
done

# Step 1: rate on the probe volume, estimate, generation under timeout 12h (operating limit of the stage-0 plan), profile M container.
for suite in baseline runtime-b; do
  mark "rate probe $suite"
  docker volume rm protrack-perf-probe > /dev/null 2>&1 || true
  perf/scripts/db.sh up M probe || fail "db up probe"
  ./gradlew --no-daemon :perf:generateData -Psuite=$suite -Pdataset=ci-small > "$D/$suite-rate-probe.txt" 2>&1
  rc=$?
  perf/scripts/db.sh down M probe; docker volume rm protrack-perf-probe
  [ "$rc" -eq 0 ] || fail "rate probe $suite rc=$rc"
  rate=$(sed -n 's/^generated ci-small: .*, \([0-9]*\) work items\/s$/\1/p' "$D/$suite-rate-probe.txt")
  [ -n "$rate" ] || fail "no rate for $suite"
  est=$(( 1100000 / rate ))
  echo "estimate: $est s from $rate work items/s (ci-small)" > "$D/$suite-generate.txt"
  cat "$D/$suite-generate.txt"
  [ "$est" -le 43200 ] || fail "estimate above 12 h for $suite"
  mark "generate $suite"
  { echo "tb-status before generating ($suite, $(date -u +%FT%TZ)):"; tb-status; } >> "$D/$suite-generate.txt" 2>&1
  perf/scripts/db.sh up M $suite || fail "db up $suite"
  timeout 12h ./gradlew --no-daemon :perf:generateData -Psuite=$suite -Pdataset=arch-1m >> "$D/$suite-generate.txt" 2>&1
  rc=$?
  perf/scripts/db.sh down M $suite
  grep "^generated arch-1m" "$D/$suite-generate.txt"
  [ "$rc" -eq 0 ] || fail "generate $suite rc=$rc (124 = limit)"
done
docker volume ls | grep protrack

for suite in baseline runtime-b; do
  mark "dataset protocol before $suite"
  perf/scripts/diagnose.sh S $suite dataset-$suite-before -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$T"'/dataset-protocol.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt"' \
    || fail "dataset protocol $suite"
done

# Step 2: explain-all on S and M, each volume.
for profile in S M; do
  for suite in baseline runtime-b; do
    exclusive || fail "testbox not exclusive"
    mark "explain $profile $suite"
    perf/scripts/diagnose.sh $profile $suite explain-ist-$profile-$suite -- bash -c \
      'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/scripts/explain-all.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt"' \
      || fail "explain $profile $suite"
  done
done

# Step 3: three warm instrumented runs per profile and suite.
for profile in S M; do
  for suite in baseline runtime-b; do
    for run in 1 2 3; do
      exclusive || fail "testbox not exclusive"
      mark "load $profile $suite warm $run"
      perf/scripts/diagnose.sh --instrumented $profile $suite $profile-$suite-warm-$run -- bash -c \
        "./gradlew --no-daemon :perf:measure -Psuite=$suite -Pdataset=arch-1m -Pprofile=$profile -Pstate=warm -Prun=$run"' -PresultsRoot="$DIAGNOSE_DIR/results" -Plockdiag="$DIAGNOSE_DIR/$DIAGNOSE_LABEL-locks.tsv"' \
        || mark "load $profile $suite warm $run failed rc=$?"
    done
  done
done

# Step 4: costs without load on S, without instrumentation.
for suite in baseline runtime-b; do
  exclusive || fail "testbox not exclusive"
  mark "cost probe $suite"
  perf/scripts/diagnose.sh S $suite cost-S-$suite -- bash -c \
    "cd $PR && ./gradlew --no-daemon -I cost-probe.init.gradle :perf:costProbe -PprobeArgs=\"$suite \$DIAGNOSE_DIR/\$DIAGNOSE_LABEL\"" \
    || mark "cost probe $suite failed rc=$?"
done

for suite in baseline runtime-b; do
  mark "dataset protocol after $suite"
  perf/scripts/diagnose.sh S $suite dataset-$suite-after -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$T"'/dataset-protocol.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt"' \
    || mark "dataset protocol after $suite failed"
done
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format '{{.Names}} {{.Status}}' | grep protrack || echo "no protrack container"
echo "PIPELINE END rc=0"
