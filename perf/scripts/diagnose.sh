#!/usr/bin/env bash
# Diagnosis run on testbox (G3 plan, task 43): starts PostgreSQL of a hardware profile on the volume of a suite, records the machine
# and the database around one command and stops the container again. Never part of a formal measuring run.
#   perf/scripts/diagnose.sh [--dry-run] [--instrumented] [--out=<absolute dir>] <S|M> <suite> <label> -- <command> [args…]
# --out          target directory, default ~/work/protrack-diagnose/<UTC date>; must be absolute and outside the repository,
#                also after resolving symbolic links (exit 2 otherwise). Files are named <label>-*; existing ones are never overwritten.
# --instrumented starts PostgreSQL with perf/compose/docker-compose.diagnose.yml (pg_stat_statements, auto_explain; decision
#                E-G3-6: only in task 44); without it only with the profile file, as in a formal run.
# --dry-run      prints the target and one command per line and executes nothing.
# Recorded: cpu.stat (nr_periods, nr_throttled, throttled_usec, usage_usec) of the PostgreSQL container and of the measuring JVM
# (PerfMainKt below the command; its cgroup has no quota and holds other processes, so proc_cpu_usec from /proc/<pid>/stat is the
# JVM's own CPU time) and /proc/pressure/cpu every second; tb-status every 60 s; pg_stat_user_tables (last_autovacuum,
# last_autoanalyze), pg_stat_wal and the WAL rows of pg_stat_io before and after the command (PostgreSQL 18 counts WAL syncs in
# pg_stat_io, fsyncs; fsync_time stays 0 without track_wal_io_timing, which this script does not set); with --instrumented also
# pg_stat_statements and the server log with the auto_explain plans. The command sees DIAGNOSE_DIR, DIAGNOSE_LABEL,
# DIAGNOSE_PG_CONTAINER and PROTRACK_DB_URL/_USER/_PASSWORD, for example:
#   perf/scripts/diagnose.sh --instrumented S baseline s-baseline-warm-1 -- bash -c './gradlew --no-daemon :perf:measure
#     -Psuite=baseline -Pdataset=arch-1m -Pprofile=S -Pstate=warm -Prun=1 -PresultsRoot="$DIAGNOSE_DIR/results"
#     -Plockdiag="$DIAGNOSE_DIR/$DIAGNOSE_LABEL-locks.tsv"'
#   perf/scripts/diagnose.sh S baseline explain-ist-S-baseline -- bash -c 'docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack
#     -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/scripts/explain-all.sql > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL.txt"'
# The volume protrack-perf-<suite> must exist (perf/scripts/db.sh and generateData create it). The script ends with docker compose
# down, also on failure; a volume is never removed.
set -euo pipefail
cd "$(dirname "$0")/../.."
repo=$(pwd -P)

usage() {
  echo "usage: perf/scripts/diagnose.sh [--dry-run] [--instrumented] [--out=<absolute dir>] <S|M> <suite> <label> -- <command> [args…]" >&2
  exit 2
}

dry=0
instrumented=0
out="${HOME:?HOME is not set}/work/protrack-diagnose/$(date -u +%F)"
while [ "$#" -gt 0 ]; do
  case "$1" in
    --dry-run) dry=1; shift ;;
    --instrumented) instrumented=1; shift ;;
    --out=*) out=${1#--out=}; shift ;;
    --*) echo "unknown option: $1" >&2; usage ;;
    *) break ;;
  esac
done
[ "$#" -ge 5 ] || usage
profile=$1
suite=$2
label=$3
[ "$4" = "--" ] || usage
shift 4
case "$profile" in
  S) file=perf/compose/docker-compose.s.yml ;;
  M) file=perf/compose/docker-compose.m.yml ;;
  *) echo "unknown profile: $profile" >&2; usage ;;
esac
[[ "$suite" =~ ^[a-z0-9][a-z0-9-]*$ ]] || { echo "invalid suite: $suite" >&2; usage; }
[[ "$label" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || { echo "invalid label: $label" >&2; usage; }

case "$out" in
  /*) ;;
  *) echo "target directory must be an absolute path outside the repository, was '$out'" >&2; exit 2 ;;
esac
out=$(realpath -m -- "$out")
case "$out/" in
  "$repo"/*) echo "target directory $out lies inside the repository $repo; diagnosis files never go below the repository" >&2; exit 2 ;;
esac

compose=(docker compose -f "$file")
[ "$instrumented" -eq 1 ] && compose+=(-f perf/compose/docker-compose.diagnose.yml)

version=$(sed -n 's/^postgres-image = "\(.*\)"$/\1/p' gradle/libs.versions.toml)
[ -n "$version" ] || { echo "postgres-image not found in gradle/libs.versions.toml" >&2; exit 1; }
export PROTRACK_POSTGRES_IMAGE="postgres:$version"
export PERF_SUITE="$suite"
export PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack
export PROTRACK_DB_USER=protrack
export PROTRACK_DB_PASSWORD=protrack
volume="protrack-perf-$suite"

# SQL of the snapshots before and after the command.
snapshot_sql="SELECT now() AS at;
SELECT name, setting, unit FROM pg_settings
 WHERE name IN ('shared_preload_libraries', 'auto_explain.log_min_duration', 'jit', 'plan_cache_mode', 'max_connections',
                'shared_buffers', 'work_mem')
 ORDER BY name;
SELECT relname, n_live_tup, n_dead_tup, n_mod_since_analyze, last_analyze, last_autoanalyze, last_vacuum, last_autovacuum,
       autovacuum_count, autoanalyze_count
  FROM pg_stat_user_tables ORDER BY relname;
SELECT * FROM pg_stat_wal;
SELECT * FROM pg_stat_io WHERE object = 'wal';"
statements_sql="SELECT d.datname, s.calls, round(s.total_exec_time::numeric, 1) AS total_ms, round(s.mean_exec_time::numeric, 3) AS mean_ms,
       round(s.max_exec_time::numeric, 1) AS max_ms, s.rows, s.shared_blks_hit, s.shared_blks_read, s.temp_blks_written,
       s.wal_records, left(regexp_replace(s.query, '\\s+', ' ', 'g'), 400) AS query
  FROM pg_stat_statements s LEFT JOIN pg_database d ON d.oid = s.dbid
 ORDER BY s.total_exec_time DESC LIMIT 60;"

if [ "$dry" -eq 1 ]; then
  echo "out=$out"
  echo "PROTRACK_POSTGRES_IMAGE=$PROTRACK_POSTGRES_IMAGE PERF_SUITE=$PERF_SUITE ${compose[*]} up -d --wait"
  if [ "$instrumented" -eq 1 ]; then
    echo "psql -d postgres: CREATE EXTENSION IF NOT EXISTS pg_stat_statements; SELECT pg_stat_statements_reset()"
  fi
  echo "snapshot before: tb-status, /proc/pressure/cpu, pg_stat_user_tables, pg_stat_wal, pg_stat_io (wal) -> $out/$label-before.txt"
  echo "every 1 s: cpu.stat of the postgres container and of PerfMainKt -> $out/$label-cpu.tsv"
  echo "every 1 s: /proc/pressure/cpu -> $out/$label-pressure.tsv"
  echo "every 60 s: tb-status -> $out/$label-tb-status.txt"
  echo "command: $* (output also in $out/$label-command.log)"
  echo "snapshot after -> $out/$label-after.txt"
  if [ "$instrumented" -eq 1 ]; then
    echo "pg_stat_statements -> $out/$label-statements.txt; docker logs (auto_explain) -> $out/$label-postgres.log"
  fi
  echo "${compose[*]} down"
  exit 0
fi

docker volume inspect "$volume" > /dev/null 2>&1 || { echo "volume $volume does not exist; generate the dataset first" >&2; exit 1; }
mkdir -p "$out"
if compgen -G "$out/$label-*" > /dev/null; then
  echo "files $out/$label-* exist already; choose another label" >&2
  exit 1
fi

samplers=()
cleanup() {
  for pid in "${samplers[@]}"; do kill "$pid" 2> /dev/null || true; done
  "${compose[@]}" down || true
}
trap cleanup EXIT

started=$(date -u +%FT%TZ)
"${compose[@]}" up -d --wait
container=$("${compose[@]}" ps -q postgres)
[ -n "$container" ] || { echo "postgres container not found" >&2; exit 1; }
psql_in() { docker exec -i "$container" psql -U protrack -X -v ON_ERROR_STOP=1 "$@"; }
if [ "$instrumented" -eq 1 ]; then
  psql_in -d postgres -c "CREATE EXTENSION IF NOT EXISTS pg_stat_statements" -c "SELECT pg_stat_statements_reset()" > /dev/null
fi

tb_status() { if command -v tb-status > /dev/null 2>&1; then tb-status 2>&1 || true; else echo "tb-status not available"; fi; }

snapshot() {
  echo "# $1 $(date -u +%FT%T.%3NZ)"
  echo "## tb-status"
  tb_status
  echo "## /proc/pressure/cpu"
  cat /proc/pressure/cpu
  echo "## database"
  psql_in -d protrack -c "$snapshot_sql"
}
snapshot before > "$out/$label-before.txt"

# cgroup v2 directory of a process.
cgroup_of() { echo "/sys/fs/cgroup$(sed -n 's/^0:://p' "/proc/$1/cgroup" 2> /dev/null)"; }
# Fields nr_periods nr_throttled throttled_usec usage_usec of a cpu.stat file, "-" for missing ones.
cpu_fields() {
  awk '{ v[$1] = $2 } END { printf "%s\t%s\t%s\t%s", (("nr_periods" in v) ? v["nr_periods"] : "-"), (("nr_throttled" in v) ? v["nr_throttled"] : "-"),
        (("throttled_usec" in v) ? v["throttled_usec"] : "-"), (("usage_usec" in v) ? v["usage_usec"] : "-") }' "$1" 2> /dev/null ||
    printf -- "-\t-\t-\t-"
}
# True if process $1 descends from process $2.
descends() {
  local p=$1
  while [ -n "$p" ] && [ "$p" -gt 1 ]; do
    [ "$p" -eq "$2" ] && return 0
    p=$(awk '{ print $4 }' "/proc/$p/stat" 2> /dev/null || true)
  done
  return 1
}
ticks=$(getconf CLK_TCK)

pg_pid=$(docker inspect -f '{{.State.Pid}}' "$container")
pg_cgroup=$(cgroup_of "$pg_pid")

cpu_sampler() {
  local cmd_pid=$1
  printf "epoch_ms\tsource\tpid\tnr_periods\tnr_throttled\tthrottled_usec\tusage_usec\tproc_cpu_usec\n"
  while true; do
    local now
    now=$(date +%s%3N)
    printf "%s\tpostgres\t%s\t%s\t-\n" "$now" "$pg_pid" "$(cpu_fields "$pg_cgroup/cpu.stat")"
    for jvm in $(pgrep -f 'org.protrack.perf.PerfMainKt' || true); do
      descends "$jvm" "$cmd_pid" || continue
      local proc
      proc=$(awk -v t="$ticks" '{ printf "%d", ($14 + $15) * 1000000 / t }' "/proc/$jvm/stat" 2> /dev/null || echo "-")
      printf "%s\tjvm\t%s\t%s\t%s\n" "$now" "$jvm" "$(cpu_fields "$(cgroup_of "$jvm")/cpu.stat")" "$proc"
    done
    sleep 1
  done
}
pressure_sampler() {
  printf "epoch_ms\tline\n"
  while true; do
    local now
    now=$(date +%s%3N)
    while read -r line; do printf "%s\t%s\n" "$now" "$line"; done < /proc/pressure/cpu
    sleep 1
  done
}
tb_status_sampler() {
  while true; do
    echo "# $(date -u +%FT%TZ)"
    tb_status
    sleep 60
  done
}

export DIAGNOSE_DIR="$out" DIAGNOSE_LABEL="$label" DIAGNOSE_PG_CONTAINER="$container"
"$@" > >(tee "$out/$label-command.log") 2>&1 &
cmd_pid=$!
cpu_sampler "$cmd_pid" > "$out/$label-cpu.tsv" &
samplers+=($!)
pressure_sampler > "$out/$label-pressure.tsv" &
samplers+=($!)
tb_status_sampler > "$out/$label-tb-status.txt" &
samplers+=($!)
rc=0
wait "$cmd_pid" || rc=$?
for pid in "${samplers[@]}"; do kill "$pid" 2> /dev/null || true; done
samplers=()

snapshot after > "$out/$label-after.txt"
if [ "$instrumented" -eq 1 ]; then
  psql_in -d postgres -c "$statements_sql" > "$out/$label-statements.txt"
  docker logs --since "$started" "$container" > "$out/$label-postgres.log" 2>&1
fi
echo "diagnose: $label finished with exit code $rc; files in $out"
exit "$rc"
