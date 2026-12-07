-- Teilindex der Planzeilen mit Start (Besitzer: planning). Die GANTT-Abfrage liest nur Zeilen mit start_at; ohne Index las sie
-- bei 1,1 Mio. Planzeilen alle Seiten parallel (perf/results/2026-12-07/logs/explain-baseline.txt und explain-variants.txt).
CREATE INDEX work_item_schedule_scheduled_idx ON work_item_schedule (work_item_id) WHERE start_at IS NOT NULL;
