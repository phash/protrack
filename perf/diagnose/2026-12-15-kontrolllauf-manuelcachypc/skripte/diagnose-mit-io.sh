#!/usr/bin/env bash
# Copy of perf/scripts/diagnose.sh at f8cd75c for the commit diagnosis (rebuild plan E-1a, task 61, decision E-G3-12; not scored).
# Differences to the original, nothing else changed:
# - runs from the mirror in PROTRACK_MIRROR (the script lies outside the mirror, MeasureGuard refuses a working tree with changes);
# - always instrumented, with skripte/docker-compose.commit-diagnose.yml on top of the profile file and the diagnosis overlay
#   (track_wal_io_timing, track_io_timing, log_checkpoints, log_lock_waits, log_min_duration_statement=50ms on the command line only);
# - additional samplers: /proc/pressure/{cpu,io,memory} of the host, /sys/block/<dev>/stat of the disk and of the device mapper
#   volume below /var/lib/docker, Dirty/Writeback of /proc/meminfo, io.pressure and io.stat of the PostgreSQL cgroup (every second);
#   pg_stat_wal, pg_stat_io and pg_stat_checkpointer through one psql session with \watch (skripte/pg-zaehler.sql, every second);
#   wait events of the client backends (skripte/pg-warten.sql, every 0.2 s);
# - the snapshots before and after add pg_stat_checkpointer, the full pg_stat_io and the settings of the overlay.
#   PROTRACK_MIRROR=~/work/protrack skripte/diagnose-mit-io.sh --out=<absolute dir> S <suite> <label> -- <command> [args…]
set -euo pipefail
sk=$(cd "$(dirname "$0")" && pwd -P)
cd "${PROTRACK_MIRROR:?PROTRACK_MIRROR must name the repository mirror}"
repo=$(pwd -P)

usage() {
  echo "usage: perf/scripts/diagnose.sh [--dry-run] [--instrumented] [--out=<absolute dir>] <S|M> <suite> <label> -- <command> [args…]" >&2
  exit 2
}

dry=0
instrumented=1
out="${HOME:?HOME is not set}/claude/protrack-diagnose/$(date -u +%F)"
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
[ "$instrumented" -eq 1 ] && compose+=(-f perf/compose/docker-compose.diagnose.yml -f "$sk/docker-compose.commit-diagnose.yml")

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
                'shared_buffers', 'work_mem', 'track_wal_io_timing', 'track_io_timing', 'log_checkpoints', 'log_lock_waits',
                'log_min_duration_statement', 'checkpoint_timeout', 'checkpoint_completion_target', 'max_wal_size', 'min_wal_size',
                'wal_sync_method', 'synchronous_commit', 'commit_delay', 'wal_writer_delay', 'wal_buffers', 'full_page_writes',
                'bgwriter_delay', 'bgwriter_lru_maxpages', 'checkpoint_flush_after', 'bgwriter_flush_after', 'backend_flush_after',
                'wal_writer_flush_after', 'deadlock_timeout', 'io_method')
 ORDER BY name;
SELECT relname, n_live_tup, n_dead_tup, n_mod_since_analyze, last_analyze, last_autoanalyze, last_vacuum, last_autovacuum,
       autovacuum_count, autoanalyze_count
  FROM pg_stat_user_tables ORDER BY relname;
SELECT * FROM pg_stat_wal;
SELECT * FROM pg_stat_checkpointer;
SELECT * FROM pg_stat_io WHERE writes > 0 OR fsyncs > 0 OR reads > 0;"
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
# Device mapper volume below /var/lib/docker (the volumes lie there) and the physical disk below it.
# On manuelcachyPC this is a btrfs partition (findmnt prints /dev/nvme1n1p2[/@]); on testbox a device mapper volume.
dm_dev=$(basename "$(readlink -f "$(findmnt -no SOURCE -T /var/lib/docker | sed 's/\[.*//')")")
if [ -d "/sys/block/$dm_dev/slaves" ] && [ -n "$(ls "/sys/block/$dm_dev/slaves")" ]; then
  disk_dev=$(ls "/sys/block/$dm_dev/slaves" | head -1)
  disk_dev=$(basename "$(readlink -f "/sys/class/block/$disk_dev/..")")
elif [ -e "/sys/class/block/$dm_dev/partition" ]; then
  disk_dev=$(basename "$(readlink -f "/sys/class/block/$dm_dev/..")")
else
  disk_dev=$dm_dev
fi
echo "volume device: $dm_dev, disk: $disk_dev" > "$out/$label-devices.txt"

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
host_io_sampler() {
  local dev=$1 dm=$2
  printf "epoch_ms\tsource\tline\n"
  while true; do
    local now
    now=$(date +%s%3N)
    for f in cpu io memory; do
      while read -r line; do printf "%s\tpressure-%s\t%s\n" "$now" "$f" "$line"; done < "/proc/pressure/$f"
    done
    printf "%s\tblock-%s\t%s\n" "$now" "$dev" "$(tr -s ' ' < "/sys/class/block/$dev/stat" | sed 's/^ //')"
    printf "%s\tblock-%s\t%s\n" "$now" "$dm" "$(tr -s ' ' < "/sys/class/block/$dm/stat" | sed 's/^ //')"
    printf "%s\tmeminfo\t%s\n" "$now" "$(grep -E '^(Dirty|Writeback):' /proc/meminfo | tr -s ' ' | tr '\n' ' ')"
    if [ -r "$pg_cgroup/io.pressure" ]; then
      while read -r line; do printf "%s\tpg-io.pressure\t%s\n" "$now" "$line"; done < "$pg_cgroup/io.pressure" || true
    fi
    [ -r "$pg_cgroup/io.stat" ] && printf "%s\tpg-io.stat\t%s\n" "$now" "$(tr '\n' ' ' < "$pg_cgroup/io.stat" || true)"
    sleep 1
  done
}
pg_watch() {
  docker exec -i -e PGAPPNAME=commit-diagnose "$container" psql -U protrack -d protrack -X -At -F $'\t' -f - < "$1"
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
host_io_sampler "$disk_dev" "$dm_dev" > "$out/$label-io.tsv" &
samplers+=($!)
pg_watch "$sk/pg-zaehler.sql" > "$out/$label-pg-zaehler.tsv" 2>&1 &
samplers+=($!)
pg_watch "$sk/pg-warten.sql" > "$out/$label-pg-warten.tsv" 2>&1 &
samplers+=($!)
rc=0
wait "$cmd_pid" || rc=$?
psql_in -d postgres -At -c "SELECT count(pg_terminate_backend(pid)) FROM pg_stat_activity WHERE application_name = 'commit-diagnose'" \
  > /dev/null 2>&1 || true
sleep 1
for pid in "${samplers[@]}"; do kill "$pid" 2> /dev/null || true; done
samplers=()

snapshot after > "$out/$label-after.txt"
if [ "$instrumented" -eq 1 ]; then
  psql_in -d postgres -c "$statements_sql" > "$out/$label-statements.txt"
  docker logs --since "$started" "$container" > "$out/$label-postgres.log" 2>&1
fi
echo "diagnose: $label finished with exit code $rc; files in $out"
exit "$rc"
