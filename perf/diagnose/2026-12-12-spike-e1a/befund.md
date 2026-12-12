# Spike E-1a auf einer Kopie von `arch-1m` (Aufgabe 52), 2026-12-12

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 52. Nur SQL auf einer Kopie des Volumes `protrack-perf-baseline` (`protrack-perf-spike`, am Ende entfernt), Profil S, ohne Last. testbox war für den ganzen Lauf gesperrt (E-G3-10, `perf/scripts/testbox-lock.sh`): `spike-e1a-tb-status.txt` zeigt in jeder Aufnahme nur den eigenen Slot und drei Platzhalter. Skripte unter `skripte/`, Ausgabe `spike-e1a.txt`.

Auf der Kopie wurden `work_item_agile.project_id`, `work_item_agile.status_key` und `work_item_workflow.project_id` angelegt und aus den vorhandenen Zeilen gefüllt (abweichende Kopien: 0), danach `VACUUM FULL`, Index `work_item_agile_board_idx (project_id, status_key, rank)`, Views `v_agile_item_v2` und `v_workflow_item_v2` und nacheinander die Workflow-Kandidaten A `(project_id, status_id) INCLUDE (work_item_id)` und B `(project_id, work_item_id) INCLUDE (status_id)`, je mit `VACUUM ANALYZE`. Das heiße Projekt hat auf diesem Volume 23 260 Tickets (Spuren der Diagnose aus Aufgabe 44).

## Ergebnis (heiß, ms, Buffer-Hits)

| Abfrage | Kandidat | custom | generisch | `auto` nach 10 Ausführungen | Ziel |
|---|---|---|---|---|---|
| `board.load` | A | 21,8 (6 394) | 121,7 (186 759) | 145,9, generischer Plan | ≤ 10, Index Scan auf `work_item_agile_board_idx`, kein Sort, kein Gather |
| `board.load` | B | 23,1 (6 550) | 128,6 (186 935) | 97,1, generischer Plan | wie oben |
| `workitem.count` | A | 63,6 (53 597) | 17,7 (6 745) | 23,9, generischer Plan | ≤ 15 generisch, kein Knoten auf `work_item_workflow_pkey` |
| `workitem.count` | B | 72,1 (53 700) | 69,1 (6 871) | 22,7, generischer Plan | wie oben |
| `workitem.list` erste Seite | A / B | 0,9 / 0,9 | 0,9 / 1,8 | – | keine Verschlechterung |

Vor dem Umbau (Tor 2, generisch): `board.load` 78–95 ms, `count` 42–100 ms.

## Befund

- **Custom-Plan von `board.load` nutzt den neuen Index wie gedacht**, aber mit einem Parallel-Worker: `Gather Merge` über `Parallel Index Scan using work_item_agile_board_idx`, 707 Indexeinträge, je 707 PK-Proben in `work_item_workflow` und `work_item`, kein Sort. Die eigentliche Arbeit dauert je Prozess 1,7 ms; die erste Zeile kommt erst nach 16 ms aus dem `Gather Merge`. Die Zeit liegt also im Start des Workers.
- **Der generische Plan von `board.load` nutzt den Index nicht für die Ordnung.** Der Planer schätzt das Projekt mit dem Parameter `$3` auf 2 208 Zeilen (Durchschnitt über 500 Projekte, tatsächlich 23 260) und den Rechte-Semi-Join auf rund ein Drittel. Damit erwartet er, alle Zeilen zu brauchen, und wählt Bitmap Heap Scan, 23 260 Proben je Teiltabelle und Top-N-Sort mit Worker: 122–146 ms, schlechter als vorher.
- **Im Modus `auto` bleibt PostgreSQL nach den fünf Custom-Plänen beim generischen Plan** (`pg_prepared_statements`: 6 generische, 5 Custom-Pläne), weil dessen geschätzte Kosten (17 096) unter dem Mittel der Custom-Pläne (rund 20 900) liegen. Ein aufgewärmter Pool (E-G3-9) läuft also genau den schlechten Plan.
- **`count` mit Kandidat A** liest generisch über `work_item_workflow_project_idx` (Index Only Scan, 23 260 Einträge) und `work_item_project_id_id_key` mit Hash Join: 17,7 ms statt 42–100 ms, kein Knoten auf `work_item_workflow_pkey`. Das Ziel 15 ms ist knapp verfehlt. Der Custom-Plan ist langsamer (Parallel-Worker, 13 313 PK-Proben in `work_item`), wird nach dem Aufwärmen aber nicht gewählt. Kandidat B ist generisch langsamer (69 ms).

## Bewertung

Die Ziele von Aufgabe 52 sind nicht erreicht: `board.load` verfehlt sie in allen drei Plänen, `count` knapp. Nach der Abbruchregel des Plans folgt Stopp und Vorlage; Code entsteht nicht.

Die Ursachen sind zwei Eigenschaften der Messanordnung, nicht des Index:

1. **Generischer Plan bei schiefer Verteilung.** Das heiße Projekt hat zehnmal so viele Tickets wie der Durchschnitt. Ein generischer Plan kann das nicht sehen; nach dem Aufwärmen läuft er für jede Verbindung.
2. **Parallel-Worker bei 1 CPU.** Der Start eines Workers kostet im Container mit 1 CPU rund 15 ms, mehr als die ganze Abfrage ohne Worker.

Mögliche Wege (Vorlage):

- **(a)** Ohne Parallelität auf den Teiltabellen: `ALTER TABLE work_item_agile SET (parallel_workers = 0)` und dasselbe für `work_item_workflow`, als Migration im Besitzer-Modul. Das ist keine Server-Konfiguration, ändert aber das Verhalten des Planers für diese Tabellen. Erwartung für `board.load` custom rund 3–5 ms (Schätzung aus 1,7 ms je Prozess). Am generischen Plan ändert das allein vermutlich nichts.
- **(b)** Custom-Pläne für die Lesewege: im Lasttreiber und in der App für `board.load` (oder alle Lesewege) keine serverseitig vorbereiteten Anweisungen (pgjdbc `prepareThreshold=0` für diese Abfragen). Dann plant PostgreSQL jede Ausführung mit dem echten Projekt, Planungszeit rund 1,5 ms. Das ändert die Messanordnung und braucht einen Nachtrag zu ADR 0002; E-G3-9 (Aufwärmen) würde für diese Abfragen gegenstandslos.
- **(c)** Beides zusammen. Erwartung `board.load` rund 5 ms und `count` 15–20 ms; zu prüfen in einem zweiten Spike mit derselben Kopie.

Den Kandidaten A für den Workflow-Index trägt der Spike: generisch 17,7 gegen 69,1 ms.

## Zweite Runde (Entscheidung im Chat am 2026-12-12: Vorschlag (a)+(b) prüfen)

Gleiche Kopie, gleiche Spalten, Workflow-Index Kandidat A. Variante a1: `ALTER TABLE work_item_agile SET (parallel_workers = 0)` und dasselbe für `work_item_workflow`. Variante a2: zusätzlich `work_item`. Je Abfrage Custom-Plan (so plant PostgreSQL bei pgjdbc `prepareThreshold=0` jede Ausführung) und generischer Plan, `board` und `count` außerdem `auto` nach zehn Ausführungen. Skripte `skripte/spike2*.{sh,sql}`, Ausgabe `spike2-e1a.txt`; testbox war den ganzen Lauf gesperrt.

| Abfrage | a1 custom (+ Planung) | a1 generisch | a2 custom (+ Planung) | a2 generisch | a2 `auto` nach 10 |
|---|---|---|---|---|---|
| `board.load` | 4,8 (+1,5) | 155,5 | 3,7 (+1,5) | 103,0 | 96,6, generisch |
| `workitem.count` | 29,6 (+1,0) | 32,0 | 26,7 (+1,0) | 17,1 | 16,6, generisch |
| `workitem.list` erste Seite / Keyset | 0,9 / 0,4 | 1,3 / 0,5 | 0,8 / 0,4 | 0,9 / 0,4 | – |
| `workitem.get` | 0,1 | 0,1 | 0,1 | 0,1 | – |
| `gantt.load` Plan / Abhängigkeiten | 20,7 / 16,6 | 5,1 / 31,2 | 20,6 / 47,1 | 4,4 / 15,0 | – |

- **`board.load` im Custom-Plan ohne Worker:** Index Scan auf `work_item_agile_board_idx` in Ausgabereihenfolge, kein Sort, kein Gather, 4 642 Buffer-Hits, 3,7–4,8 ms plus 1,5 ms Planung. Der generische Plan bleibt schlecht (97–156 ms, Sort), und `auto` wählt ihn nach dem Aufwärmen weiter.
- **`count`** ist generisch am besten, wenn auch `work_item` keine Worker plant (a2: 16,6–17,1 ms, Index Only Scan auf `work_item_workflow_project_idx`, Hash Join mit `work_item_project_id_id_key`). Der Custom-Plan ist langsamer (Nested Loop über 13 313 PK-Proben in `work_item`).
- **`gantt.load`** ist generisch schneller; der Custom-Plan des Planteils startet einen Worker auf `work_item_schedule` (20,6 ms gegen 4,4 ms).
- `list` und `get` bleiben unter 2 ms.

## Ergebnis der zweiten Runde

Die Ziele von `board.load` (≤ 10 ms, Index Scan auf dem neuen Index, kein Sort, kein Gather) sind nur im Custom-Plan erreicht, `count` erreicht 17 ms generisch (Ziel dieses Spikes 15 ms, Ziel von Tor 2 40 ms). Tragfähig ist die Kombination:

1. Indizes `work_item_agile_board_idx` und `work_item_workflow_project_idx` (Kandidat A) wie geplant.
2. `parallel_workers = 0` auf `work_item_agile`, `work_item_workflow` und `work_item`, je als Migration im Besitzer-Modul.
3. `board.load` ohne serverseitig vorbereitete Anweisung (pgjdbc `prepareThreshold = 0` nur für diese Abfrage), damit jede Ausführung mit dem echten Projekt geplant wird. Alle anderen Lesewege bleiben beim heutigen Verhalten, weil ihr generischer Plan gleich gut oder besser ist.

Erwartung für Tor 2 (Schätzung aus diesen Plänen): `board.load` rund 5–6 ms, `count` rund 17 ms, `gantt.load` rund 20 ms. Punkt 2 und 3 sind im Plan nicht vorgesehen und gehen als Vorlage an den Auftraggeber.
