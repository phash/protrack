#!/usr/bin/env bash
# PostgreSQL container of a hardware profile, one data volume per suite (perf/compose/docker-compose.<s|m>.yml).
#   perf/scripts/db.sh [--dry-run] <up|restart|down> <S|M> <suite>
# down never removes a volume. --dry-run prints one command per line, with the variables in front, and executes nothing.
set -euo pipefail
cd "$(dirname "$0")/../.."

usage() {
  echo "usage: perf/scripts/db.sh [--dry-run] <up|restart|down> <S|M> <suite>" >&2
  exit 2
}

dry=0
if [ "${1:-}" = "--dry-run" ]; then
  dry=1
  shift
fi
[ "$#" -eq 3 ] || usage
cmd=$1
profile=$2
suite=$3
case "$cmd" in
  up | restart | down) ;;
  *) echo "unknown subcommand: $cmd" >&2; usage ;;
esac
case "$profile" in
  S) file=perf/compose/docker-compose.s.yml ;;
  M) file=perf/compose/docker-compose.m.yml ;;
  *) echo "unknown profile: $profile" >&2; usage ;;
esac
[[ "$suite" =~ ^[a-z0-9][a-z0-9-]*$ ]] || { echo "invalid suite: $suite" >&2; usage; }

version=$(sed -n 's/^postgres-image = "\(.*\)"$/\1/p' gradle/libs.versions.toml)
[ -n "$version" ] || { echo "postgres-image not found in gradle/libs.versions.toml" >&2; exit 1; }
export PROTRACK_POSTGRES_IMAGE="postgres:$version"
export PERF_SUITE="$suite"
volume="protrack-perf-$suite"

# Prints (dry run) or executes one command.
run() {
  if [ "$dry" -eq 1 ]; then
    echo "PROTRACK_POSTGRES_IMAGE=$PROTRACK_POSTGRES_IMAGE PERF_SUITE=$PERF_SUITE $*"
  else
    "$@"
  fi
}

if [ "$cmd" != "down" ]; then
  if [ "$dry" -eq 1 ]; then
    run docker volume create "$volume"
  elif ! docker volume inspect "$volume" > /dev/null 2>&1; then
    docker volume create "$volume" > /dev/null
  fi
fi

case "$cmd" in
  up) run docker compose -f "$file" up -d --wait ;;
  down) run docker compose -f "$file" down ;;
  restart)
    run docker compose -f "$file" restart
    if [ "$dry" -eq 1 ]; then
      run docker compose -f "$file" exec -T postgres pg_isready -U protrack -d protrack
    else
      for _ in $(seq 1 60); do
        if docker compose -f "$file" exec -T postgres pg_isready -U protrack -d protrack > /dev/null 2>&1; then
          exit 0
        fi
        sleep 1
      done
      echo "postgres did not become ready after restart" >&2
      exit 1
    fi
    ;;
esac
