CREATE TABLE work_item_agile (work_item_id uuid PRIMARY KEY REFERENCES work_item ON DELETE RESTRICT, rank text); -- reads work_item in a comment only
