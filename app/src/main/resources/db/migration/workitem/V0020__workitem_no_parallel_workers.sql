-- Keine Parallel-Worker auf work_item: Ohne Worker liest workitem.count generisch in 17 statt 32 ms
-- (Spike E-1a, perf/diagnose/2026-12-12-spike-e1a/befund.md; ADR 0002 Nachtrag, ADR 0008).
ALTER TABLE work_item SET (parallel_workers = 0);
