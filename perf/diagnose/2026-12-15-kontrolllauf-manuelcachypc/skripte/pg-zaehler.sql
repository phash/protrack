-- Counters of WAL, IO and checkpointer, one row per second through \watch (one session for the whole run, at most 900 rows).
-- Columns: epoch_ms, pg_stat_wal (records, fpi, bytes, buffers_full), WAL IO of client backends and of the WAL writer
-- (writes, write_time ms, fsyncs, fsync_time ms; PostgreSQL 18 keeps them in pg_stat_io), relation writes of checkpointer and
-- background writer (writes, write_time, fsyncs, fsync_time), pg_stat_checkpointer (num_timed, num_requested, num_done, write_time,
-- sync_time, buffers_written).
SELECT (extract(epoch FROM clock_timestamp()) * 1000)::bigint AS epoch_ms,
       w.wal_records, w.wal_fpi, w.wal_bytes, w.wal_buffers_full,
       cb.writes, cb.write_time, cb.fsyncs, cb.fsync_time,
       ww.writes, ww.write_time, ww.fsyncs, ww.fsync_time,
       ck.writes, ck.write_time, ck.fsyncs, ck.fsync_time,
       c.num_timed, c.num_requested, c.num_done, c.write_time, c.sync_time, c.buffers_written
  FROM pg_stat_wal w, pg_stat_checkpointer c,
       (SELECT coalesce(sum(writes), 0) AS writes, coalesce(sum(write_time), 0) AS write_time,
               coalesce(sum(fsyncs), 0) AS fsyncs, coalesce(sum(fsync_time), 0) AS fsync_time
          FROM pg_stat_io WHERE object = 'wal' AND backend_type = 'client backend') cb,
       (SELECT coalesce(sum(writes), 0) AS writes, coalesce(sum(write_time), 0) AS write_time,
               coalesce(sum(fsyncs), 0) AS fsyncs, coalesce(sum(fsync_time), 0) AS fsync_time
          FROM pg_stat_io WHERE object = 'wal' AND backend_type = 'walwriter') ww,
       (SELECT coalesce(sum(writes), 0) AS writes, coalesce(sum(write_time), 0) AS write_time,
               coalesce(sum(fsyncs), 0) AS fsyncs, coalesce(sum(fsync_time), 0) AS fsync_time
          FROM pg_stat_io WHERE object = 'relation' AND backend_type IN ('checkpointer', 'background writer')) ck
\watch i=1 c=900
