#!/bin/sh
# Installiert die Abhängigkeiten nach Lockfile und bricht bei jeder Peer-Meldung ab.
# Aufruf: sh scripts/check-peers.sh [verzeichnis]   (Standard: .)
#
# pnpm 12 überspringt bei --frozen-lockfile die Auflösung und meldet unerfüllte
# Peers dabei nicht. Deshalb folgt `pnpm peers check`, das bei Problemen mit 1 endet.
set -u
dir=${1:-.}
cd "$dir" || exit 1
mkdir -p node_modules
log=node_modules/.peers.log
if ! pnpm install --frozen-lockfile >"$log" 2>&1; then
  cat "$log"
  echo "check-peers: pnpm install --frozen-lockfile failed" >&2
  exit 1
fi
if grep -qi 'peer' "$log"; then
  cat "$log"
  echo "check-peers: pnpm install reported a peer dependency issue" >&2
  exit 1
fi
if ! pnpm peers check >>"$log" 2>&1; then
  cat "$log"
  echo "check-peers: pnpm peers check reported a peer dependency issue" >&2
  exit 1
fi
exit 0
