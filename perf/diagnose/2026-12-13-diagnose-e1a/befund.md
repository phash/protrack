# Diagnose nach dem Umbau E-1a (Aufgabe 59), 2026-12-13

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 59. Freigegeben durch E-G3-6, Nachtrag 2026-12-12. Nicht gewertet. Stand: `main` bei `2565c7f` (nach Tor 2, Migrationen bis V0020), Datensatz `arch-1m` (Seed 1) auf den in Aufgabe 58 neu erzeugten Volumes `protrack-perf-baseline` und `protrack-perf-runtime-b`.

Skripte unter `skripte/`: `diagnose-e1a.sh` (Ablauf), `lauf-mit-statements.sh` (ein warmer Lauf mit Mitschnitt von `pg_stat_statements` alle 15 s), `stats-check.sql` (Statistikzustand der Volumes), `dataset-protocol.sql` (unverändert aus Aufgabe 58), `auswertung.py` (Messfenster, `cpu.stat`, Anteile je Abfrage; Ausgabe `auswertung.txt`). Gelaufen auf testbox in `tb-run 'protrack:diagnose-e1a (cachytop)'`, Ausgabe `diagnose-e1a-lauf.log`.

## Ablauf

1. **Statistikzustand vor den Läufen** (`stats-<suite>-before.txt`), ohne Sperre, nur lesend.
2. **Sperre** nach E-G3-10 (`perf/scripts/testbox-lock.sh`): 19 min Warten (17:14:41 bis 17:33:52 UTC), danach liefen nur der eigene Slot und drei Platzhalter (`S-*-tb-status.txt`: 16 Proben je Lauf, kein fremder Slot). `testbox_still_locked` nach beiden Läufen wahr, danach Platzhalter beendet.
3. **Je ein warmer Lauf** S baseline (17:34:47 UTC) und S runtime-b (17:42:47 UTC) mit `perf/scripts/diagnose.sh --instrumented` wie `perf/diagnose/2026-12-11/skripte/pipeline.sh` (`:perf:measure -Pstate=warm -Prun=1`, Sperrprotokoll `-Plockdiag`, Ergebnisdateien unter `results/2026-12-13/`, nicht unter `perf/results`). Zusätzlich zu `diagnose.sh` (`cpu.stat` jede Sekunde, `/proc/pressure/cpu`, `tb-status`, `auto_explain` ab 200 ms, `pg_stat_statements` am Ende) schreibt `lauf-mit-statements.sh` die Zähler von `pg_stat_statements` alle 15 s mit (`*-statements-snapshots.tsv`, Texte in `*-statements-texts.tsv`), damit das Messfenster herausgeschnitten werden kann. `/proc/stat` des Hosts jede Sekunde (`host-cpu.tsv`), `docker stats` vor und nach jedem Lauf (`docker-stats-*.txt`).
4. **Danach** je Volume ohne Instrumentierung: `DROP EXTENSION pg_stat_statements` in der Datenbank `postgres` (hatte `diagnose.sh --instrumented` angelegt; `after-<suite>-drop-extension.txt`), Datensatzprotokoll (`dataset-<suite>-after.txt`) und Statistikzustand (`stats-<suite>-after.txt`). `pg_extension` zeigt danach wieder nur `ltree` und `plpgsql`.

Ein erster Versuch (`diagnose-e1a-versuch1.log`) maß nichts: `diagnose.sh` verweigerte beide Läufe, weil die Datei mit `docker stats` das Präfix des Lauf-Labels trug (`files … exist already`). Er hielt die Sperre 4 s und startete nur die Container für die Statistikprüfung und Schritt 4. Der zweite Versuch lief mit umbenannten Dateien (`docker-stats-<label>-*.txt`) und frischem Ausgabeordner.

**Messfenster:** Der Lasttreiber verwirft die ersten 120 s (`LoadDriver`, `warmupSec`); ausgewertet ist `[startedAt + 120 s, startedAt + durationSec]` aus der Ergebnisdatei, also 300 s. `cpu.stat` liegt sekundengenau vor, `pg_stat_statements` auf ±8 s (Schnappschüsse alle 15 s; benutzt 17:36:40–17:41:50 bzw. 17:44:48–17:49:48 UTC).

## Hinweis aus Aufgabe 58: leere Zähler im Volume baseline

Vor dem Lauf (`stats-baseline-before.txt`): `n_live_tup` = 0 in allen elf Tabellen mit Zeilen, keine Zeitpunkte für `vacuum`/`analyze`, `pg_stat_database.stats_reset` leer. Die Planer-Statistik ist vollständig: `pg_class.reltuples` stimmt (1 100 000 für die vier Tickettabellen), `pg_stats` hat für jede Spalte einen Eintrag (z. B. 15 für `work_item`), `relallvisible` 99,7–100 %. Kleine Zähler (`n_dead_tup` 8–20, `n_ins_since_vacuum` 8) stammen aus den EXPLAIN-Läufen von Tor 2.

Stört das die Diagnose? Nein, nach den Daten:

- Autovacuum entscheidet über `pg_class.reltuples` (intakt) und die seit dem Verlust neu gezählten Änderungen. Die Schwellen sind auf beiden Volumes gleich (`work_item`: Analyze nach 50 + 0,1 × 1,1 Mio. ≈ 110 000 Änderungen, Vacuum nach ≈ 220 000 toten Zeilen); kein Lauf erreicht sie. In beiden Läufen gab es nur Autovacuum/Autoanalyze auf kleinen Tabellen: baseline `work_item_number_seq` (Autoanalyze 17:40:36), runtime-b `dependency` (Autovacuum 17:42:36, vor dem Messfenster). Auf den großen Tabellen lief in keinem Volume etwas.
- Die Zähler überstehen das Stoppen des S-Containers: `n_dead_tup` von `work_item` stieg in baseline von 12 vor auf 601 nach dem Lauf, über drei Container-Neustarts. Der Verlust ist also einmalig nach dem Erzeugen entstanden; die Deutung aus Aufgabe 58 (M-Container nach dem Erzeugen nicht sauber beendet, Schätzung) bleibt unbestätigt, aber plausibel.
- `ANALYZE` ist nicht nötig: Die Planer-Statistik ist da, und die Zeilenschätzungen in `auto_explain` passen dazu (z. B. `work_item_project_id_number_key` 733 Zeilen generisch). Folge der leeren Zähler bleibt nur `n_live_tup` = 0 in baseline bis zum nächsten Vacuum oder Analyze. Am Volume wurde nichts repariert.

## Ergebnis: CPU je Abfrage im Messfenster

`total_exec_time` aus `pg_stat_statements` ist Wanduhrzeit im Executor. Bei gedrosseltem PostgreSQL enthält sie das Warten auf die nächste CFS-Periode; die Summe liegt deshalb weit über der CPU-Zeit (baseline 4 522 s Ausführung gegen 301 s CPU). Als zweites Maß dient der Anteil an `shared_blks_hit` (alle Lesezugriffe trafen den Cache, `shared_blks_read` ≈ 0). „CPU geschätzt“ ist die CPU-Zeit des Containers im Fenster mal Anteil an den Buffer-Hits (Schätzung, nicht gemessen).

### S baseline (PostgreSQL 301 s CPU in 301 s, 1,00 CPU)

| Rang | Operation | Abfrage | Aufrufe | Mittel ms | Ausführung s (Anteil) | Buffer-Hits (Anteil) | Hits je Aufruf | CPU geschätzt |
|---|---|---|---|---|---|---|---|---|
| 1 | `workitem.list`, Folgeseite (Keyset) | `… v_workflow_item_v2 wf … AND w.project_id = $3 AND wf.project_id = $4 AND (w.number, w.id) > ($5, $6) ORDER BY w.number, w.id LIMIT $7` | 446 | 7 926 | 3 535 (78,2 %) | 118,2 Mio. (84,5 %) | 265 000 | ≈ 255 s |
| 2 | `workitem.count` | `SELECT count(*) … v_workflow_item_v2 wf … AND wf.project_id = $4 AND wf.status_category = $5` | 196 | 3 192 | 626 (13,8 %) | 19,5 Mio. (13,9 %) | 99 000 | ≈ 42 s |
| 3 | `gantt.load`, Abhängigkeiten | `SELECT d.* FROM v_planning_dependency_v1 d …` | 204 | 838 | 171 (3,8 %) | 0,21 Mio. (0,1 %) | 1 000 | < 1 s |
| 4 | `gantt.load`, Plan | `SELECT s.* FROM v_planning_schedule_v1 s …` | 203 | 371 | 75 (1,7 %) | 0,10 Mio. (0,1 %) | 480 | < 1 s |
| 5 | `board.load` | `… JOIN v_agile_item_v2 a … ORDER BY a.status_key, a.rank LIMIT 500` | 402 | 167 | 67 (1,5 %) | 1,67 Mio. (1,2 %) | 4 160 | ≈ 4 s |
| 6 | Sperrprotokoll (Diagnose) | `SELECT l.pid, l.waitstart … FROM pg_locks …` | 4 190 | 4,7 | 20 (0,4 %) | – | – | – |
| 7 | `workitem.list`, erste Seite | wie 1 ohne Keyset-Bedingung | 403 | 40 | 16 (0,4 %) | 0,20 Mio. (0,1 %) | 490 | < 1 s |
| 8 | `workitem.update_title` | `UPDATE work_item SET title …` | 569 | 7,7 | 4,4 (0,1 %) | 0,01 Mio. | 20 | – |
| 9 | `agile.rerank` | `UPDATE work_item_agile SET rank …` | 405 | 4,9 | 2,0 | – | – | – |
| 10 | `workitem.create` | `INSERT INTO work_item …` | 196 | 9,1 | 1,8 | – | – | – |
| 11 | `workitem.get` | `SELECT w.*, wf.status_key, … ` | 1 162 | 1,2 | 1,4 | 0,04 Mio. | 38 | – |
| 12 | `workitem.create` | `INSERT INTO work_item_workflow …` | 196 | 6,1 | 1,2 | – | – | – |
| 13 | `workitem.create` | `UPDATE work_item_number_seq … RETURNING` | 196 | 2,6 | 0,5 | – | – | – |
| 14 | `workitem.create` | `INSERT INTO work_item_agile …` | 196 | 1,1 | 0,2 | – | – | – |
| 15 | `workitem.create` | `INSERT INTO work_item_schedule …` | 196 | 0,7 | 0,1 | – | – | – |

### S runtime-b (PostgreSQL 159 s CPU in 301 s, 0,53 CPU)

| Rang | Operation | Abfrage | Aufrufe | Mittel ms | Ausführung s (Anteil) | Buffer-Hits (Anteil) | Hits je Aufruf | CPU geschätzt |
|---|---|---|---|---|---|---|---|---|
| 1 | `workitem.list`, Folgeseite (Keyset) | wie baseline Rang 1 | 369 | 748 | 276 (90,8 %) | 122,9 Mio. (96,4 %) | 333 000 | ≈ 153 s |
| 2 | `board.load` | wie baseline Rang 5 | 732 | 16,2 | 11,8 (3,9 %) | 3,21 Mio. (2,5 %) | 4 390 | ≈ 4 s |
| 3 | Sperrprotokoll (Diagnose) | `SELECT l.pid, l.waitstart … FROM pg_locks …` | 23 861 | 0,25 | 6,0 (2,0 %) | – | – | – |
| 4 | `transition`, `migrate_batch` | `UPDATE work_item_workflow SET status_id …` | 23 959 | 0,12 | 2,9 (1,0 %) | 0,62 Mio. (0,5 %) | 26 | < 1 s |
| 5 | `workitem.list`, erste Seite | wie baseline Rang 7 | 362 | 4,2 | 1,5 (0,5 %) | 0,18 Mio. (0,1 %) | 490 | < 1 s |
| 6 | Listener (ADR 0008) | `UPDATE work_item_agile SET status_key = $1 … IS DISTINCT FROM $3` | 24 336 | 0,06 | 1,5 (0,5 %) | 0,13 Mio. (0,1 %) | 5 | < 1 s |
| 7 | `transition`, `migrate_batch` | `SELECT … FROM work_item_workflow … FOR UPDATE` | 23 959 | 0,04 | 1,0 (0,3 %) | 0,14 Mio. | 6 | – |
| 8 | Projektor `statusBelongsToVersion` | `SELECT count(*) FROM workflow_status s JOIN workflow_definition_version v …` | 24 336 | 0,04 | 1,0 (0,3 %) | 0,10 Mio. | 4 | – |
| 9 | `workitem.get` | wie baseline Rang 11 | 1 451 | 0,5 | 0,7 | 0,05 Mio. | 38 | – |
| 10 | `workitem.update_title` | `UPDATE work_item SET title …` | 730 | 0,7 | 0,5 | – | – | – |
| 11 | `workflow.start` (Anlegen) | `INSERT INTO work_item …` | 377 | 0,7 | 0,3 | – | – | – |
| 12 | `workflow.transition` | `SELECT … FROM work_item_workflow WHERE work_item_id = $1` | 2 959 | 0,06 | 0,2 | – | – | – |
| 13 | `migrate_batch`, Cursor | `SELECT w.work_item_id FROM work_item_workflow w … LIMIT $3` | 84 | 1,4 | 0,1 | 0,02 Mio. | 200 | – |
| 14 | `workflow.start` | `INSERT INTO work_item_workflow … ON CONFLICT …` | 377 | 0,3 | 0,1 | – | – | – |
| 15 | – | `BEGIN` | 27 749 | 0,003 | 0,1 | – | – | – |

Die Top 15 über den ganzen Lauf (inklusive Aufwärmen der Verbindungen nach E-G3-9) stehen in `auswertung.txt` und, mit 60 Zeilen und Query-Text, in `S-<suite>-warm-1-statements.txt`. Die Reihenfolge der ersten Ränge ist dieselbe.

## Drosselung je Lauf (`cpu.stat` des PostgreSQL-Containers, Profil S = 1 CPU)

| Lauf | Spanne | Perioden | gedrosselt | Anteil | gedrosselte Zeit | CPU-Zeit | CPU im Mittel |
|---|---|---|---|---|---|---|---|
| S baseline | Messfenster (301 s) | 3 014 | 3 014 | 100,0 % | 1 458 s | 301,4 s | 1,00 |
| S baseline | ganzer Lauf (461 s) | 4 550 | 4 228 | 92,9 % | 2 021 s | 446,3 s | 0,97 |
| S runtime-b | Messfenster (301 s) | 3 005 | 1 033 | 34,4 % | 225 s | 159,0 s | 0,53 |
| S runtime-b | ganzer Lauf (468 s) | 4 622 | 1 586 | 34,3 % | 308 s | 255,9 s | 0,55 |

Die JVM des Lasttreibers wurde nie gedrosselt (0,15–0,21 CPU laut Cgroup, eigene CPU-Zeit 0,04–0,08). Host: belegte CPU im Fenster 1,55 (baseline) bzw. 1,00 (runtime-b) von 6, also neben PostgreSQL und JVM rund 0,3 CPU für Gradle, Docker und die Mitschnitte. `some avg10` im Mittel 95,7 % (baseline) bzw. 14,9 % (runtime-b); wie am 2026-12-11 zählt der Wert die Drosselung des eigenen Containers mit und taugt bei baseline nicht als Fremdlastmaß. Fremdlast: kein fremder Slot (Sperre gehalten); die dauerhaft laufenden Container `fanhub-*` lagen bei `docker stats` unter 8 % einer CPU zusammen.

Zum Vergleich der Probelauf vom 2026-12-12 (ohne Sperre, mit Fremdlast): Drosselung baseline 48–82 %, runtime-b 50–69 %.

## Latenzen der beiden Läufe (ms, nicht gewertet)

| Operation | Budget p95 / p99 | S baseline p95 / p99 | S runtime-b p95 / p99 | Stichproben baseline / runtime-b |
|---|---|---|---|---|
| `workitem.list` | 150 / 400 | **15 499 / 18 696** | **2 869 / 3 893** | 826 / 732 |
| `workitem.count` | 200 / 500 | **7 193 / 8 591** | – | 190 / – |
| `gantt.load` | 500 / 1 200 | **2 208 / 2 506** | – | 200 / – |
| `board.load` | 300 / 800 | **678 / 795** | 176 / 282 | 399 / 735 |
| `workitem.create` | 100 / 300 | **294 / 305** | – | 192 / – |
| `workitem.get` | 50 / 150 | **97 / 184** | **67** / 80 | 1 145 / 1 456 |
| `workitem.update_title` | 75 / 200 | **99** / 194 | 7 / 161 | 563 / 730 |
| `agile.rerank` | 75 / 200 | **97** / 185 | 4 / 105 | 399 / 381 |
| `db.lock_wait` | 50 / 250 | **207** / 207 | **109** / 109 | 6 / 10 |
| `workflow.transition` | 100 / 300 | – | 73 / 135 | – / 2 969 |
| `workflow.start` | 100 / 300 | – | 85 / 165 | – / 380 |
| `workflow.migrate_batch` | 5 000 / 10 000 | – | **6 637 / 12 403** | – / 42 |

Fett: über dem vollen Budget. 0 Fehler in beiden Läufen. Der Mix von runtime-b enthält `count`, `gantt.load` und `create` nicht.

## Deutung

**Nach dem Umbau trägt ein anderer Leseweg die CPU: die Folgeseite von `workitem.list`.** Sie verursacht 84,5 % (baseline) bzw. 96,4 % (runtime-b) aller Buffer-Hits im Messfenster, rund 265 000 bis 333 000 je Aufruf, geschätzt 0,4 bis 0,6 s CPU je Aufruf. `board.load` ist mit 4 200–4 400 Hits je Aufruf erledigt (Mittel 16 ms in runtime-b). Ohne die Folgeseite bliebe im Fenster von runtime-b geschätzt rund 6 s CPU (0,02 CPU) übrig, in baseline rund 46 s (0,15 CPU), vor allem `count`.

Ursache, aus `auto_explain` (`S-*-postgres.log.gz`, alle 633 bzw. 447 protokollierten Folgeseiten mit derselben Form): Der generische Plan schätzt den Join von `work_item` (Bedingung `w.project_id = $3`, 733 Zeilen) und `work_item_workflow` (Bedingung `wf.project_id = $4`, 2 200 Zeilen) auf **1 Zeile**, weil er die beiden Projektbedingungen als unabhängig multipliziert. Er wählt deshalb `Hash Join` über alle Workflow-Zeilen des Projekts, prüft die Rechte für jede Zeile ab der Cursor-Nummer und sortiert erst danach (`Sort` unter `Limit`). Im heißen Projekt sind das bis zu 20 000 Zeilen je Seite statt 51. Vor Aufgabe 57 gab es die Bedingung `wf.project_id` in `list` nicht; der Plan las `work_item_project_id_number_key` in Ausgabereihenfolge und brach nach 51 Zeilen ab (Tor 2 vom 2026-12-11: Folgeseite 0,4–1,1 ms bis auf einen Ausreißer; Probelauf vom 2026-12-12 unter Last: `list` p95 höchstens 271 ms, heute 2 869–15 499 ms).

**Warum Tor 2 das nicht gezeigt hat:** `perf/scripts/explain-all.sql` bindet beide Projektbedingungen an denselben Parameter (`w.project_id = $3 … AND wf.project_id = $3`), der Code an zwei (`:projectId` wird von `NamedParameterJdbcTemplate` zu `$3` und `$4`). Mit einem Parameter bildet PostgreSQL eine Äquivalenzklasse, schätzt richtig (733 Zeilen) und wählt `Nested Loop` über `work_item_workflow_pkey` mit `Incremental Sort` (Tor 2: 0,3–0,9 ms, `perf/diagnose/2026-12-13-tor2-e1a/tor2-e1a-explain-S-baseline.txt`, Abschnitt `op=workitem.list.keyset … plan=generic`). Die Angabe „`explain-all.sql` identisch zum Code“ (Aufgabe 57, Schritt 2) stimmt in diesem Punkt nicht. Für `count` ist die Form unter Last dieselbe wie in Tor 2 (Hash Join über `work_item_project_id_id_key` und `work_item_workflow_project_idx`); `count` muss ohnehin alle Zeilen des Projekts lesen.

**Schreibwege:** In runtime-b kosten alle Schreibanweisungen zusammen (Transition und `migrate_batch` mit Sperre, Projektion, Listener-UPDATE, `statusBelongsToVersion`, Anlegen) rund 7 s Ausführung (2,4 %) und rund 1,1 Mio. Buffer-Hits (0,9 %), geschätzt unter 2 s CPU im Fenster. Das neue Listener-UPDATE `work_item_agile.status_key` läuft 24 336-mal mit 0,06 ms im Mittel (0,5 % der Ausführungszeit). In baseline liegen `create` (fünf Anweisungen) bei 3,8 s Ausführung und unter 0,1 % der Hits. Kein Schreibweg trägt die CPU. Nach dem Lauf ist die Abweichung `status_key` auf beiden Volumes weiter 0 (`dataset-*-after.txt`), auch nach 23 959 Statuswechseln in runtime-b.

**Wartefälle:** 6 (baseline) und 10 (runtime-b), alle auf `UPDATE work_item_number_seq … RETURNING` (`transactionid`, einmal `tuple`), wie am 2026-12-11.

**`migrate_batch`** reißt in runtime-b das Budget (p95 6,6 s, p99 12,4 s bei 42 Stichproben). Seine Anweisungen sind billig (0,04–0,12 ms je Ticket, Cursor 1,4 ms je Stapel); ein Stapel besteht aus rund 500 Einzeltransaktionen, und PostgreSQL war in 34 % der Perioden gedrosselt, fast nur durch die Folgeseite von `list`. Welcher Anteil der Latenz von der Drosselung kommt und welcher von den Einzeltransaktionen, lässt sich erst ohne die Last von `list` trennen.

## Aufgabe 49 und E-G3-7

- **Aufgabe 49 (Schreibwege) ist vor dem Probelauf nicht nötig.** Die Zählerzeile ist weiter die einzige Quelle von `db.lock_wait`, aber `create` und `db.lock_wait` reißen nur in baseline, wo PostgreSQL in jeder Periode gedrosselt war; die Anweisungen von `create` selbst kosten unter 0,1 % der CPU. `statusBelongsToVersion` kostet 0,04 ms je Aufruf; eine Umstellung auf einmal je Stapel brächte nichts Messbares. Ob 49 nötig ist, entscheidet der Probelauf nach der Korrektur von `list` (Bedingung der Aufgabe: über 80 % des Budgets im Probelauf).
- **E-G3-7 ist vor dem Probelauf nicht einschlägig.** Die Vorlage gilt nach dem G3-Plan erst, wenn in Tor 3 nur `migrate_batch` oder leichte Operationen reißen. Heute reißt breit die Folgeseite von `list` und mit ihr alles, was in baseline auf CPU wartet.
- **Nötig vor dem Probelauf ist eine Entscheidung zu `workitem.list`.** Ohne Korrektur reißt der Probelauf nach diesem Befund breit (`list` p95 2,9–15,5 s, in baseline auch `count`, `gantt`, `board`, `create`), und es greift die Abbruchregel „Reißt Tor 3 erneut breit: Stopp nach Abbruchregel 7 des G3-Plans“, obwohl die Ursache ein Folgefehler aus Aufgabe 57 ist. Eine Vorlage folgt; umgesetzt ist nichts.

### Vorlage für den Auftraggeber (Vorschlag E-G3-11): Folgeseite von `workitem.list`

**Frage:** Seit Aufgabe 57 filtert `workitem.list` bei `projectId` zusätzlich auf `wf.project_id = :projectId`. Im generischen Plan unterschätzt PostgreSQL dadurch die Zeilen des Projekts auf 1 und liest für jede Folgeseite das ganze Projekt (bis 20 000 Zeilen, 0,4–0,6 s CPU). Wie soll `list` die Projektbedingung formulieren?

| Option | Änderung | Wirkung (Beleg / Schätzung) | Aufwand (Schätzung) |
|---|---|---|---|
| **A (empfohlen)** | In `JdbcWorkItemQueries` die Bedingung auf die Workflow-Zeile als Join-Gleichheit schreiben (`wf.project_id = w.project_id`) statt mit eigenem Parameter, für `list` und `count`. `explain-all.sql` übernimmt genau diese Form; ein Plan-Form-Test führt die Folgeseite auf einer Verbindung mehr als fünfmal aus (danach generischer Plan) und prüft: kein `Hash Join` über `work_item_workflow`, kein `Sort` über mehr als `LIMIT` Zeilen | Der Planer bildet dieselbe Äquivalenzklasse wie in `explain-all.sql` mit einem Parameter. Diese Form hat Tor 2 gemessen: Folgeseite 0,3–0,9 ms, `count` 14,9–18,1 ms (Beleg für die Form, Schätzung für den Code, bis ein EXPLAIN auf `arch-1m` mit der neuen Anweisung sie bestätigt). `count` behält den Zugriff über `work_item_workflow_project_idx` | 0,2–0,3 PT mit Test, Tor-2-Nachmessung von `list` und `count` auf `arch-1m` (unter Sperre) |
| B | `list` ohne `wf.project_id` (Form vor Aufgabe 57), nur `count` behält die Bedingung | Plan wie vor Aufgabe 57 (Tor 2 vom 2026-12-11: Folgeseite 0,4–1,1 ms generisch); `count` bleibt mit zwei Parametern wie heute | 0,2 PT mit Test und Nachmessung; weicht von Aufgabe 57, Schritt 2 ab |
| C | `list` wie `board.load` ohne serverseitig vorbereitete Anweisung (Custom-Plan) | unsicher: Auch mit festen Werten multipliziert der Planer die beiden Projektbedingungen; dazu rund 1,5 ms Planung je Aufruf | 0,3 PT, Wirkung erst zu messen |
| D | keine Änderung, Probelauf wie geplant | Probelauf reißt nach diesem Befund breit; Stopp nach Abbruchregel 7 des G3-Plans | – |

Empfehlung A: Sie behebt die Ursache (zwei Parameter für eine Bedingung), hält Code und `explain-all.sql` gleich und lässt den Zugriff von `count` über den Projektindex unverändert. B ist die kleinste Änderung, wenn der Auftraggeber `list` wieder auf den Stand vor Aufgabe 57 setzen will. Beide berühren nur `query` (kein Schreibweg, kein Projektor, keine Migration, keine Budget- oder Regeländerung). Danach: Nachmessung `list` und `count` wie Tor 2, dann Probelauf (Aufgabe 48 Wdh.).

## Volumes und Ablage

- Die Volumes tragen jetzt die Schreibspuren je eines Lastlaufs: baseline 287 angelegte Tickets, 846 geänderte Titel, heißes Projekt 20 201; runtime-b 535 angelegt, 1 009 Titel, heißes Projekt 20 424, 23 835 Workflow-Zeilen mit Revision > 1 (`dataset-*-after.txt`). `pg_stat_statements` ist wieder entfernt; sonst wurde an den Volumes nichts geändert. `protrack-perf-runtime-a` wurde nicht berührt.
- Dateien über 300 KB liegen gzip-komprimiert vor (die Server-Logs mit `auto_explain`, `*-postgres.log.gz`); `auswertung.py` liest komprimierte und unkomprimierte Dateien. `results/2026-12-13/` enthält die Messdateien der beiden Läufe; sie sind keine Messreihe im Sinne von ADR 0002.
