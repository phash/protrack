CREATE TABLE work_item (id uuid PRIMARY KEY, title text);
CREATE VIEW v_workitem_item_v1 AS SELECT id, title FROM work_item;
