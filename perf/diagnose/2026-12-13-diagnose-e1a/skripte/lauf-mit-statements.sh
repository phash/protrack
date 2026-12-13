#!/usr/bin/env bash
# One warm instrumented run of profile S (rebuild plan E-1a, task 59), started by perf/scripts/diagnose.sh --instrumented as its
# command (sees DIAGNOSE_DIR, DIAGNOSE_LABEL, DIAGNOSE_PG_CONTAINER). Besides :perf:measure (as in perf/diagnose/2026-12-11/skripte/
# pipeline.sh, with the lock sampler) it takes the counters of pg_stat_statements every 15 s without query text, so that the
# measuring window (the last 300 s of the 420 s run) can be cut out afterwards; the query texts follow once at the end.
#   lauf-mit-statements.sh <suite>
set -uo pipefail
suite=$1
psql_pg() { docker exec -i "$DIAGNOSE_PG_CONTAINER" psql -U protrack -d postgres -X -At -F $'\t' -v ON_ERROR_STOP=1 "$@"; }
snap="$DIAGNOSE_DIR/$DIAGNOSE_LABEL-statements-snapshots.tsv"
printf "epoch_ms\tdbid\tqueryid\tcalls\ttotal_exec_ms\tshared_blks_hit\tshared_blks_read\trows\twal_records\n" > "$snap"
take() {
  local now
  now=$(date +%s%3N)
  psql_pg -c "SELECT dbid, queryid, calls, round(total_exec_time::numeric, 3), shared_blks_hit, shared_blks_read, rows, wal_records
                FROM pg_stat_statements" | sed "s/^/$now\t/" >> "$snap"
}
sampler() { while true; do take; sleep 15; done; }
sampler &
sp=$!
./gradlew --no-daemon :perf:measure -Psuite="$suite" -Pdataset=arch-1m -Pprofile=S -Pstate=warm -Prun=1 \
  -PresultsRoot="$DIAGNOSE_DIR/results" -Plockdiag="$DIAGNOSE_DIR/$DIAGNOSE_LABEL-locks.tsv"
rc=$?
kill "$sp" 2> /dev/null; wait "$sp" 2> /dev/null
take
psql_pg -c "SELECT s.dbid, s.queryid, d.datname, left(regexp_replace(s.query, '\\s+', ' ', 'g'), 600)
              FROM pg_stat_statements s LEFT JOIN pg_database d ON d.oid = s.dbid" > "$DIAGNOSE_DIR/$DIAGNOSE_LABEL-statements-texts.tsv"
exit "$rc"
