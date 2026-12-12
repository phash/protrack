#!/usr/bin/env bash
# Lock of the testbox for measurement and diagnosis runs (decision E-G3-10): while a run is in progress, every other tb-run slot is
# held by a placeholder job, so jobs of other projects wait in the queue instead of loading the machine.
# Meant to be sourced by a script that itself runs inside a tb-run slot:
#   TESTBOX_OWN_LABEL='protrack:spike-e1a (cachytop)'   # the label the caller was started with
#   source perf/scripts/testbox-lock.sh
#   lock_testbox || exit 1     # waits up to TESTBOX_LOCK_TIMEOUT_S (default 3 h) until every other slot is a placeholder
#   … measure …
#   unlock_testbox             # also runs on EXIT
# The placeholders are tb-run jobs labelled "protrack:sperre <n> (cachytop)"; TB_SLOT is removed from their environment, otherwise
# tb-run would run them inside the calling slot.

TESTBOX_LOCK_PIDS=()
TESTBOX_LOCK_LABEL=${TESTBOX_LOCK_LABEL:-protrack:sperre}

_testbox_max_slots() { echo "${TB_MAX_SLOTS:-4}"; }

# Number of running slots that are neither the caller's own slot (label in TESTBOX_OWN_LABEL) nor a placeholder.
_testbox_foreign_running() {
  tb-status 2>&1 | grep "LÄUFT" | grep -vF " $TESTBOX_LOCK_LABEL " | grep -vcF " ${TESTBOX_OWN_LABEL:?TESTBOX_OWN_LABEL must name the tb-run label of the caller}" || true
}
_testbox_placeholders_running() { tb-status 2>&1 | grep "LÄUFT" | grep -c " $TESTBOX_LOCK_LABEL " || true; }

lock_testbox() {
  local wanted timeout start i
  wanted=$(( $(_testbox_max_slots) - 1 ))
  timeout=${TESTBOX_LOCK_TIMEOUT_S:-10800}
  start=$(date +%s)
  trap unlock_testbox EXIT
  for i in $(seq 1 "$wanted"); do
    env -u TB_SLOT setsid tb-run "$TESTBOX_LOCK_LABEL $i (cachytop)" -- sleep 86400 > /dev/null 2>&1 < /dev/null &
    TESTBOX_LOCK_PIDS+=($!)
  done
  while true; do
    local foreign held p
    foreign=$(_testbox_foreign_running); held=$(_testbox_placeholders_running)
    p=$(awk '/^some/ { split($2, a, "="); print a[2] }' /proc/pressure/cpu)
    if [ "$foreign" -eq 0 ] && [ "$held" -eq "$wanted" ] && awk -v v="$p" 'BEGIN { exit !(v < 10) }'; then
      echo "testbox locked: $held placeholder slot(s), cpu some avg10=$p"; tb-status; return 0
    fi
    if [ $(( $(date +%s) - start )) -ge "$timeout" ]; then
      echo "TESTBOX NOT LOCKED after ${timeout}s: foreign=$foreign placeholders=$held avg10=$p"; tb-status; return 1
    fi
    echo "locking $(date -u +%T): foreign=$foreign placeholders=$held/$wanted cpu some avg10=$p"; sleep 30
  done
}

# True while the lock still holds: every other slot is a placeholder and no foreign job runs.
testbox_still_locked() {
  [ "$(_testbox_foreign_running)" -eq 0 ] && [ "$(_testbox_placeholders_running)" -eq $(( $(_testbox_max_slots) - 1 )) ]
}

unlock_testbox() {
  local pid
  for pid in "${TESTBOX_LOCK_PIDS[@]}"; do
    kill -TERM -- "-$pid" 2> /dev/null || kill -TERM "$pid" 2> /dev/null || true
  done
  for pid in "${TESTBOX_LOCK_PIDS[@]}"; do
    rm -f /run/testbox/queue/*-"$pid".x 2> /dev/null || true
  done
  TESTBOX_LOCK_PIDS=()
}
