#!/usr/bin/env bash
# Measuring series of one suite on one hardware profile: three runs, each cold (after restart and cache drop), then warm.
#   perf/scripts/measure.sh [--dry-run] <suite> <S|M> <dataset>
# --dry-run prints one command per line and executes nothing. Output also goes to perf/results/<date>/logs/<suite>-measure-<profile>.txt.
set -euo pipefail
cd "$(dirname "$0")/../.."

usage() {
  echo "usage: perf/scripts/measure.sh [--dry-run] <suite> <S|M> <dataset>" >&2
  exit 2
}

dry=0
if [ "${1:-}" = "--dry-run" ]; then
  dry=1
  shift
fi
[ "$#" -eq 3 ] || usage
suite=$1
profile=$2
dataset=$3
case "$profile" in
  S | M) ;;
  *) echo "unknown profile: $profile" >&2; usage ;;
esac
[[ "$suite" =~ ^[a-z0-9][a-z0-9-]*$ ]] || { echo "invalid suite: $suite" >&2; usage; }
[[ "$dataset" =~ ^[a-z0-9][a-z0-9-]*$ ]] || { echo "invalid dataset: $dataset" >&2; usage; }

if [ "$dry" -eq 0 ]; then
  if ! sudo -n true 2> /dev/null; then
    echo "passwordless sudo is required for drop_caches" >&2
    exit 1
  fi
fi

export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack
export PROTRACK_DB_USER=protrack
export PROTRACK_DB_PASSWORD=protrack

if [ "$dry" -eq 0 ]; then
  log="perf/results/$(date -u +%F)/logs/${suite}-measure-${profile}.txt"
  mkdir -p "$(dirname "$log")"
  exec > >(tee -a "$log") 2>&1
fi

# Prints (dry run) or echoes and executes one command line.
step() {
  if [ "$dry" -eq 1 ]; then
    echo "$1"
  else
    echo "+ $1"
    eval "$1"
  fi
}

step "./gradlew --no-daemon :perf:classes"
for run in 1 2 3; do
  step "perf/scripts/db.sh restart $profile $suite"
  step "sync && echo 3 | sudo -n tee /proc/sys/vm/drop_caches"
  step "./gradlew --no-daemon :perf:measure -Psuite=$suite -Pdataset=$dataset -Pprofile=$profile -Pstate=cold -Prun=$run"
  step "./gradlew --no-daemon :perf:measure -Psuite=$suite -Pdataset=$dataset -Pprofile=$profile -Pstate=warm -Prun=$run"
done
