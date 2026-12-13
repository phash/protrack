# Nachmessung nach E-G3-11 (Aufgabe 60, Schritt 5), 2026-12-13

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 60, Schritt 5. Nicht gewertet. Stand: `main` bei `6e4cf6b` (Merge `spur/k2`, Projektbedingung in `list` und `count` als Join-Gleichheit), Datensatz `arch-1m` (Seed 1) auf den Volumes `protrack-perf-baseline` und `protrack-perf-runtime-b` aus Aufgabe 58, mit den Schreibspuren von Aufgabe 59.

Skripte unter `skripte/`: `nachmessung-e1a.sh` (Ablauf), `lauf-mit-statements.sh`, `dataset-protocol.sql` und `auswertung.py` (unverändert aus Aufgabe 59), `board-unprepared.sql` (unverändert aus Aufgabe 58), `explain-auszug.py` (Zeit, Buffer-Hits und Knotenform je Block einer `explain-all.sql`-Ausgabe). Gelaufen auf testbox in `tb-run 'protrack:nachmessung-e1a (cachytop)'`, Ausgabe `nachmessung-e1a-lauf.log`. Die Skripte lagen wie in 58 und 59 neben dem Spiegel (`MeasureGuard`); kein Dateiname im Ausgabeordner beginnt mit dem Label eines späteren `diagnose.sh`-Aufrufs (Fehlversuch aus 59), dieser Lauf brauchte keinen zweiten Versuch.

## Ablauf

1. **Sperre** nach E-G3-10 (`perf/scripts/testbox-lock.sh`): 4 min Warten (18:46:57 bis 18:50:59 UTC; der Build `protrack:ci 6e4cf6b (tb-ci)` lief noch), danach nur der eigene Slot und drei Platzhalter. `testbox_still_locked` nach jedem der vier Schritte wahr, Sperre um 19:06:40 UTC gelöst, Platzhalter beendet. Alle Schritte 1 und 2 liefen unter derselben Sperre.
2. **`explain-all.sql`** auf Profil S, Volumes baseline und runtime-b (`explain-S-<suite>.txt`), im selben Container `board-unprepared.sql` (`explain-S-<suite>-board-unprepared.txt`), wie `perf/diagnose/2026-12-13-tor2-e1a/skripte/tor2-e1a.sh`.
3. **Je ein warmer Lauf** S baseline (18:51:48 UTC) und S runtime-b (18:59:37 UTC) mit `perf/scripts/diagnose.sh --instrumented` und `lauf-mit-statements.sh` wie Aufgabe 59 (`pg_stat_statements` alle 15 s, `auto_explain` ab 200 ms, Sperrprotokoll `-Plockdiag`, `/proc/stat` des Hosts jede Sekunde, `docker stats` vor und nach jedem Lauf). Ergebnisdateien unter `results/2026-12-13/`, nicht unter `perf/results`.
4. **Danach** ohne Sperre je Volume: `DROP EXTENSION pg_stat_statements` in der Datenbank `postgres` (`after-<suite>-drop-extension.txt`: danach nur `plpgsql`), Datensatzprotokoll (`dataset-<suite>-after.txt`). Abweichung `status_key` auf beiden Volumes 0.

Messfenster wie in 59: `[startedAt + 120 s, startedAt + durationSec]`, 300 s.

## 1. `explain-all.sql`: Tor-2-Ziele für `list` und `count` (generischer Plan)

„heiß“ ist der Nutzer `user00000`, „kalt“ `user00024`; das heiße Projekt hat zum Zeitpunkt der Messung 20 201 (baseline) bzw. 20 424 (runtime-b) offene Tickets. Zeiten = Ausführung, ms.

| Operation | Ziel | baseline heiß / kalt | runtime-b heiß / kalt | Buffer-Hits heiß (baseline / runtime-b) | erfüllt |
|---|---|---|---|---|---|
| `workitem.list`, erste Seite | ≤ 30 | 0,9 / 1,3 | 0,8 / 1,3 | 493 / 493 | ja |
| `workitem.list`, Folgeseite (Keyset) | ≤ 30 | 0,4 / 1,0 | 0,4 / 1,0 | 460 / 454 | ja |
| `workitem.count` | ≤ 40 | 17,4 / 2,5 | 20,9 / 3,1 | 1 684 / 2 806 | ja |

**Knotenform `list`** (erste und Folgeseite, beide Volumes, beide Nutzer gleich): `Limit` über `Incremental Sort` (Presorted Key `number`) über `Nested Loop Semi Join` (Rechteprüfung, materialisiert); darunter `Index Scan using work_item_project_id_number_key` in Ausgabereihenfolge, je Zeile eine Probe in `work_item_workflow_pkey` und `work_item_agile_pkey`. Gelesen 52–56 Zeilen je Seite. Kein `Hash Join`, kein `Sort` über das Projekt, kein `Gather`.

**Knotenform `count`**: `Aggregate` über `Hash Semi Join` (Rechteprüfung) über `Hash Join` von `Index Scan using work_item_project_id_id_key` (w) und `Index Only Scan using work_item_workflow_project_idx` (wf), `workflow_status` per Seq Scan (41 Zeilen). Kein Knoten auf `work_item_workflow_pkey`. Gleiche Form wie Tor 2 in Aufgabe 58.

**Join-Schätzung w/wf** (generisch, Ziel aus Aufgabe 60 Schritt 1: nicht mehr 1 bzw. 4 Zeilen):

| Abfrage | geschätzt w / wf / Join | tatsächlich (heiß) | vorher (Aufgabe 59, `auto_explain`) |
|---|---|---|---|
| `list` erste Seite | 2 203 / Probe / 2 203 | 54 gelesen (Abbruch nach `LIMIT`) | 11 (Hash Join) |
| `list` Folgeseite | 734 / Probe / 734 | 52 gelesen | 1 (Hash Join, bis 20 000 Zeilen gelesen und sortiert) |
| `count` | 2 203 / 2 203 (runtime-b 2 231) / 734 (744) | 20 201 (baseline), 20 424 (runtime-b) | 4 |

Die Schätzung des Joins ist jetzt der Projektdurchschnitt (rund 2 200 Zeilen je Projekt, ein Drittel nach der Keyset-Bedingung) statt 1. Für das heiße Projekt (rund 20 000 Zeilen) liegt sie weiter um den Faktor 10–30 zu niedrig; das ist die normale Unschärfe des generischen Plans bei schiefer Verteilung und ändert die Form nicht. Für `list` ist sie ohne Bedeutung, weil der Plan nach 51 Zeilen abbricht.

### Übrige Abfragen gegen Aufgabe 58 (generisch, Ausführung ms, heiß / kalt)

| Operation | baseline 58 → jetzt | runtime-b 58 → jetzt | Bemerkung |
|---|---|---|---|
| `workitem.get` | 0,1 / 0,1 → 0,1 / 0,1 | 0,2 / 0,1 → 0,1 / 0,1 | unverändert |
| `gantt.load` (Plan + Abhängigkeiten) | 20,0 / 18,8 → 20,1 / 18,6 | 20,3 / 19,1 → 19,7 / 19,4 | unverändert, Ziel ≤ 100 |
| `openTickets` (erster / späterer Stapel) | 0,4 / 0,2 → 0,4 / 0,2 | 0,4 / 0,2 → 0,3 / 0,2 | unverändert |
| `workitem.create`, `update_title`, `agile.rerank`, `workflow.transition`, `workflow.start` | 0,04–0,10 → 0,04–0,24 | 0,04–0,10 → 0,03–0,11 | Einzelwerte unter 0,25 ms |
| `board.load`, custom unvorbereitet (5 Läufe je Nutzer, Planung + Ausführung) | 4,6–6,9 → 4,6–7,0 | 4,9–7,0 → 4,9–7,4 | Ziel ≤ 50 erfüllt; Index Scan `work_item_agile_board_idx`, kein Sort, kein Gather |
| `board.load`, generisch (nur informativ) | 98,9 / 83,1 → **574 / 674** | 88,6 / 83,4 → **562 / 616** | siehe unten |

`board.load` im generischen Plan ist jetzt rund sechsmal langsamer als in 58. Ursache: Aufgabe 60 Schritt 3 hat `op_board` an den Code angeglichen (`:hot` als `$3` und `$4`). Mit zwei Parametern schätzt der generische Plan den Join von `work_item` und `work_item_agile` wieder auf 4 Zeilen (derselbe Fehler wie bei `list` vor E-G3-11), wählt `Hash Join` über alle 20 201 Zeilen des Projekts mit je einer Rechteprüfung und sortiert danach (364 666 Buffer-Hits). Im Betrieb ohne Bedeutung: `board.load` läuft nach ADR 0002 (Nachtrag) und ADR 0008 ohne serverseitig vorbereitete Anweisung im Custom-Plan, und dort ist die Form wie in 58. Der Wert aus 58 war mit einem Parameter gemessen und damit zu günstig. Die Custom-Pläne der übrigen Abfragen liegen auf baseline teils höher als in 58 (z. B. `count` heiß 30 → 60 ms); sie laufen als erste Ausführungen der Datei auf frisch gestartetem Container und zählen nicht für Tor 2.

**Ergebnis Schritt 1:** Die Tor-2-Ziele für `list` (erste und Folgeseite ≤ 30 ms) und `count` (≤ 40 ms) sind im generischen Plan auf beiden Volumes für beide Nutzer erfüllt; alle übrigen Werte entsprechen Aufgabe 58.

## 2. Warme Läufe: CPU je Abfrage im Messfenster

Maße wie in 59: `total_exec_time` (Wanduhrzeit im Executor) und Anteil an `shared_blks_hit`. PostgreSQL war in beiden Läufen kaum belastet; die Ausführungszeit aller Anweisungen (43,6 s bzw. 19,3 s) liegt jetzt unter der CPU-Zeit des Containers (62,6 s bzw. 55,0 s), weil Parsen, Planen (`board.load` unvorbereitet), Commit und Verbindungsarbeit nicht in `total_exec_time` stehen. Die Schätzung „CPU je Abfrage“ über die Buffer-Hits aus 59 ist deshalb hier nur grob und wird nicht weiter ausgewiesen.

### S baseline (PostgreSQL 62,6 s CPU in 300 s, 0,21 CPU; 5,51 Mio. Buffer-Hits)

| Rang (Hits) | Operation | Aufrufe | Mittel ms | Ausführung s (Anteil) | Buffer-Hits (Anteil) | Hits je Aufruf |
|---|---|---|---|---|---|---|
| 1 | `board.load` | 751 | 8,8 | 6,6 (15,1 %) | 3,16 Mio. (57,4 %) | 4 211 |
| 2 | `workitem.count` | 340 | 20,7 | 7,0 (16,1 %) | 0,68 Mio. (12,3 %) | 1 999 |
| 3 | `gantt.load`, Abhängigkeiten | 386 | 26,1 | 10,1 (23,1 %) | 0,50 Mio. (9,1 %) | 1 294 |
| 4 | `workitem.list`, Folgeseite | 817 | 1,6 | 1,3 (2,9 %) | 0,39 Mio. (7,1 %) | 478 |
| 5 | `workitem.list`, erste Seite | 763 | 1,8 | 1,4 (3,1 %) | 0,37 Mio. (6,7 %) | 487 |
| 6 | `gantt.load`, Plan | 386 | 20,1 | 7,8 (17,8 %) | 0,24 Mio. (4,4 %) | 622 |
| 7 | `workitem.get` | 2 224 | 0,25 | 0,6 (1,3 %) | 0,08 Mio. (1,5 %) | 38 |
| – | Sperrprotokoll (Diagnose) | 27 079 | 0,16 | 4,4 (10,2 %) | – | – |
| – | `update_title`, `rerank`, `create` (5 Anweisungen) | 384–1 116 | 0,1–2,4 | 4,4 zusammen (10,1 %) | 0,06 Mio. (1,0 %) | 8–46 |

### S runtime-b (PostgreSQL 55,0 s CPU in 299 s, 0,18 CPU; 4,55 Mio. Buffer-Hits)

| Rang (Hits) | Operation | Aufrufe | Mittel ms | Ausführung s (Anteil) | Buffer-Hits (Anteil) | Hits je Aufruf |
|---|---|---|---|---|---|---|
| 1 | `board.load` | 726 | 6,8 | 4,9 (25,6 %) | 3,13 Mio. (68,7 %) | 4 310 |
| 2 | `transition`/`migrate_batch`, `UPDATE work_item_workflow` | 22 462 | 0,08 | 1,9 (9,7 %) | 0,57 Mio. (12,6 %) | 26 |
| 3 | `workitem.list`, erste Seite | 372 | 1,5 | 0,6 (3,0 %) | 0,18 Mio. (4,0 %) | 490 |
| 4 | `workitem.list`, Folgeseite | 349 | 1,5 | 0,5 (2,8 %) | 0,17 Mio. (3,6 %) | 473 |
| 5 | `SELECT … FROM work_item_workflow … FOR UPDATE` | 22 462 | 0,04 | 0,9 (4,4 %) | 0,13 Mio. (2,8 %) | 6 |
| 6 | Listener `UPDATE work_item_agile SET status_key` | 22 836 | 0,07 | 1,6 (8,1 %) | 0,12 Mio. (2,7 %) | 5 |
| 7 | `statusBelongsToVersion` | 22 836 | 0,03 | 0,8 (4,1 %) | 0,09 Mio. (2,0 %) | 4 |
| – | `UPDATE work_item_number_seq … RETURNING` | 374 | 5,0 | 1,9 (9,8 %) | – | 6 |
| – | Sperrprotokoll (Diagnose) | 26 671 | 0,16 | 4,3 (22,3 %) | – | – |

Top 15 nach Ausführungszeit über Fenster und ganzen Lauf in `auswertung.txt`, mit Query-Text in `S-<suite>-warm-1-statements.txt`.

### Vergleich zu Aufgabe 59

| Größe | baseline 59 → jetzt | runtime-b 59 → jetzt |
|---|---|---|
| PostgreSQL-CPU im Fenster | 301 s (1,00 CPU) → 62,6 s (0,21 CPU) | 159 s (0,53 CPU) → 55,0 s (0,18 CPU) |
| Buffer-Hits im Fenster | 139,9 Mio. → 5,5 Mio. | 127,5 Mio. → 4,6 Mio. |
| Anteil Folgeseite `list` an den Hits | 84,5 % → 7,1 % | 96,4 % → 3,6 % |
| Folgeseite `list`, Hits je Aufruf / Mittel | 265 000 / 7 926 ms → 478 / 1,6 ms | 333 000 / 748 ms → 473 / 1,5 ms |
| `count`, Hits je Aufruf / Mittel | 99 000 / 3 192 ms → 2 000 / 20,7 ms | – |
| `board.load`, Hits je Aufruf / Mittel | 4 160 / 167 ms → 4 211 / 8,8 ms | 4 390 / 16,2 ms → 4 310 / 6,8 ms |
| `gantt.load` Abhängigkeiten / Plan, Mittel | 838 / 371 ms → 26 / 20 ms | – |
| Drosselung im Fenster (`nr_throttled/nr_periods`) | 100,0 % → **4,2 %** | 34,4 % → **2,0 %** |
| Drosselung ganzer Lauf | 92,9 % → 4,6 % | 34,3 % → 5,7 % |
| gedrosselte Zeit im Fenster | 1 458 s → 10,5 s | 225 s → 2,0 s |

Die Folgeseite von `list` trägt die CPU nicht mehr. Größter Leser ist jetzt `board.load` (4 200–4 300 Hits je Aufruf wie in Tor 2), bei 7–9 ms im Mittel. Die übrigen Lesewege kosten unter 30 ms im Mittel; PostgreSQL braucht ein Fünftel seiner CPU. `count` und `gantt.load` sind in baseline um den Faktor 15–150 schneller, vor allem weil sie nicht mehr auf CPU warten. Dass `count` je Aufruf nur noch rund 2 000 statt 99 000 Buffer-Hits liest, ist nicht untersucht.

Host: belegte CPU im Fenster 0,66 bzw. 0,65 von 6, `some avg10` im Mittel 1,1 % bzw. 0,7 %; JVM des Lasttreibers nie gedrosselt (0,15–0,16 CPU). Fremdlast: kein fremder Slot (`S-*-tb-status.txt`), `fanhub-*` unter 8 % einer CPU (`docker-stats-*.txt`).

## 3. Latenzen (ms, nicht gewertet) gegen das Budget

80 % des Budgets ist die Schwelle von Tor 3 (Aufgabe 48 Schritt 4). Budgets aus `docs/adr/0002-schwellen-und-lastbudgets.md`, Profil S.

| Operation | Budget p95 / p99 | 80 % | S baseline p95 / p99 | S runtime-b p95 / p99 | 59 baseline / runtime-b p95 / p99 |
|---|---|---|---|---|---|
| `workitem.get` | 50 / 150 | 40 / 120 | 3,3 / 5,3 | 3,9 / 7,9 | 97 / 184; 67 / 80 |
| `workitem.list` | 150 / 400 | 120 / 320 | 12,4 / 17,5 | 14,6 / 23,0 | 15 499 / 18 696; 2 869 / 3 893 |
| `workitem.count` | 200 / 500 | 160 / 400 | 84,1 / 108,7 | – | 7 193 / 8 591; – |
| `gantt.load` | 500 / 1 200 | 400 / 960 | 191,7 / 303,6 | – | 2 208 / 2 506; – |
| `board.load` | 300 / 800 | 240 / 640 | 49,2 / 89,4 | 33,9 / 44,2 | 678 / 795; 176 / 282 |
| `workitem.create` | 100 / 300 | 80 / 240 | **142,8** / 223,6 | – | 294 / 305; – |
| `workitem.update_title` | 75 / 200 | 60 / 160 | **138,5 / 216,1** | 43,7 / **209,8** | 99 / 194; 7 / 161 |
| `agile.rerank` | 75 / 200 | 60 / 160 | **136,7 / 206,6** | **124,3 / 236,7** | 97 / 185; 4 / 105 |
| `db.lock_wait` | 50 / 250 | 40 / 200 | **122,4 / 212,0** | **232,6 / 317,6** | 207 / 207; 109 / 109 |
| `workflow.transition` | 100 / 300 | 80 / 240 | – | **114,6** / 212,3 | –; 73 / 135 |
| `workflow.start` | 100 / 300 | 80 / 240 | – | **91,1 / 300,1** | –; 85 / 165 |
| `workflow.migrate_batch` | 5 000 / 10 000 | 4 000 / 8 000 | – | 970,7 / **20 852,7** | –; 6 637 / 12 403 |

Fett: über 80 % des Budgets. 0 Fehler in beiden Läufen. Stichproben: `db.lock_wait` 32 bzw. 21, `migrate_batch` 40 (p99 ≈ Maximum), sonst 337–3 019 je Operation.

## Deutung: Was jetzt trägt

**Alle Lesewege liegen unter 80 % des Budgets, die Drosselung ist erledigt.** Über der Schwelle liegen nur Schreibwege: `update_title`, `rerank`, `create`, `transition`, `start`, `db.lock_wait` und das p99 von `migrate_batch`. Ihr Median ist niedrig (1,0–2,1 ms, `create` 6,5 ms), nur das obere Ende ist lang.

**Das lange Ende kommt aus dem Commit, nicht aus den Anweisungen.** Belege:

- Die Anweisungen selbst sind billig: im Mittel 0,04–1,7 ms (`UPDATE work_item_number_seq` 2,4 bzw. 5,0 ms); `auto_explain` (ab 200 ms) protokolliert im Messfenster keine Anweisung von `update_title`, `rerank`, `transition` oder `start`, nur in runtime-b viermal das Zähler-UPDATE, das auf eine Sperre wartete.
- Lesewege ohne WAL-Flush (`get` p95 3–4 ms, `list` 12–15 ms) haben kein solches Ende.
- Das Sperrprotokoll zeigt, worauf gewartet wird: Von den Wartefällen über 50 ms (7 in baseline, 8 in runtime-b) steht der Halter in 5 bzw. 5 Fällen in `COMMIT`, in den übrigen in einer Anweisung derselben `create`-Transaktion; über alle Wartefälle 8 bzw. 6 Halter in `COMMIT` (in 59: einer). Alle Wartefälle betreffen `work_item_number_seq`.
- Die langen Wartefälle häufen sich zeitlich: baseline 18:57:39–18:58:23 UTC, runtime-b 19:05:28–19:05:34 UTC, jeweils 1,5–2 min nach `checkpoint starting: time` (18:56:13 bzw. 19:03:54 UTC, `S-*-postgres.log`). Im Messfenster vor dem Checkpoint warten alle Fälle unter 40 ms, die meisten unter 10 ms; einmal 81 ms in der Aufwärmphase (baseline 18:51:50).

Daraus (Schätzung, nicht gemessen): Während der Checkpoint die Datenseiten schreibt, dauert das `fsync` des WAL beim Commit zeitweise 100–300 ms. Jeder Schreibweg mit Commit in diesem Zeitraum wird langsam; `db.lock_wait` und `create` zusätzlich, weil die Zählerzeile bis zum Commit gesperrt bleibt. Ein Stapel von `migrate_batch` besteht aus rund 500 Einzeltransaktionen und sammelt die Verzögerung auf (p99 20,9 s bei p95 0,97 s). Die Dauer des WAL-Flush selbst ist nicht gemessen: `track_wal_io_timing` ist aus (`pg_stat_io.fsync_time` = 0), und `/proc/pressure/io` wird nicht mitgeschrieben.

**Offen:** In 59 lief in runtime-b ebenfalls ein Checkpoint (17:46:56 UTC), und die Schreibwege waren schnell (`transition` p95 73 ms, `update_title` 7 ms, `rerank` 4 ms). Warum der Commit heute langsamer ist, zeigen die Daten nicht. Die testbox speichert auf einer NVMe-SSD ohne DRAM-Cache (HP EX900, 250 GB), das Dateisystem ist zu 95 % belegt (13 GB frei), und vor dem Lauf hatte ein fremder Leistungstest (`lumen:perf-test`) die Maschine belegt. Ob die Schreiblatenz der Platte schwankt, ist eine Vermutung, kein Beleg.

## Aussicht auf Tor 3 (Probelauf, Aufgabe 48 Wdh.)

| Bedingung | heute (je ein Lauf) | erfüllt |
|---|---|---|
| alle S p95/p99 ≤ 80 % Budget | Lesewege ja; Schreibwege nein (7 Operationen, siehe Tabelle) | nein |
| 0 Fehler | 0 | ja |
| Drosselung ≤ 10 % je Lauf | 4,2 % und 2,0 % im Fenster | ja |
| Fremdlast | kein fremder Slot, `some avg10` ≤ 3,3 % | ja (unter Sperre) |
| Streuung der drei Läufe ±20 % | nicht prüfbar mit einem Lauf | – |

**Nach heutigem Stand hat der Probelauf keine gute Aussicht, Tor 3 zu bestehen.** Er risse nicht mehr breit, sondern nur an leichten Operationen (`update_title`, `rerank`, `transition`, `start`), an `create`/`db.lock_wait` und am p99 von `migrate_batch`. Das ist der Fall der Abbruchregel „reißen nur `migrate_batch` oder leichte Operationen: Vorlage E-G3-7“ (Plan E-1a, Abbruchregeln; G3-Plan Aufgabe 48 Schritt 4). Da `create` und `db.lock_wait` über 80 % liegen und die Zählerzeile die einzige Quelle von `db.lock_wait` ist, wäre zudem die Bedingung von Aufgabe 49 (Zählerzeile) erfüllt; die Ursache der Wartezeit ist aber hier der langsame Commit des Halters, nicht die Länge der Transaktion.

Ein einzelner Lauf je Suite ist für das p99 von Schreibwegen eine schwache Grundlage (ein Checkpoint je Messfenster, 21–40 Stichproben bei `db.lock_wait` und `migrate_batch`).

### Vorlage für den Auftraggeber (Vorschlag E-G3-12): Commit-Latenz während des Checkpoints

**Frage:** Nach E-G3-11 halten alle Lesewege ihr Budget mit Abstand, PostgreSQL ist kaum gedrosselt. Über 80 % des Budgets liegen nur die Schreibwege, und zwar wegen einzelner Commits, die während des Checkpoints 100–300 ms dauern. Was soll vor dem Probelauf geschehen?

| Option | Inhalt | Wirkung (Beleg / Schätzung) | Aufwand (Schätzung) |
|---|---|---|---|
| **A (empfohlen)** | Kurze Diagnose der Commit-Latenz unter Sperre, ohne Code-, Budget- oder Profiländerung: je ein warmer Lauf S baseline und S runtime-b mit `track_wal_io_timing = on` und `log_checkpoints = on` nur im Diagnose-Overlay, Mitschrift von `/proc/pressure/io` und den Schreibzeiten der NVMe (`/proc/diskstats`) jede Sekunde; dazu `pg_test_fsync` im PostgreSQL-Image auf der testbox-Platte vor und nach den Läufen | trennt „Platte der testbox“ von „PostgreSQL-Konfiguration des Profils“; zeigt, ob die Spitzen an den Checkpoint gebunden sind (Beleg heute nur über die Zeitpunkte der Sperrwartefälle) | 0,1–0,2 PT, rund 20 min Messzeit |
| B | Probelauf wie geplant (Aufgabe 48 Wdh., drei Läufe je Suite) | reißt nach heutigem Stand an Schreibwegen; Ausgang regulär Vorlage E-G3-7. Liefert drei Läufe für die Streuung, aber keine Ursache | Messzeit ~1 Tag Wanduhr, 0,1 PT Auswertung |
| C | Checkpoint-Einstellungen der Messprofile ändern (z. B. `checkpoint_timeout`, `max_wal_size`, `checkpoint_completion_target`), danach Probelauf | Schätzung: weniger oder flachere Spitzen im Messfenster; ändert die Messumgebung der formalen Reihe und bräuchte einen Nachtrag zu ADR 0002 (Profil S), ohne dass die Ursache belegt ist | 0,2–0,3 PT plus ADR-Nachtrag |
| D | Messumgebung entlasten: Platz auf der testbox schaffen (Ziel > 20 % frei) oder die Volumes auf eine andere Platte legen, danach Probelauf | wirkt nur, wenn A die Platte als Ursache belegt; berührt fremde Daten auf testbox nicht ohne Freigabe | abhängig von A |

Nicht empfohlen ohne eigenen ADR: `synchronous_commit = off` oder `commit_delay` im Profil; das ändert die Dauerhaftigkeitszusage und damit, was gemessen wird.

Empfehlung A: Sie kostet wenig, ändert weder Code noch Budget noch Profil und entscheidet, ob B mit unveränderter Umgebung Sinn hat (Spitzen zufällig oder durch die Platte: dann D und danach B) oder ob die Konfiguration des Profils die Ursache ist (dann C als Vorlage mit Beleg). Danach Probelauf. Die Aufgaben 49 und E-G3-7 bleiben bis dahin offen; eine Bündelung von `migrate_batch` (E-G3-7) verkürzt zwar die Zahl der Commits je Stapel, lässt aber das Ende bei `update_title`, `rerank`, `transition` und `start` unberührt.

## Volumes und Ablage

- Schreibspuren nach beiden Läufen (59 und 60 zusammen, `dataset-*-after.txt`): baseline 807 angelegte Tickets, 2 319 geänderte Titel, heißes Projekt 20 639; runtime-b 1 055 angelegt, 2 004 Titel, heißes Projekt 20 857, 27 223 Workflow-Zeilen mit Revision > 1. Abweichung `status_key` auf beiden Volumes 0. `pg_stat_statements` ist wieder entfernt; sonst wurde an den Volumes nichts geändert, `protrack-perf-runtime-a` nicht berührt.
- `results/2026-12-13/` enthält die Messdateien der beiden Läufe; sie sind keine Messreihe im Sinne von ADR 0002. Keine Datei ist größer als 300 KB, daher keine komprimiert.
- Auf testbox lag `~/work/protrack-diagnose/tor2-e1a-2026-12-13` aus Aufgabe 58: Teilmenge der im Repo committeten Dateien mit gleichem Inhalt (md5 geprüft), gelöscht.
