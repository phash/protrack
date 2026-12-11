#!/usr/bin/env bash
# Nachholung von "load M baseline warm 3" (Abbruch 17:29 durch apt upgrade / containerd-Neustart).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack-j2-clone
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "RERUN END rc=1"; exit 1; }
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
cd "$C" || fail "no clone"
exclusive || fail "testbox not exclusive"
mark "load M baseline warm 3 (nachgeholt)"
perf/scripts/diagnose.sh --instrumented M baseline M-baseline-warm-3 -- bash -c \
  "./gradlew --no-daemon :perf:measure -Psuite=baseline -Pdataset=arch-1m -Pprofile=M -Pstate=warm -Prun=3"' -PresultsRoot="$DIAGNOSE_DIR/results" -Plockdiag="$DIAGNOSE_DIR/$DIAGNOSE_LABEL-locks.tsv"' \
  || mark "load M baseline warm 3 failed rc=$?"
mark "end"; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
echo "RERUN END rc=0"
