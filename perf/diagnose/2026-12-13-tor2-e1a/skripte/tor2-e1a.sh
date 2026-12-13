#!/usr/bin/env bash
# Tor 2 after the rebuild E-1a (G3 rebuild plan, task 58) on testbox, inside tb-run 'protrack:tor2-e1a (cachytop)', repository
# mirror ~/work/protrack at main (merge of spur/k1).
# Step 2: removes the volumes protrack-perf-baseline, -runtime-a and -runtime-b (decision E-G3-3, addendum 2026-12-12: they no longer
#         match the schema) and generates them again as in perf/diagnose/2026-12-11/skripte/pipeline.sh (rate probe with ci-small on
#         the volume protrack-perf-probe, removed afterwards, then arch-1m, profile M), dataset protocol per volume.
# Step 3: explain-all.sql on profile S, volumes baseline and runtime-b, plus board.load without a server-side prepared statement
#         (skripte/board-unprepared.sql), with the testbox locked by placeholder slots (decision E-G3-10, perf/scripts/testbox-lock.sh).
# No other volume is touched; the three new volumes stay (tasks 59 and the next trial run).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack
OUT=$HOME/work/protrack-diagnose/tor2-e1a-2026-12-13
# The scripts lie outside the mirror: generateData of runtime-a and runtime-b refuses a working tree with changes (MeasureGuard), and
# the scripts are committed only together with the finding. Copy of perf/diagnose/2026-12-13-tor2-e1a/skripte.
SK=$HOME/work/protrack-tor2-e1a-skripte
TESTBOX_OWN_LABEL='protrack:tor2-e1a (cachytop)'
MIN_FREE_GB=8
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mkdir -p "$OUT"
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "TOR2-E1A END rc=1"; exit 1; }
free_gb() { df --output=avail -BG "$HOME" | tail -1 | tr -dc '0-9'; }
cd "$C" || fail "no mirror"
# shellcheck source=perf/scripts/testbox-lock.sh
source perf/scripts/testbox-lock.sh

mark "start"; tb-status; df -h ~ | tail -1; free -m | head -2
docker ps --format '{{.Names}} {{.Status}}'; docker volume ls | grep protrack || true
git log --oneline -1; git status --porcelain | head
docker ps --format '{{.Names}}' | grep -q '^protrack-perf' && fail "a protrack-perf container is running"
./gradlew --no-daemon -q :perf:classes || fail "classes"

# Step 2: remove and generate the three volumes.
for suite in baseline runtime-a runtime-b; do
  if docker volume inspect "protrack-perf-$suite" > /dev/null 2>&1; then
    mark "remove volume protrack-perf-$suite"
    docker volume rm "protrack-perf-$suite" > /dev/null || fail "volume rm $suite"
  fi
done
docker volume inspect protrack-perf-probe > /dev/null 2>&1 && fail "volume protrack-perf-probe exists already"
for suite in baseline runtime-a runtime-b; do
  f=$(free_gb); echo "free before $suite: ${f} GB"
  [ "$f" -ge "$MIN_FREE_GB" ] || fail "only ${f} GB free before generating $suite (minimum ${MIN_FREE_GB} GB)"
  mark "rate probe $suite"
  perf/scripts/db.sh up M probe || fail "db up probe"
  ./gradlew --no-daemon :perf:generateData -Psuite=$suite -Pdataset=ci-small > "$OUT/$suite-rate-probe.txt" 2>&1
  rc=$?
  perf/scripts/db.sh down M probe; docker volume rm protrack-perf-probe > /dev/null
  [ "$rc" -eq 0 ] || fail "rate probe $suite rc=$rc"
  rate=$(sed -n 's/^generated ci-small: .*, \([0-9]*\) work items\/s$/\1/p' "$OUT/$suite-rate-probe.txt")
  [ -n "$rate" ] || fail "no rate for $suite"
  est=$(( 1100000 / rate ))
  echo "estimate: $est s from $rate work items/s (ci-small)" > "$OUT/$suite-generate.txt"
  cat "$OUT/$suite-generate.txt"
  [ "$est" -le 43200 ] || fail "estimate above 12 h for $suite"
  mark "generate $suite"
  { echo "tb-status before generating ($suite, $(date -u +%FT%TZ)):"; tb-status; } >> "$OUT/$suite-generate.txt" 2>&1
  perf/scripts/db.sh up M $suite || fail "db up $suite"
  timeout 12h ./gradlew --no-daemon :perf:generateData -Psuite=$suite -Pdataset=arch-1m >> "$OUT/$suite-generate.txt" 2>&1
  rc=$?
  perf/scripts/db.sh down M $suite
  grep "^generated arch-1m" "$OUT/$suite-generate.txt"
  [ "$rc" -eq 0 ] || fail "generate $suite rc=$rc (124 = limit)"
done
docker volume ls | grep protrack; df -h ~ | tail -1
docker system df -v 2>/dev/null | grep protrack-perf || true

for suite in baseline runtime-a runtime-b; do
  mark "dataset protocol $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite dataset-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/dataset-protocol.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1' \
    || fail "dataset protocol $suite"
  grep -A2 "agile_status_key_deviations" "$OUT/dataset-$suite.txt"
done

# Steps 3 and 4: explain-all and board.load without prepared statement, testbox locked.
mark "lock"
lock_testbox || fail "testbox not locked"
lost=0
for suite in baseline runtime-b; do
  mark "tor2 explain S $suite"
  perf/scripts/diagnose.sh --out="$OUT" S $suite tor2-e1a-explain-S-$suite -- bash -c \
    'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/scripts/explain-all.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt" 2>&1 && docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < '"$SK"'/board-unprepared.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-board-unprepared.txt" 2>&1' \
    || mark "tor2 explain S $suite failed rc=$?"
  if testbox_still_locked; then mark "lock held ($suite)"; else mark "LOCK LOST during $suite"; lost=1; tb-status; fi
done
unlock_testbox
mark "unlocked (lock lost: $lost)"
mark "end"; tb-status; df -h ~ | tail -1; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
docker volume ls | grep protrack
echo "TOR2-E1A END rc=0"
