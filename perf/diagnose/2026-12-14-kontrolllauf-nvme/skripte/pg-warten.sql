-- Wait events of the client backends, every 0.2 s through \watch (one session for the whole run, at most 4 500 samples):
-- epoch_ms, number of active client backends, then wait_event_type:wait_event=count per kind (CPU when the backend does not wait).
-- The sessions of this diagnosis carry application_name commit-diagnose and are left out.
SELECT (extract(epoch FROM clock_timestamp()) * 1000)::bigint AS epoch_ms,
       coalesce(sum(n), 0) AS active,
       coalesce(string_agg(e || '=' || n, ' ' ORDER BY e), '') AS waits
  FROM (SELECT coalesce(wait_event_type || ':' || wait_event, 'CPU') AS e, count(*) AS n
          FROM pg_stat_activity
         WHERE backend_type = 'client backend' AND state = 'active' AND application_name <> 'commit-diagnose'
         GROUP BY 1) a
\watch i=0.2 c=4500
