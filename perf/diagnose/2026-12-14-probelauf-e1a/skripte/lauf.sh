#!/usr/bin/env bash
# One warm, uninstrumented run of the trial run after the rebuild E-1a (G3 plan task 48, repetition), started by
# perf/scripts/diagnose.sh (without --instrumented) as its command; sees DIAGNOSE_DIR, DIAGNOSE_LABEL, DIAGNOSE_PG_CONTAINER.
# Besides :perf:measure (as perf/diagnose/2026-12-12-probelauf/skripte/probelauf.sh, no lock sampler, nothing inside PostgreSQL)
# it records light host counters every second, so that a disk stall shows in the finding (as task 62, without the PostgreSQL
# settings): /proc/pressure/{cpu,io,memory}, the first line of /proc/stat, /sys/block/<dev>/stat of the disk and of the device
# mapper volume below /var/lib/docker, Dirty/Writeback of /proc/meminfo, io.pressure and io.stat of the PostgreSQL cgroup.
# The file <label>-io.tsv is created only here, after diagnose.sh has checked that no file <label>-* exists.
#   lauf.sh <S|M> <suite> <run> <results root>
set -uo pipefail
profile=$1 suite=$2 run=$3 results=$4

pg_pid=$(docker inspect -f '{{.State.Pid}}' "$DIAGNOSE_PG_CONTAINER")
pg_cgroup="/sys/fs/cgroup$(sed -n 's/^0:://p' "/proc/$pg_pid/cgroup")"
dm_dev=$(basename "$(readlink -f "$(findmnt -no SOURCE -T /var/lib/docker)")")
disk_dev=$(ls "/sys/block/$dm_dev/slaves" | head -1)
disk_dev=$(basename "$(readlink -f "/sys/class/block/$disk_dev/..")")
echo "volume device: $dm_dev, disk: $disk_dev, postgres cgroup: $pg_cgroup" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-devices.txt"

host_io_sampler() {
  printf "epoch_ms\tsource\tline\n"
  while true; do
    local now
    now=$(date +%s%3N)
    for f in cpu io memory; do
      while read -r line; do printf "%s\tpressure-%s\t%s\n" "$now" "$f" "$line"; done < "/proc/pressure/$f"
    done
    printf "%s\tstat\t%s\n" "$now" "$(head -1 /proc/stat)"
    printf "%s\tblock-%s\t%s\n" "$now" "$disk_dev" "$(tr -s ' ' < "/sys/block/$disk_dev/stat" | sed 's/^ //')"
    printf "%s\tblock-%s\t%s\n" "$now" "$dm_dev" "$(tr -s ' ' < "/sys/block/$dm_dev/stat" | sed 's/^ //')"
    printf "%s\tmeminfo\t%s\n" "$now" "$(grep -E '^(Dirty|Writeback):' /proc/meminfo | tr -s ' ' | tr '\n' ' ')"
    if [ -r "$pg_cgroup/io.pressure" ]; then
      while read -r line; do printf "%s\tpg-io.pressure\t%s\n" "$now" "$line"; done < "$pg_cgroup/io.pressure" || true
    fi
    [ -r "$pg_cgroup/io.stat" ] && printf "%s\tpg-io.stat\t%s\n" "$now" "$(tr '\n' ' ' < "$pg_cgroup/io.stat" || true)"
    sleep 1
  done
}
host_io_sampler > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-io.tsv" &
sp=$!
./gradlew --no-daemon :perf:measure -Psuite="$suite" -Pdataset=arch-1m -Pprofile="$profile" -Pstate=warm -Prun="$run" \
  -PresultsRoot="$results"
rc=$?
kill "$sp" 2> /dev/null; wait "$sp" 2> /dev/null
exit "$rc"
