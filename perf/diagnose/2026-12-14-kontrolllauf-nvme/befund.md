# Kontrolllauf auf der NVMe-Kopie (E-G3-15), 2026-12-14

Lauf mit `skripte/kontrolllauf.sh` auf der testbox in `tb-run 'protrack:kontrolllauf-nvme (cachytop)'`, `main` bei `dc89dff`, Ausgabe `kontrolllauf-lauf.log`. Wie Aufgabe 62, dazu `perf/scripts/messplatte.sh stage runtime-b` (Kopie von der USB-Platte auf die NVMe, `fstrim /`) vor der Sperre und `release runtime-b` am Ende. Nach E-G3-16 nur als Information abgelegt, nicht gewertet.

- Sperre 20:52:57 bis 21:03:29 UTC, nicht verloren. Volume nach dem Lauf zurückkopiert, keine Kopie auf der NVMe übrig.
- `pg_test_fsync` vor und nach dem Lauf: `fdatasync` 209 µs und 211 µs je Vorgang.
- Kein Stau über 50 ms je Sekunde. Über 10 ms: 6 kurze Phasen, 2 davon im Messfenster (höchstens 21,9 ms je Flush). Drosselung PostgreSQL 2,2 % (`stau-und-drosselung.txt`).
- Ergebnis S runtime-b warm 1 (p95 / p99 in ms, Grenze 80 % des Budgets): `workflow.transition` 14,4 / 40,3; `workflow.start` 14,6 / 43,3; `workitem.get` 4,0 / 11,7; `workitem.list` 15,0 / 30,6; `board.load` 36,7 / 47,2; `workitem.update_title` 8,2 / 37,4; `agile.rerank` 3,7 / 35,6; `workflow.migrate_batch` 990 / 4 861; alle unter 80 %. `db.lock_wait` 57,4 / 65,0 liegt mit p95 über 40 ms (80 % von 50 ms), wie im Kontrolllauf der Aufgabe 62 (58,6 ms). 0 Fehler.

Einordnung: Ohne Plattenstau halten alle Schreibwege bis auf `db.lock_wait` p95. Dieser Wert bleibt auch ohne Stau über der Grenze und ist der offene Punkt für Aufgabe 49 (Zählerzeile `work_item_number_seq`).
