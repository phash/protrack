# Tor 2 nach dem Umbau E-1a (Aufgabe 58), 2026-12-13

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 58. Stand: `main` bei `3b7c8cb` (Merge `spur/k1`, Umbau E-1a, ADR 0008), Migrationen bis V0020. Skripte unter `skripte/`: `tor2-e1a.sh` (Ablauf), `dataset-protocol.sql` (Datensatzprotokoll aus Aufgabe 44, ergänzt um die Prüfungen des Umbaus), `board-unprepared.sql` (`board.load` ohne vorbereitete Anweisung). Gelaufen auf testbox in `tb-run 'protrack:tor2-e1a (cachytop)'`, Ausgabe dieses Ordners `tor2-e1a-lauf.log`.

## Ablauf

1. **Volumes neu erzeugt** (Schritt 2, gedeckt durch E-G3-3, Nachtrag 2026-12-12): `protrack-perf-baseline` und `protrack-perf-runtime-b` gelöscht (`protrack-perf-runtime-a` gab es nicht mehr), danach je Suite wie `perf/diagnose/2026-12-11/skripte/pipeline.sh`: Probe mit `ci-small` auf dem Volume `protrack-perf-probe` (danach entfernt), Schätzung, dann `arch-1m` mit Profil M. Andere Volumes wurden nicht berührt.
2. **Datensatzprotokoll** je Volume (`dataset-<suite>.txt`).
3. **Sperre** nach E-G3-10 (`perf/scripts/testbox-lock.sh`): 21 min Warten auf einen fremden Slot (`lumen:ci review`), dann von 17:02:37 bis 17:02:47 UTC nur der eigene Slot und drei Platzhalter (`*-tb-status.txt`, CPU-Druck 0,0 %). `testbox_still_locked` nach jedem Volume wahr; danach Platzhalter beendet.
4. **Schritt 3 und 4:** `perf/scripts/explain-all.sql` auf Profil S, Volumes baseline und runtime-b (`tor2-e1a-explain-S-<suite>.txt`), im selben Container danach `skripte/board-unprepared.sql` (`…-board-unprepared.txt`).

Ein erster Versuch brach nach dem Erzeugen von baseline ab (`tor2-e1a-versuch1.log`): `generateData` für runtime-a verweigert einen Arbeitsbaum mit Änderungen (`MeasureGuard`), und die neuen Skripte lagen ungetrackt im Spiegel. Die Skripte liefen im zweiten Versuch aus einem Ordner neben dem Spiegel; alle drei Volumes wurden im zweiten Versuch neu erzeugt.

## Datensatzprotokoll

| Volume | Erzeugung (Probe ci-small) | Tickets gesamt / offen | heißes Projekt gesamt / offen | Abweichung `status_key` | Agile ohne `status_key` | `project_id` abweichend (Agile / Workflow) | Datenbank | Volume |
|---|---|---|---|---|---|---|---|---|
| baseline | 213 s, 5 155/s (6 267/s) | 1 100 000 / 1 000 000 | 20 000 / 20 000 | 0 | 0 | 0 / 0 | 1 144 MB | 2,3 GB |
| runtime-a | 1 397 s, 787/s (955/s) | 1 100 000 / 1 000 000 | 20 000 / 20 000 | 0 | 0 | 0 / 0 | 4 778 MB | 6,1 GB |
| runtime-b | 345 s, 3 181/s (3 454/s) | 1 100 000 / 1 000 000 | 20 000 / 20 000 | 0 | 0 | 0 / 0 | 1 133 MB | 2,3 GB |

- Abweichungsabfrage des Plans (`SELECT count(*) FROM work_item_agile a JOIN v_workflow_item_v1 wf … WHERE a.status_key IS DISTINCT FROM wf.status_key`) = 0 auf allen drei Volumes.
- Erwartete Ausgabe erreicht: `generated arch-1m: 1100000 work items, 1000000 open, …` für alle drei.
- Keine Spuren früherer Läufe (angelegte oder geänderte Tickets, Revisionen > 1: alle 0). `parallel_workers=0` auf `work_item`, `work_item_agile`, `work_item_workflow`; Indizes `work_item_agile_board_idx` (56–81 MB) und `work_item_workflow_project_idx` (75–101 MB) vorhanden.
- Volume runtime-a ist mit 6,1 GB deutlich größer als die Schätzung im Auftrag (1,2–1,7 GB); die Datenbank selbst hat 4,8 GB (Flowable-Instanzen für jedes offene Ticket bei Variante A). Freier Platz auf testbox danach 12–13 GB.
- Im Volume baseline sind die Zählerstände von `pg_stat_user_tables` leer (`n_live_tup` 0, kein `last_vacuum`/`last_analyze`), in runtime-a und runtime-b nicht. Die Planer-Statistik ist vorhanden (Schätzung im Board-Plan 19 543 Zeilen für das heiße Projekt bei 20 000 tatsächlich). Wahrscheinlich hat PostgreSQL beim Stoppen des M-Containers nach dem Erzeugen nicht sauber beendet und die Zählerstände verworfen; nicht weiter untersucht (Schätzung).

## Ergebnis gegen die Ziele (ms, heiß / kalt)

Maßgeblich ist für `board.load` der Custom-Plan ohne vorbereitete Anweisung (`plan_cache_mode = auto`, Planung plus Ausführung), für alle anderen der generische Plan (Ausführung). „heiß“ ist der Nutzer `user00000`, „kalt“ `user00024`; beide lesen Board und Gantt im heißen Projekt P000.

| Operation | Plan | Ziel | baseline heiß / kalt | runtime-b heiß / kalt | Buffer-Hits (heiß, baseline / runtime-b) | Knotenform | erfüllt |
|---|---|---|---|---|---|---|---|
| `board.load` | custom, unvorbereitet (5 Läufe je Nutzer) | ≤ 50 | 4,6–6,9 / 4,6–4,7 (Ausführung 3,2–3,6, Planung 1,3–3,3) | 4,9–7,0 / 4,9 (Ausführung 3,5–3,9, Planung 1,3–3,2) | 4 153 / 4 170 | Index Scan `work_item_agile_board_idx` in Ausgabereihenfolge, Nested Loop über PK-Proben, kein Sort, kein Gather | ja |
| `workitem.count` | generisch | ≤ 40 | 14,9 / 2,4 | 18,1 / 2,3 | 718 / 853 | Index Only Scan `work_item_workflow_project_idx`, Hash Join mit `work_item_project_id_id_key`, kein Knoten auf `work_item_workflow_pkey` | ja |
| `gantt.load` (Plan + Abhängigkeiten) | generisch | ≤ 100 | 20,0 / 18,8 | 20,3 / 19,1 | 321 + 695 | unverändert gegenüber Tor 2 vom 2026-12-11 | ja |
| `workitem.get` | generisch | ≤ 10 | 0,1 / 0,1 | 0,2 / 0,1 | 40 / 42 | PK-Proben | ja |
| `workitem.list` (erste Seite / Keyset) | generisch | ≤ 30 | 0,9 / 1,3; Keyset 0,4 / 1,0 | 1,1 / 1,3; Keyset 0,5 / 1,0 | 493 / 489 | Index Scan `work_item_project_id_number_key` | ja |
| `openTickets` (erster / späterer Stapel) | generisch | ≤ 20 | 0,4 / 0,2 | 0,4 / 0,2 | 514 / 510 | unverändert | ja |

Vor dem Umbau (Tor 2 vom 2026-12-11, generisch): `board.load` 78–95 ms, `count` heiß 42–100 ms.

### `board.load` im Custom-Plan (E-G3-3, Nachtrag 2026-12-13)

In allen 20 Läufen ohne vorbereitete Anweisung und in den vier Custom-Plänen aus `explain-all.sql` (`force_custom_plan`) dieselbe Form:

- `Limit` über `Nested Loop Semi Join` (Rechteprüfung, materialisiert, 1 000 Stufen einmal je Abfrage);
- darunter `Index Scan using work_item_agile_board_idx on work_item_agile`, `Index Cond: (project_id = …)`, 510 (baseline) bzw. 514 (runtime-b) Zeilen, in Ausgabereihenfolge (`status_key, rank`);
- je 510 bzw. 514 PK-Proben in `work_item_workflow_pkey` und `work_item_pkey`, `workflow_status` per `Memoize`;
- kein `Sort`, kein `Incremental Sort`, kein `Gather`/`Gather Merge`, kein Seq Scan auf `work_item_workflow` (auch kein anderer Seq Scan).

Die erste Ausführung je Datei plant 3,2–3,3 ms (kalter Katalog-Cache der Sitzung), danach 1,3–1,5 ms. `pg_prepared_statements` ist nach den Läufen leer.

### Nebenbefund aus Aufgabe 57: generischer gegen Custom-Plan von `board.load`

Auf den kleinen Daten der Plan-Form-Tests war der generische Plan schneller als der Custom-Plan. Auf `arch-1m` ist es umgekehrt:

| Volume | custom heiß / kalt (Ausführung, `force_custom_plan`) | generisch heiß / kalt | Buffer-Hits custom / generisch (heiß) |
|---|---|---|---|
| baseline | 5,2 / 3,3 | 98,9 / 83,1 | 4 102 / 160 206 |
| runtime-b | 3,8 / 3,6 | 88,6 / 83,4 | 4 151 / 159 705 |

Der generische Plan nutzt zwar ebenfalls `work_item_agile_board_idx`, schätzt das Projekt aber auf 2 200 Zeilen (Durchschnitt) statt 20 000, liest alle 20 000 Einträge mit je zwei PK-Proben, prüft die Rechte per Hash Semi Join und sortiert danach (`Sort`, top-N heapsort). Das bestätigt die Entscheidung, `board.load` ohne vorbereitete Anweisung auszuführen (Spike, Aufgabe 52).

### Weitere Beobachtungen (nicht gewertet)

- `workitem.count` im Custom-Plan ist heiß langsamer als generisch (30,0 bzw. 44,5 ms, Nested Loop über rund 20 000 PK-Proben in `work_item`, 39 764 bzw. 79 434 Buffer-Hits). `count` läuft im Code als vorbereitete Anweisung; nach dem Aufwärmen der Verbindungen (E-G3-9) gilt der generische Plan. Die ersten fünf Ausführungen einer Verbindung laufen aber mit Custom-Plan.
- `gantt.load.plan` im Custom-Plan auf runtime-b 10,0 / 40,6 ms (20 243 bzw. 20 338 Buffer-Hits) gegen 4,3 ms generisch; auf baseline 5,3 / 4,3 ms. Für die Wertung zählt der generische Plan.

## Schreibkosten des Umbaus (aus `explain-all.sql`, informativ, ms Ausführung)

| Anweisung | custom (alle vier Messungen) | generisch |
|---|---|---|
| `op_agile_status_key` bei `workflow.transition` | 0,036–0,235 | 0,035–0,044 |
| `op_agile_status_key` bei `workflow.start` | 0,105–0,133 | 0,052–0,059 |
| `op_work_item_exists` bei `workflow.start` | 0,013–0,017 | 0,014–0,018 |
| `workflow.transition` gesamt (Zeile sperren, Status prüfen, Projektion, Kopie) | 0,22–0,68 | 0,14–0,16 |
| `workflow.start` gesamt (Status prüfen, Existenz, Projektion, Kopie) | 0,32–0,41 | 0,17–0,19 |

Die Kopie von `status_key` kostet generisch rund 0,04–0,06 ms je Statuswechsel. Die Werte gelten nur für die SQL-Anweisungen der Tabellen; der Anteil von Flowable bei runtime-a und runtime-b ist nicht enthalten.

## Bewertung

Tor 2 ist bestanden: Alle sechs Ziele sind auf beiden Volumes für beide Nutzer erfüllt, und `board.load` hat im Custom-Plan die geforderte Form (Index Scan auf `work_item_agile_board_idx`, kein Sort, kein Gather, kein Seq Scan auf `work_item_workflow`). Damit ist auch die harte Erwartung an das Board, die `ReadPathPlanShapeIT` auf den Testdaten nur als Index-Probe prüft, auf `arch-1m` belegt. Die Messung ist eine Einzelabfrage ohne Last; ob die Budgets unter Last halten, zeigt erst der Probelauf (Tor 3) nach Aufgabe 59.

Die drei neuen Volumes bleiben für Aufgabe 59 und den Probelauf liegen.
