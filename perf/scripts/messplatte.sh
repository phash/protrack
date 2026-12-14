#!/usr/bin/env bash
# Measurement disk of the perf volumes on testbox (decision E-G3-15, ADR 0002 Nachtrag 2026-12-14).
# The volumes are stored on the USB disk (/srv/tbdata/protrack/volumes/<name>, E-G3-14). The USB disk is too slow for the
# measurement (fdatasync about 35 ms), so a measurement run copies the volumes it needs to the NVMe first and back afterwards.
#   perf/scripts/messplatte.sh stage <suite>...    copy USB -> NVMe, rebind the volume to the NVMe copy, fstrim /
#   perf/scripts/messplatte.sh release <suite>...  copy NVMe -> USB (with the changes of the runs), rebind to USB, delete the copy
#   perf/scripts/messplatte.sh status              show where each protrack-perf volume points to
# A volume is only rebound when no container uses it. A failed copy stops before the volume is touched.
# Runs on testbox (needs sudo for the data owned by the postgres user of the image).
set -euo pipefail

USB_ROOT=/srv/tbdata/protrack/volumes
NVME_ROOT=${PROTRACK_NVME_VOLUMES:-$HOME/work/protrack-messvolumes}

usage() {
  echo "usage: perf/scripts/messplatte.sh <stage|release> <suite>... | status" >&2
  exit 2
}

device_of() { docker volume inspect "$1" --format '{{index .Options "device"}}' 2> /dev/null; }

rebind() {
  local volume=$1 target=$2
  docker volume rm "$volume" > /dev/null
  docker volume create --driver local -o type=none -o o=bind -o device="$target" "$volume" > /dev/null
  echo "$volume -> $(device_of "$volume")"
}

check_free() {
  local volume=$1
  [ -z "$(docker ps -aq --filter "volume=$volume")" ] || { echo "$volume is used by a container" >&2; exit 1; }
}

stage() {
  local suite volume src dst
  [ "$(findmnt -no SOURCE -T "$(dirname "$NVME_ROOT")")" = "$(findmnt -no SOURCE -T /var/lib/docker)" ] \
    || { echo "$NVME_ROOT is not on the file system of /var/lib/docker" >&2; exit 1; }
  mountpoint -q /srv/tbdata || { echo "/srv/tbdata is not mounted" >&2; exit 1; }
  for suite in "$@"; do
    volume=protrack-perf-$suite src=$USB_ROOT/$volume dst=$NVME_ROOT/$volume
    [ "$(device_of "$volume")" = "$src" ] || { echo "$volume does not point to $src: $(device_of "$volume")" >&2; exit 1; }
    [ ! -e "$dst" ] || { echo "$dst exists already" >&2; exit 1; }
    check_free "$volume"
  done
  sudo mkdir -p "$NVME_ROOT"
  for suite in "$@"; do
    volume=protrack-perf-$suite src=$USB_ROOT/$volume dst=$NVME_ROOT/$volume
    echo "copy $src -> $dst"
    sudo rsync -aHAX "$src/" "$dst/"
    [ "$(sudo find "$src" | wc -l)" = "$(sudo find "$dst" | wc -l)" ] || { echo "file count differs for $volume" >&2; exit 1; }
    rebind "$volume" "$dst"
  done
  sync
  sudo fstrim -v /
}

release() {
  local suite volume src dst
  mountpoint -q /srv/tbdata || { echo "/srv/tbdata is not mounted" >&2; exit 1; }
  for suite in "$@"; do
    volume=protrack-perf-$suite src=$NVME_ROOT/$volume dst=$USB_ROOT/$volume
    [ "$(device_of "$volume")" = "$src" ] || { echo "$volume does not point to $src: $(device_of "$volume")" >&2; exit 1; }
    check_free "$volume"
  done
  for suite in "$@"; do
    volume=protrack-perf-$suite src=$NVME_ROOT/$volume dst=$USB_ROOT/$volume
    echo "copy $src -> $dst"
    sudo rsync -aHAX --delete "$src/" "$dst/"
    [ "$(sudo find "$src" | wc -l)" = "$(sudo find "$dst" | wc -l)" ] || { echo "file count differs for $volume" >&2; exit 1; }
    rebind "$volume" "$dst"
    sudo rm -rf "$src"
  done
  sudo rmdir "$NVME_ROOT" 2> /dev/null || true
}

[ "$#" -ge 1 ] || usage
cmd=$1
shift
case "$cmd" in
  stage | release)
    [ "$#" -ge 1 ] || usage
    for suite in "$@"; do
      [[ "$suite" =~ ^[a-z0-9][a-z0-9-]*$ ]] || { echo "invalid suite: $suite" >&2; usage; }
    done
    "$cmd" "$@"
    ;;
  status)
    for volume in $(docker volume ls -q | grep '^protrack-perf-'); do echo "$volume -> $(device_of "$volume")"; done
    ;;
  *) usage ;;
esac
