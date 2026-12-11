#!/usr/bin/env bash
# Nachholung von "load M baseline warm 3" (Abbruch 17:29 durch apt upgrade / containerd-Neustart).
set -uo pipefail
export JAVA_HOME=$HOME/.local/jdks/temurin-25; export PATH=$JAVA_HOME/bin:$PATH
C=$HOME/work/protrack-j2-clone
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack
mark() { echo "### $(date -u +%FT%TZ) $*"; }
fail() { mark "ABORT: $*"; echo "RERUN END rc=1"; exit 1; }
PR=$HOME/work/protrack-j2-probe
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
# Wiederholung der Kostenprobe runtime-b (Frage g): im ersten Lauf fiel ein IO-Stau des Hosts (17:42:06-17:42:30 UTC) in transition/start.
cd "$C" || fail "no clone"
exclusive || fail "testbox not exclusive"
D=$HOME/work/protrack-diagnose/2026-12-11
( while true; do printf "%s\t%s\n" "$(date +%s%3N)" "$(head -1 /proc/pressure/io)"; sleep 1; done ) > "$D/host-io-cost-wdh.tsv" &
IOS=$!; trap "kill $IOS 2>/dev/null" EXIT
mark "cost probe runtime-b (Wiederholung)"
perf/scripts/diagnose.sh S runtime-b cost-S-runtime-b-wdh -- bash -c \
  "cd $PR && ./gradlew --no-daemon -I cost-probe.init.gradle :perf:costProbe -PprobeArgs=\"runtime-b \$DIAGNOSE_DIR/\$DIAGNOSE_LABEL\"" \
  || mark "cost probe failed rc=$?"
mark "end"; docker ps --format "{{.Names}}" | grep protrack || echo "no protrack container"
echo "RERUN END rc=0"
