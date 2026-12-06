-- Rang je Arbeitspaket (Besitzer: agile). rank sortiert bytweise (COLLATE "C").
-- sprint_id und release_id haben in Stufe 0 keinen Fremdschlüssel; die Zieltabellen entstehen in Stufe 2.
CREATE TABLE work_item_agile (
    work_item_id uuid PRIMARY KEY REFERENCES work_item (id) ON DELETE RESTRICT,
    rank         text COLLATE "C" NOT NULL,
    sprint_id    uuid,
    release_id   uuid,
    revision     bigint NOT NULL DEFAULT 1
);

CREATE INDEX work_item_agile_rank_idx ON work_item_agile (rank);
