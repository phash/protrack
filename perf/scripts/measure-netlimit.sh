#!/usr/bin/env bash
# Net limit measurement of the planning kernel (plan, task 31; S0-8): 6 sizes x 2 profiles x 2 states x 3 runs = 72 runs.
#   perf/scripts/measure-netlimit.sh [--dry-run]
# First checks that the working tree is clean outside perf/results and that BudgetsFrozenTest is green (ADR 0002 accepted,
# date equal to decidedAt). Then runs measureNetLimit in the order profile, state, run, size and stops at the first error.
# --dry-run prints one command per line and executes nothing. Output also goes to perf/results/<date>/logs/rechenkern-netlimit.txt,
# headed by the output of tb-status.
set -euo pipefail
cd "$(dirname "$0")/../.."

dry=0
if [ "${1:-}" = "--dry-run" ]; then
  dry=1
  shift
fi
[ "$#" -eq 0 ] || { echo "usage: perf/scripts/measure-netlimit.sh [--dry-run]" >&2; exit 2; }

if [ "$dry" -eq 0 ]; then
  log="perf/results/$(date -u +%F)/logs/rechenkern-netlimit.txt"
  mkdir -p "$(dirname "$log")"
  exec > >(tee -a "$log") 2>&1
  # Measuring runs run alone (plan, "Ausführung in Wellen"): the occupation of testbox goes into the log before the first run.
  echo "tb-status before measuring (rechenkern, $(date -u +%FT%TZ)):"
  if command -v tb-status > /dev/null; then tb-status || true; else echo "tb-status not available on $(hostname)"; fi
fi

clean="git status --porcelain -- . ':!perf/results'"
frozen="./gradlew :perf:test --tests \"org.protrack.perf.eval.BudgetsFrozenTest\""
if [ "$dry" -eq 1 ]; then
  echo "$clean"
  echo "$frozen"
else
  echo "+ $clean"
  dirty=$(eval "$clean")
  if [ -n "$dirty" ]; then
    echo "working tree is not clean outside perf/results:" >&2
    echo "$dirty" >&2
    exit 1
  fi
  echo "+ $frozen"
  eval "$frozen"
fi

for profile in S M; do
  for state in cold warm; do
    for run in 1 2 3; do
      for tasks in 1000 2000 5000 10000 20000 50000; do
        cmd="./gradlew :perf:measureNetLimit -Pprofile=$profile -Pstate=$state -Prun=$run -Ptasks=$tasks"
        if [ "$dry" -eq 1 ]; then
          echo "$cmd"
        else
          echo "+ $cmd"
          eval "$cmd"
        fi
      done
    done
  done
done

if [ "$dry" -eq 0 ]; then
  ./gradlew --stop
fi
