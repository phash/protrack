# Stufe 0 – Nacharbeit Lesewege (G3): Ausführungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Ziel:** Die eingefrorenen Lastbudgets aus ADR 0002 (`perf/budgets.json`) werden auf Profil S gehalten, also G3. Profil M steht im Bericht. Der Weg dahin: Die Rechteprüfung wird je Abfrage statt je Zeile ausgewertet (die erlaubte Menge aus Projekt und Stufe entsteht einmal), die Zugriffspfade der schweren Lesewege bekommen passende Indizes, und die Abfrage von `workflow.migrate_batch` wird indexfähig. Danach folgt eine neue, regelkonforme Messreihe. Budgets, Regel, Hardware-Richtwerte und Lastform bleiben unverändert.
**Architektur:** Modularer Monolith, Tabellenbesitz je Modul, nur `query` verbindet Views. Die Rechte stehen weiter als SQL-Fragment in derselben `WHERE`-Klausel, vor Sortierung, Paginierung und Zählung, ohne Nachfilterung in Kotlin. Erlaubte Mittel nach der Entscheidung vom 2026-12-10 („Rechteprüfung je Projekt statt je Zeile, Leseviews, Indizes"): Indizes in den Besitzer-Modulen, ein neuer Wortlaut von `AccessPredicate.workItem` bei gleicher Signatur, **neue** Leseviews `_v2` im Besitzer-Modul (additiv; jede `_v1`-View bleibt unverändert und wird weiter vom `ViewContractTest` geprüft), eine indexfähige Form von `BatchWorkflowMigrationJob.openTickets`, im Auswertewerkzeug eine Markierung für abgelöste Messreihen und ein Diagnosewerkzeug.
**Technik:** wie Stufe-0-Plan (JDK 25, Kotlin 2.4.21, Spring Boot 4.2.0, Spring Modulith, JdbcClient, PostgreSQL 18.7, Flyway, Testcontainers 2).
**Grundlage:** `docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md` (im Folgenden „Stufe-0-Plan"), `docs/roadmap.md` (Abschnitt 5, G3), ADR 0002, ADR 0003 („Folgen"), `docs/nachweise/stufe-0-nachweisbericht.md`, Messartefakte unter `perf/results/2026-12-07` und `perf/results/2026-12-08`.

Dieser Plan ergänzt den Stufe-0-Plan um die Aufgaben 41 bis 51. Er ändert keine der Aufgaben 1 bis 40. Seine Festlegungen zu Plan-Kopf und Auswertung gehen erst nach Entscheidung des Auftraggebers (Aufgabe 41) in den Stufe-0-Plan ein. Wo dieser Plan von „Schätzung" spricht, ist die Zahl nicht gemessen.

## Entscheidung des Auftraggebers (2026-12-10)

Wortlaut aus ADR 0003, „Folgen": Nacharbeit an den Lesewegen (Rechteprüfung je Projekt statt je Zeile, Leseviews, Indizes) in Stufe 0, danach neue Messung. Die Budgets bleiben eingefroren, die Hardware-Richtwerte bleiben. Stufe 1 beginnt erst, wenn G3 nach der Nacharbeit gehalten ist.

Daraus folgt für diesen Plan:

- Kein Budget, keine Schwelle, keine Regel wird geändert. Eingefroren sind `perf/budgets.json` (sha256 `fd5555…c81e`), `RuntimeRule.kt` mit `perf/migration-error-cases.json` (ruleSha `b649d1…e908c`) und `web/perf/gantt-thresholds.json` (`5d3e6c…cd38`), dazu ADR 0002, 0003 und 0005 im angenommenen Inhalt.
- Die Hardwareprofile S und M (Messregel 2), Pool S30/M105, `max_connections` S100/M150, PostgreSQL-Standard einschließlich JIT und Autovacuum, Datensatz `arch-1m` mit Seed 1 und die Lastform aus ADR 0002 und `LoadProfile` bleiben unverändert. Die Definition der gemessenen Operationen in `KernelOperations` (was `board.load` usw. liest und in welcher Ordnung) bleibt ebenfalls; der Rechte-Wortlaut darin wechselt nur über `AccessPredicate`.
- Rohergebnisse unter `perf/results` werden nie überschrieben, gelöscht oder von Hand bearbeitet.
- Kein Stück aus Stufe 1 wird vorgezogen: keine Rechteverwaltung und kein Schutz von `security_level` (S1-1b), kein Abfragemodell oder SQL-Übersetzer (S1-5), keine Tabelle oder Board als App-Funktion (S1-6a, S1-6b), keine REST-API.

## Ausgangslage

Basismessung 2026-12-07 (Commit `fc0b663`, Ordner `perf/results/2026-12-07`) und Vergleichsmessung 2026-12-08 (Variante B, Commit `0cb4351`, `perf/results/2026-12-08`). Wertung nach ADR 0002: nur warme Läufe, Maximum über drei Läufe, über G3 entscheidet Profil S. Faktor = gemessenes p95 ÷ Budget-p95.

| Operation | Budget p95/p99 (ms) | S p95 (ms) | Faktor S | M p95 (ms) | Faktor M | Suite |
|---|---|---|---|---|---|---|
| `workitem.count` | 200/500 | 73 302 | 367 | 137 809 | 689 | baseline |
| `board.load` | 300/800 | 73 591 | 245 | 141 379 | 471 | baseline |
| `gantt.load` | 500/1200 | 30 325 | 61 | 60 806 | 122 | baseline |
| `workitem.get` | 50/150 | 303 | 6,1 | 681 | 13,6 | baseline |
| `workitem.create` | 100/300 | 597 | 6,0 | 1 373 | 13,7 | baseline |
| `workitem.list` | 150/400 | 586 | 3,9 | 1 049 | 7,0 | baseline |
| `db.lock_wait` | 50/250 | 190 | 3,8 | 888 | 17,8 | baseline |
| `workitem.update_title` | 75/200 | 196 | 2,6 | 393 | 5,2 | baseline |
| `agile.rerank` | 75/200 | 194 | 2,6 | 396 | 5,3 | baseline |
| `workflow.transition` | 100/300 | 203 | 2,0 | 484 | 4,8 | runtime-b |
| `workflow.start` | 100/300 | 194 | 1,9 | 504 | 5,0 | runtime-b |
| `workflow.migrate_batch` | 5000/10000 | 76 188 | 15 | 88 290 | 18 | runtime-b |
| `db.lock_wait` | 50/250 | 208,5 | 4,2 | 804,6 | 16,1 | runtime-b |
| `planning.recalculate` (5 000 Aufgaben) | 1000/2000 | 358,6 | gehalten | – | – | rechenkern |

Auf S halten nur diese p99-Werte das Budget: `db.lock_wait` baseline (190,4 von 250), `db.lock_wait` runtime-b (208,5 von 250), `workflow.transition` runtime-b (298,1 von 300, also 99 %) und `workflow.start` runtime-b (292,6 von 300, 98 %). Die beiden letzten liegen weit über der Tor-3-Grenze von 80 %. Alle übrigen p99-Werte dieser Zeilen reißen das Budget. In allen Läufen gab es 0 Fehler.

Weitere Befunde, die die Neumessung betreffen:

- **Starke Streuung zwischen Läufen.** Gleicher Commit, gleiche Daten, `testbox` fast leer (CPU-Druck 1,14 %). Trotzdem lag `board.load` in S-warm-1 bei p95 15 302 ms mit 3 277 Operationen, in S-warm-3 bei 73 591 ms mit 796 Operationen. Variante B zeigt dasselbe Bild (B-S-warm-1: 65 708 ms; warm-2 und warm-3: 3 612 und 4 300 ms). Weil das Maximum über drei Läufe zählt, entscheidet der langsame Modus. Die Ursache ist ungeklärt.
- **Auch die schnellen Läufe reißen Budgets.** In B-S-warm-2 und -3 (kaum CPU-Konkurrenz von außen) lagen: `migrate_batch` p95 9 896 und 9 510 ms, p99 10 476 und 12 398 ms (Budget 5 000/10 000); `workitem.get` p95 84 und 86 ms (Budget 50); `update_title` 80 und 83 ms (Budget 75); `rerank` in warm-3 79 ms (Budget 75); `transition` 86 und 88 ms (über der Tor-3-Grenze von 80 ms). Die p50 dieser leichten Operationen lagen dabei unter 1 ms. p95 nahe 80–90 ms bei p50 unter 1 ms passt zur CFS-Periode von 100 ms (Drosselung), ist aber nicht gemessen. Der Mix von runtime-b enthält `board.load` mit 10 % (p95 dort 3 611 bzw. 4 300 ms); die Entlastung aus Aufgabe 45 wirkt also auch hier. Ob sie reicht, ist offen.
- **Fremdlast bei der Vergleichsmessung.** Die Messung vom 2026-12-08 lief neben anderen Aufträgen auf `testbox` (CPU-Druck bis 84,6 %). Sie gilt nach Entscheidung des Auftraggebers „mit Vermerk".
- **Wenige Stichproben bei zwei Größen.** `db.lock_wait` hat auf S je warmem Lauf 1 bis 6 Stichproben (baseline) bzw. 4 bis 7 (runtime-b); p95 ist damit praktisch das Maximum. Bei `workflow.migrate_batch` stammt der G3-Wert aus B-S-warm-1 mit 5 Stichproben (warm-2 und -3: je 41).

## Ursachen mit Belegen

Belegt heißt: aus EXPLAIN-Protokollen oder Code abgelesen. Abgeleitet heißt: aus Zahlen oder Quelltext gefolgert, nicht gemessen.

1. **Rechteprädikat je Zeile (belegt; Mechanismus abgeleitet).** `AccessPredicateSql.workItem` erzeugt ein `EXISTS`, dessen Bezug auf die äußere Zeile teils im `JOIN … ON` steht (`sl.id = $itemAlias.security_level_id`, `app/src/main/kotlin/org/protrack/query/internal/AccessPredicateSql.kt:11`), teils im `WHERE` (`rg.project_id = $itemAlias.project_id`, Zeile 13). PostgreSQL wandelt ein `EXISTS` nur dann in einen Semi-Join um, wenn außer dem `WHERE` kein Teil der Unterabfrage auf die äußere Abfrage verweist (`convert_EXISTS_sublink_to_join` liefert sonst NULL). Deshalb bleibt es ein `EXISTS(SubPlan 1)`, das je Zeile läuft: bei `board.load` und `workitem.count` `loops=20998`, also eine Ausführung je Ticket des heißen Projekts, mit rund 375 000 Buffer-Hits je Abfrage. Das sind rund 98 % der Hits im Indexscan auf `work_item` (`perf/results/2026-12-07/logs/explain-baseline.txt:52-130`, `:566-636`, `:764-924`, `:1278-1348`). Ein reines Projekt-`EXISTS` reicht semantisch nicht: Die Stufen unterscheiden sich je Ticket, im Plan stehen `Rows Removed by Filter: 456`. Dass das Verschieben der Bedingung ins `WHERE` den Semi-Join tatsächlich ermöglicht, belegt erst der Plan-Form-Test (Aufgabe 47).
2. **Seq Scans über 1,1 Mio. Zeilen (belegt).** Die Teiltabellen `work_item_agile` und `work_item_workflow` haben kein `project_id`. Der Planer wählt bei `board.load` einen Seq Scan über `work_item_agile` (45–75 ms) mit Hash Join und sortiert dann alle 20 542 Zeilen vor `LIMIT 500`. Bei `count` wählt er einen Seq Scan über `work_item_workflow` mit Hash über 500 576 Zeilen, der bei `work_mem` 4 MB auf die Platte ausläuft (Batches 4, temp 2 012 Blöcke).
3. **JIT (belegt).** Die Plankosten liegen weit über `jit_above_cost` (heute 557 949 bei `board.load`, `explain-baseline.txt:55`). JIT kostet 140–270 ms je schwerer Abfrage. Ohne JIT und mit V0016 sinkt `board.load` nur auf 391–439 ms und `count` auf 442–480 ms (`explain-variants.txt`). Der Kern aus Punkt 1 und 2 bleibt.
4. **CPU-Sättigung als Folge (abgeleitet).** Grob aus Last-Mix und EXPLAIN-Zeiten geschätzt, braucht S etwa 2,7 CPU bei 1 vorhandenen, M etwa 10–11 bei 2. `update_title` und `rerank` sind PK-Updates ohne Prädikat. Ihre p50 liegen in den schnellen Läufen bei 0–15 ms, in den langsamen (baseline S-warm-2 und -3) aber bei 86–87 ms (`update_title` warm-2: 11 ms). Die p95 häufen sich bei Vielfachen von etwa 100 ms (CFS-Periode der Container-Quote). Das spricht für Drosselung und gegen Sperren. Gemessen ist das nicht, `cpu.stat` fehlt. Dieselbe Erklärung wird für `get`, `list`, `create`, `transition` und `start` angenommen.
5. **`migrate_batch` (belegt, Anteil abgeleitet).** `BatchWorkflowMigrationJob.openTickets` filtert auf `w.definition_version_id`. Dafür gibt es keinen Index (V0007 hat nur PK und `work_item_workflow_status_idx`). Die Bedingung `CAST(:after AS uuid) IS NULL OR w.work_item_id > :after` (`BatchWorkflowMigrationJob.kt:76`) verhindert im generischen Plan einen Range-Scan auf `work_item_id`. Bei genau 500 offenen Tickets läuft die Abfrage zweimal, weil die Schleife erst bei `batch.size < batchSize` endet. Dazu kommen 500 Einzeltransaktionen mit `FOR UPDATE`, `statusBelongsToVersion` und `UPDATE`, also 500 Commits mit WAL-Flush. Auch in den schnellen Läufen von runtime-b lag der Stapel bei p95 rund 9,5–9,9 s; die Seq Scans erklären das nicht allein. Kandidaten sind Warten auf CPU bei rund 1 500 Statements je Stapel und die Commit-Kosten (Schätzung, nicht gemessen). Für `openTickets` gibt es kein EXPLAIN.
6. **`db.lock_wait` (nicht belegt).** Im Code gibt es keine Projektsperre, keinen Advisory Lock und kein `LOCK TABLE`. Kandidat ist die Zählerzeile `work_item_number_seq` des heißen Projekts. `create` im Lasttreiber sperrt sie per `UPDATE … RETURNING` und hält sie über vier `INSERT` samt Trigger bis zum Commit (`perf/.../KernelOperations.kt:140-195`). Ihre Haltedauer wächst unter CPU-Sättigung. Weitere Kandidaten sind `FOR UPDATE` in `fire` und `migrate` sowie FK-Prüfungen. Der `LockWaitSampler` speichert weder `locktype` noch Query und sieht Wartezeiten unter 10 ms nicht.
7. **Messweg (belegt).** `workitem.list` und `count` laufen über den App-Code (`JdbcWorkItemQueries`, von `KernelOperations` aufgerufen). `workitem.get`, `board.load`, `gantt.load`, `create`, `update_title` und `rerank` sind eigenes SQL in `perf/.../KernelOperations.kt`. Die Lesewege darin nutzen dasselbe `AccessPredicate`. `create` vergibt die Nummer anders als die App (`JdbcWorkItemNumbers` nutzt `INSERT … ON CONFLICT DO UPDATE`). `perf` hängt von `:app` ab, nicht umgekehrt.

## Maßnahmen je Operation

| Operation | Maßnahme | Erwartung (Schätzung, ohne Last) | Aufgabe |
|---|---|---|---|
| alle Lesewege | Rechteprädikat ohne Korrelation außerhalb des `WHERE` (Wortlaut unten, Option A): die erlaubte Menge wird einmal je Abfrage berechnet statt 20 998-mal | Rechte-Teilbaum läuft unabhängig von der Ticketzahl wenige Male; rund 375 000 Buffer-Hits weniger je schwerer Abfrage | 45, 47 |
| `board.load` | nach 45 Plan prüfen; Ziel Nested Loop über die vorhandenen PKs der Teiltabellen statt Seq Scan mit Hash. Kein zusätzlicher Index auf `work_item_agile` (der PK erlaubt die Probe schon). Der Sort über rund 20 500 Zeilen bleibt; reicht das nicht, Vorlage E-1 | Ziel ≤ 50 ms; ob JIT wegfällt, ist offen und wird geprüft | 45, 47 |
| `workitem.count` | nach 45 Plan prüfen; Ziel Nested Loop über PK von `work_item_workflow` ohne Hash-Spill. Index `work_item_workflow (work_item_id) INCLUDE (status_id)` nur, wenn der Plan-Form-Test ihn verlangt. `work_mem` bleibt | Ziel ≤ 40 ms, kein temp | 45, 46, 47 |
| `gantt.load` | V0016 bleibt; beide Rechteprüfungen der Abhängigkeitsabfrage (für `w` und `w2`) nutzen den neuen Wortlaut. Index `dependency (successor_id)` nur, wenn EXPLAIN ihn verlangt | Planteil bleibt bei rund 58 ms, Abhängigkeitsteil unter 30 ms statt 84–131 ms | 45, 46 |
| `workitem.get`, `workitem.list` | keine eigene Maßnahme; sie profitieren von der frei werdenden CPU | p95 fällt mit der Entlastung (Hypothese aus Ursache 4; die schnellen B-Läufe mit p95 84–86 ms bei `get` zeigen, dass das nicht sicher ist) | 44, 48 |
| `update_title`, `rerank`, `transition`, `start` | keine Codeänderung; Prüfung der Hypothese CPU-Sättigung über `cpu.stat`, Messung je Transaktion ohne Last und Plan von `statusBelongsToVersion`. Reichen sie in Tor 3 nicht: Vorlage E-G3-7 | wie oben | 43, 44, 48 |
| `workflow.migrate_batch` | Index `work_item_workflow (definition_version_id, work_item_id)`; in `openTickets` das `OR` durch die Nil-UUID als Startwert ersetzen (`w.work_item_id > :after`, erster Stapel mit `00000000-0000-0000-0000-000000000000`). Die Schleife bleibt; die zweite Abfrage bei genau 500 Treffern bleibt, wird aber billig. Die 500 Einzeltransaktionen bleiben (Fehlerisolation je Ticket) | `openTickets` ≤ 20 ms. Ob der Stapel unter 5 000/10 000 ms fällt, ist **nicht** absehbar: auch die schnellen Läufe lagen bei p95 9,5–9,9 s. Aufgabe 44 misst die Kosten je Ticket und je Commit; liegt der Stapel ohne Last über 4 000 ms, Vorlage E-G3-7 | 44, 46 |
| `workitem.create`, `db.lock_wait` | zuerst belegen (Sperrprotokoll im Diagnoselauf). Umbau nur bei Beleg und nur in der Form aus Aufgabe 49 | Zählerzeile wird nur noch wenige ms gehalten (Schätzung) | 43, 44, 49 |
| JIT, Pool, PG-Konfiguration | keine Änderung. Ob JIT ohne Konfigurationsänderung wegfällt, prüft ein Plan-Form-Test; fällt es nicht weg, geht das als Vorlage an den Auftraggeber | – | 47 |

**Vorlage E-1 (nur nach Entscheidung des Auftraggebers, E-G3-3):** Verfehlt `board.load` an Tor 2 das Ziel, weil der Sort über rund 20 500 Zeilen bleibt, gibt es keinen Zugriffspfad in Ausgabereihenfolge innerhalb der Regeln: `board.load` sortiert nach `wf.status_key, a.rank`. `status_key` gehört dem Modul `workflow`, `rank` dem Modul `agile`. Ein Index über beide Spalten braucht eine Kopie über die Modulgrenze; die verbietet Abbruchregel 10. Die Vorlage nennt deshalb nur diese Wege mit Kosten:

- **E-1a Regelausnahme:** `status_key` als gepflegte Kopie in `work_item_agile` (Pflege im Schreibweg von `workflow` über ein Ereignis an `agile`), dazu `project_id`; Index `(project_id, status_key, rank) INCLUDE (security_level_id)` im Modul `agile`, Zugriff über eine neue View `v_agile_item_v2`. Bricht den Tabellenbesitz für eine Spalte und verteuert `transition` (Budget 100 ms, heute schon knapp). Schätzung 3–5 PT.
- **E-1b Sortierung je Modul:** Nur `project_id` in die Teiltabellen (kein fremdes Ordnungsmerkmal), Index `work_item_agile (project_id, rank)` über eine View `_v2`; der Sort über `status_key` bleibt, die Zeilenzahl sinkt nicht. Wirkung unsicher; nur sinnvoll, wenn Tor 2 zeigt, dass der Join und nicht der Sort die Kosten trägt. Schätzung 2–3 PT.
- **E-1c Stopp:** keine Strukturänderung, Vorlage nach Abbruchregel 7.

Eine Änderung der Abfrage von `board.load` selbst (z. B. Laden je Statusspalte) ist keine Option dieses Plans: Sie änderte die gemessene Operation. Ausdrücklich nicht vorgesehen ist eine Projektionstabelle im Besitz von `query`, die Trigger aus vier fremden Modulen füllen (bricht den Tabellenbesitz, verteuert die Schreibwege mit den knappsten Budgets, verändert den Generatorlauf mit `COPY` und Zeilentriggern).

**Nachtrag 2026-12-13 (E-G3-3, Nachträge 2026-12-12):** Nach Tor 3 hat der Auftraggeber E-1a in erweiterter Form gewählt: `status_key` als synchron gepflegte Kopie in `work_item_agile`, `project_id` in `work_item_agile` und `work_item_workflow` mit zusammengesetztem Fremdschlüssel, Index ohne `INCLUDE (security_level_id)`, dazu nach dem Spike `parallel_workers = 0` auf drei Tabellen und `board.load` ohne vorbereitete Anweisung. Ausführung in `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md` (Aufgaben 52 bis 59, danach Wiederholung von 48); Entscheidung und Folgen in ADR 0008. Die Aufgaben 49 bis 51 dieses Plans bleiben gültig und folgen danach.

## Schnittstellen (Änderung im Kopf des Stufe-0-Plans)

Der Abschnitt „Rechteprüfung in SQL (Aufgabe 10)" des Stufe-0-Plans erhält nach Entscheidung (Aufgabe 41, E-G3-4) einen dieser Wortlaute. Die Signatur von `AccessPredicate.workItem(itemAlias, userId, action)` und die Parameter `userId`, `action` bleiben gleich. Ebenso bleiben das Aliasmuster und die Regel, dass jede lesende Abfrage in `query` und `perf` das Fragment nutzt, auch für beide Arbeitspakete einer Abhängigkeit.

**Option A (bevorzugt, bedeutungsgleich):** Die Bedingung auf die äußere Zeile wandert aus dem `JOIN … ON` ins `WHERE`. Bei reinen Inner Joins ändert das die Bedeutung nicht. Damit kann der Planer das `EXISTS` in einen Semi-Join umwandeln.

```sql
EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
  WHERE gm.user_id = :userId
    AND rg.action = :action
    AND rg.project_id = w.project_id
    AND sl.id = w.security_level_id
)
```

**Option B (nur wenn A im Plan-Form-Test durchfällt):** IN-Form mit der Zusatzbedingung `sl.project_id = rg.project_id`.

```sql
(w.project_id, w.security_level_id) IN (
  SELECT rg.project_id, sl.id
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.project_id = rg.project_id
                                     AND sl.rank <= rg.clearance_rank
  WHERE gm.user_id = :userId
    AND rg.action = :action
)
```

Semantik B: Sie verlangt zusätzlich `sl.project_id = rg.project_id`, ist also eine Teilmenge des alten Wortlauts und nie offener. Gleichwertig ist sie unter der Invariante aus V0006, Punkt 1 (die Stufe gehört zum Projekt der Zeile; erzwungen bei `INSERT` und bei `UPDATE OF security_level_id, project_id` auf `work_item`). Ungeschützt ist bis S1-1b nur ein direktes `UPDATE security_level.project_id`; dann verbirgt B das Ticket, statt es offenzulegen. Eine `NULL`-Stufe ist in A und B wie bisher unsichtbar.

Weitere Festlegungen dieses Plans:

- Markierungsdatei `ABGELOEST.md` in einem Ergebnisordner. Erste Zeile: `Abgelöst durch: perf/results/<ordner>`. Der Ordner muss existieren und selbst nicht markiert sein. `PerfMain.readResults`, `BudgetsTest`, `BaselineCompletenessTest` und `ComparisonCompletenessTest` lassen markierte Ordner aus wie Ordner mit `FEHLVERSUCH.md`. `ResultFilesTest` liest sie weiter streng. Die beiden Tests zu ADR 0003 in `DecisionRecordTest` lesen fest die Ordner `2026-12-07` und `2026-12-08` (eigener Leser `PerfMain.readFolders`, ohne Markierungsfilter); der Berichtstest liest wie `evaluate`. Name und Form stehen unter Vorbehalt der Entscheidung (E-G3-1).
- Diagnoseablage: Während eines Laufs schreiben Diagnose- und Probeläufe **außerhalb des Arbeitsbaums** nach `~/work/protrack-diagnose/<datum>/` auf `testbox` (über `-PresultsRoot=<absoluter Pfad>`). Erst nach Abschluss aller Läufe werden die Dateien nach `perf/diagnose/<datum>/` kopiert und committet. So bleibt der Baum für `MeasureGuard` sauber, ohne dass `MeasureGuard` geändert wird. `perf/diagnose` wird von keiner Auswertung gelesen.
- Neues ADR: `docs/adr/0007-g3-nach-nacharbeit-lesewege.md`. ADR 0006 ist für Aufgabe 38 reserviert.

## Dateistruktur (neu oder geändert)

```
app/src/main/kotlin/org/protrack/query/internal/AccessPredicateSql.kt            ändern (45)
app/src/main/kotlin/org/protrack/workflow/internal/BatchWorkflowMigrationJob.kt   ändern (46)
app/src/main/resources/db/migration/workflow/V0017__workflow_item_definition_version_idx.sql   neu (46)
app/src/main/resources/db/migration/<modul>/V0018…                                nur nach Plan-Form-Befund (46)
app/src/test/kotlin/org/protrack/query/AccessPredicateTest.kt                     ändern (45)
app/src/test/kotlin/org/protrack/query/AccessPredicateEquivalenceIT.kt            neu (45)
app/src/test/kotlin/org/protrack/query/AccessPredicateAttackIT.kt                 neu (45)
app/src/test/kotlin/org/protrack/workflow/OpenTicketsPlanShapeIT.kt               neu (46)
perf/src/main/kotlin/org/protrack/perf/PerfMain.kt                                ändern (42: readResults/readFolders; 43: resultsRoot)
perf/src/main/kotlin/org/protrack/perf/PerfArgs.kt                                ändern (43: --lockdiag)
perf/build.gradle.kts                                                             ändern (43: -PresultsRoot, -Plockdiag)
perf/src/main/kotlin/org/protrack/perf/load/LockWaitSampler.kt                    ändern, nur Diagnosemodus (43)
perf/src/main/kotlin/org/protrack/perf/load/KernelOperations.kt                   nur nach Entscheidung E-G3-5 (49)
perf/compose/docker-compose.diagnose.yml                                          neu (43, Overlay für den Diagnose-Start)
perf/scripts/explain-all.sql                                                      neu (43)
perf/scripts/diagnose.sh                                                          neu (43)
perf/src/test/kotlin/org/protrack/perf/plan/PlanShapeSupport.kt                   neu (47: auto_explain-Mitschnitt, Testdatensatz)
perf/src/test/kotlin/org/protrack/perf/plan/ReadPathPlanShapeIT.kt                neu (47)
perf/src/test/kotlin/org/protrack/perf/SupersededSeriesTest.kt                    neu (42)
perf/src/test/kotlin/org/protrack/perf/{BaselineCompletenessTest,ComparisonCompletenessTest}.kt   ändern (42)
perf/src/test/kotlin/org/protrack/perf/eval/DecisionRecordTest.kt                 ändern (42, 51)
perf/src/test/kotlin/org/protrack/perf/{PerfArgsTest,PerfMainTest,ComposeFilesTest}.kt   ändern (43)
perf/diagnose/<datum>/                                                            neu (44, 47, 48)
perf/results/<neues datum>/                                                       neu (50)
perf/results/2026-12-07/ABGELOEST.md, perf/results/2026-12-08/ABGELOEST.md        neu (50)
docs/adr/0007-g3-nach-nacharbeit-lesewege.md                                      neu (51)
docs/adr/README.md                                                                Zeile 0007 (51)
docs/nachweise/stufe-0-nachweisbericht.md                                         von evaluate (50)
docs/nachweise/sicherheitspruefungen.md                                           Zeile (45)
docs/nachweise/stufe-0-ist-aufwand.md                                             Zeile je Aufgabe
docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md              ändern (41)
```

Migrationsnummern sind ein Vorschlag. Maßgeblich ist die nächste freie Nummer im Moment des Commits.

## Aufgabenübersicht

**Gruppe E (Aufgaben 41 bis 51): Nacharbeit Lesewege, G3**

| Nr. | Titel | Kürzel | Vorbedingung | Schätzung PT |
|---|---|---|---|---|
| 41 | Planänderung und Entscheidungsvorlage: neue Gruppe E, Wortlaut im Kopf, Ablöseregel, ADR-Form | S0-4/S0-6b | – | 0,5 |
| 42 | Ablösemarkierung im Auswertewerkzeug, Completeness-Tests, ADR-0003-Tests auf die alte Reihe binden | S0-4 | 41, E-G3-1 | 1,25 |
| 43 | Diagnosewerkzeug: Ergebnisziel, Sperrprotokoll, generische Pläne, `cpu.stat`, Diagnose-Start | S0-4 | 41 | 1,5 |
| 44 | Diagnoselauf am heutigen Stand, Kosten von `migrate_batch` und leichten Operationen, Streuung (Tor 1) | S0-4 | 43, E-G3-6 | 1,75 |
| 47 | Plan-Form-Tests für board, count, gantt, get, list – **rot vor 45** (Tor 2 nach 45/46) | S0-4 | 44 | 1,25 |
| 45 | Rechteprädikat ohne Korrelation (sicherheitskritisch) | S0-2 | 47 Schritt 1–3, E-G3-4 | 2,0 |
| 46 | Indizes in den Besitzer-Modulen und `openTickets` indexfähig | S0-2/S0-6a | 44 | 1,25 |
| 48 | Probelauf auf `arch-1m`, nicht gewertet (Tor 3) | S0-4 | 45, 46, 47 in `main`, Vermerk aus 45 | 1,25 |
| 49 | Schreibwege, nur bei Beleg: Zählerweg und `statusBelongsToVersion` | S0-4/S0-6a | 44 oder 48 mit Beleg, E-G3-5 | 0,5 bis 1,0 (bedingt) |
| 50 | Neue Messreihe baseline, runtime-a, runtime-b; Markierungen; `evaluate` | S0-4/S0-6b | 42, 48 bestanden, E-G3-2 | 1,75 |
| 51 | ADR 0007, Anschluss an Aufgabe 40 und Roadmap | S0-6b | 50 | 0,5 |

Die Reihenfolge der Zeilen ist die Ausführungsreihenfolge; die Nummern bleiben, damit Verweise stabil sind.

Summe ohne Eskalation: 13,0 PT, mit Aufgabe 49 13,5 bis 14,0 PT (Schätzung). Mit E-1: zusätzlich 2–5 PT je nach Option. Mit E-G3-7 (Mengenweg `migrate_batch`): zusätzlich Schätzung 1,5–2,5 PT. Die Zahlen sind Personentage nach Roadmap-Art, menschliche Prüfung eingeschlossen. Die Ist-Aufwand-Zeile folgt der Regel der Globalen Vorgaben (Agentenlaufzeit ÷ 8; menschlicher Prüfaufwand getrennt). Wartezeiten auf Datensatz, Messläufe und Prüfer zählen nicht; die reine Messzeit auf `testbox` liegt nach Schätzung bei etwa anderthalb Tagen (Diagnose, Probelauf, formale Reihe samt Neuerzeugung `runtime-a`).

## Ausführung in Wellen

**Wartepunkt vor Welle 4 (Auftraggeber):** Entscheidungen E-G3-1 bis E-G3-4 und E-G3-6 (Abschnitt „Offene Entscheidungen"). Ohne E-G3-1 und E-G3-2 beginnt Aufgabe 50 nicht. Ohne E-G3-4 wird Aufgabe 45 nicht nach `main` übernommen.

**Welle 4:**

| Spur | Aufgaben | Wartet auf |
|---|---|---|
| j1 Auswertung | 41 → 42 | E-G3-1 |
| j2 Diagnose | 43 → 44 | E-G3-6; `testbox` exklusiv für 44 |
| j3 Rechte (sicherheitskritisch) | 47 (Tests rot) → 45 → 47 Tor 2, alles in einem Zweig | Tor 1; Vermerk mit `Reviewed-by:` vor dem Merge |
| j4 Indizes | 46 nach 44 | – |

**Welle 5:** Merge j3 und j4 (j3 nimmt den Index aus j4 vor Tor 2 auf, falls `count` oder `gantt` ihn verlangen), 48 (Tor 3), gegebenenfalls 49, dann 50 und 51.

Rote Tests aus 47 liegen nur im Zweig j3, nie in `main`; `tb-ci` baut den Zweig mit und zeigt ihn bis zum Abschluss von 45 rot. Das ist gewollt und steht im Commit-Text.

Regeln wie im Stufe-0-Plan: Jede Spur hat ein eigenes Zielverzeichnis auf `testbox` (`~/work/protrack-j<n>`) und ein eigenes Label. Messläufe und Diagnoseläufe unter Last laufen allein auf `testbox`. Während eines solchen Laufs startet keine Spur dieses Projekts einen Lauf, und `tb-status` steht im Protokoll. Vor jeder Abgabe läuft `./ci.sh fast`. Texte in Ausnahmen und Logs sind englisch. Testnamen werden wörtlich aus diesem Plan übernommen. Die Fremdprüfung (`mm-zweit review`) liegt früh und zuerst auf Spur j3.

**Aufräumen je Testbox-Schritt (gilt für 44, 47 Schritt 5, 48, 50):** Datenbank-Container mit `perf/scripts/db.sh down <S|M> <suite>` stoppen (entfernt nie ein Volume), selbst gestartete Prozesse beenden, Temp-Dateien löschen, `df -h ~` und `tb-status` ins Protokoll. Nach dem Merge einer Spur wird ihr Zielverzeichnis `~/work/protrack-j<n>` auf `testbox` entfernt; `~/work/protrack-diagnose/<datum>` wird nach dem Commit nach `perf/diagnose` entfernt. Die Volumes `protrack-perf-*` bleiben bis zur Annahme von ADR 0007.

## Gruppe E: Aufgaben 41 bis 51 (Nacharbeit Lesewege, G3)

### Aufgabe 41: Planänderung und Entscheidungsvorlage

**Dateien:**

- Ändern: `docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md` (Kopf „Rechteprüfung in SQL", Kopf „Architektur" um `_v2`-Leseviews, Aufgabenübersicht um Gruppe E, Abschnitt „Ausführung in Wellen", Verweis auf diesen Plan)
- Ändern: `docs/vorlagen/entscheidungen-vor-beginn.md` (Zeilen E-G3-1 bis E-G3-7 mit leeren Antwortfeldern)
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:** Liefert die Wortlaute A und B aus dem Abschnitt „Schnittstellen" und die Ablöseregel als Plantext. Kein Code.

- [ ] **Schritt 1:** Gruppe E mit den Aufgaben 41 bis 51 in die Aufgabenübersicht des Stufe-0-Plans übernehmen. Dazu eine Zeile zu Aufgabe 40: „Vorbedingung zusätzlich: Aufgabe 51".
- [ ] **Schritt 2:** Wortlaut A (und B als Rückfall) als „vorgeschlagen, Entscheidung E-G3-4" neben den geltenden setzen. Der geltende Wortlaut bleibt verbindlich, bis E-G3-4 beantwortet ist.
- [ ] **Schritt 3:** Die offenen Entscheidungen E-G3-1 bis E-G3-7 mit Vorschlag in die Vorlage eintragen. Antwortfelder füllt nicht der Agent.
- [ ] **Schritt 4:** `./ci.sh fast`. Commit mit Ist-Aufwand: `git add docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md docs/vorlagen/entscheidungen-vor-beginn.md docs/nachweise/stufe-0-ist-aufwand.md`, `git commit -m "docs(perf): plane die Nacharbeit an den Lesewegen für G3 (Aufgaben 41 bis 51)"`. Der Commit nennt die betroffenen Aufgaben 10, 14, 16, 17 und 40.

### Aufgabe 42: Ablösemarkierung im Auswertewerkzeug

**Dateien:**

- Ändern: `perf/src/main/kotlin/org/protrack/perf/PerfMain.kt` (`readResults`, neu `readFolders`)
- Test: `perf/src/test/kotlin/org/protrack/perf/SupersededSeriesTest.kt` (neu), `BaselineCompletenessTest.kt`, `ComparisonCompletenessTest.kt`, `eval/DecisionRecordTest.kt`, `BudgetsTest` (Ausschluss)
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:** `PerfMain.readResults(resultsRoot)` lässt Ordner mit `FEHLVERSUCH.md` oder `ABGELOEST.md` aus. Eine `ABGELOEST.md`, deren Zielordner fehlt oder selbst markiert ist, führt zu `IllegalStateException("superseding series … does not exist")`. `PerfMain.readFolders(resultsRoot, folders)` liest genau die genannten Ordner, ohne Markierungsfilter (für die Tests zu ADR 0003).

- [ ] **Schritt 1: Fehlschlagende Tests schreiben.** `SupersededSeriesTest.kt` mit Fixture-Ordnern in `@TempDir`:

| Test | Zusicherung |
|---|---|
| `a series marked as superseded counts for no evaluation` | zwei Ordner; der ältere trägt `ABGELOEST.md` mit Verweis auf den neueren; `readResults` liefert nur die Dateien des neueren |
| `without the marker both series are merged` | Gegenprobe: ohne Markierung liefert `readResults` beide, und `BudgetCheck` nimmt das Maximum über beide (heutiges Verhalten) |
| `a marker pointing to a missing or marked folder is rejected` | `IllegalStateException` |
| `a failed attempt stays excluded` | Ordner mit `FEHLVERSUCH.md` bleibt ausgeschlossen |
| `reading named folders ignores the superseded marker` | `readFolders` liefert einen markierten Ordner vollständig |

Dazu in `DecisionRecordTest`: Die Tests `ADR 0003 is accepted and states the variant …` und `ADR 0003 is dated after every run it rests on and after ADR 0002` rechnen `decision` aus `readFolders(results, listOf("2026-12-07", "2026-12-08"))`. Gegenprobe im Test: Eine Fixture-Reihe mit anderen runtime-Werten neben 2026-12-08 ändert ihr Ergebnis nicht. Der Test `the report equals the output of the evaluation` liest weiter über `readResults`.

- [ ] **Schritt 2:** `./gradlew :perf:test --tests "org.protrack.perf.SupersededSeriesTest"`. Erwartet: rot (`expected size 1 but was 2`).
- [ ] **Schritt 3:** Kleinste Umsetzung in `readResults` und `readFolders`. Die Completeness-Tests nutzen denselben Filter wie `readResults` statt eigener `Files.walk`-Filter. `ResultFilesTest` bleibt unverändert streng.
- [ ] **Schritt 4:** `./gradlew :perf:test`. Erwartet: grün, und zwar mit dem heutigen Repository ohne jede Markierung (der Bericht bleibt byte-gleich). `BudgetsFrozenTest` bleibt grün.
- [ ] **Schritt 5:** Commit mit Ist-Aufwand: `git commit -m "feat(perf): schließe abgelöste Messreihen von der Wertung aus"`.

Nicht in dieser Aufgabe: Markierungen setzen (Aufgabe 50).

### Aufgabe 43: Diagnosewerkzeug

**Dateien:**

- Anlegen: `perf/scripts/explain-all.sql`, `perf/scripts/diagnose.sh`, `perf/compose/docker-compose.diagnose.yml`
- Ändern: `perf/src/main/kotlin/org/protrack/perf/PerfMain.kt` (Ergebnisziel), `perf/src/main/kotlin/org/protrack/perf/PerfArgs.kt` (Option `--lockdiag=<datei>` für `measure`; Name nur aus Kleinbuchstaben wegen `^--([a-z]+)=`), `perf/build.gradle.kts` (Task `measure`: optionale Properties `-PresultsRoot` als Systemproperty `protrack.perf.resultsRoot` und `-Plockdiag` als Argument), `perf/src/main/kotlin/org/protrack/perf/load/LockWaitSampler.kt` (Diagnosemodus, Standard aus)
- Test: `perf/src/test/kotlin/org/protrack/perf/load/LockWaitSamplerDiagnosisTest.kt`, `perf/src/test/kotlin/org/protrack/perf/DiagnoseScriptTest.kt`, `PerfArgsTest.kt`, `PerfMainTest.kt`, `ComposeFilesTest.kt`

**Festlegungen:**

- **Ergebnisziel:** Ohne `protrack.perf.resultsRoot` schreibt `PerfMain` wie heute nach `perf/results`. Mit gesetztem Wert muss der Pfad absolut sein und außerhalb des Arbeitsbaums liegen; sonst `IllegalArgumentException`. `MeasureGuard` bleibt unverändert.
- `explain-all.sql` führt für jede DB-Operation `EXPLAIN (ANALYZE, BUFFERS, SETTINGS)` zweimal aus: als Custom-Plan und mit `SET plan_cache_mode = force_generic_plan` über `PREPARE`/`EXECUTE`. Abgedeckt sind `get`, `list`, `count`, `board`, beide Abfragen von `gantt`, `create`, `update_title`, `rerank`, `transition`, `start`, `statusBelongsToVersion` und `openTickets`, jeweils für einen Nutzer des heißen und einen eines kalten Projekts. `SET` gilt nur in der psql-Sitzung des Skripts, die Serverkonfiguration bleibt.
- Diagnosemodus des Samplers (`--lockdiag=<datei>`): Je nicht erteilter Sperre schreibt er `locktype`, `relation::regclass`, `mode`, die wartende Query und die Queries aus `pg_blocking_pids`. Der Messwert `db.lock_wait` und das JSON-Format bleiben unverändert. In formalen Messläufen und im Probelauf ist der Modus aus.
- `docker-compose.diagnose.yml` ist ein Overlay zu `docker-compose.<s|m>.yml` und setzt nur `shared_preload_libraries=pg_stat_statements,auto_explain` und `auto_explain.log_min_duration=200ms`. Limits, Speicher und `max_connections` kommen unverändert aus dem Profil.
- `diagnose.sh` schreibt nach `~/work/protrack-diagnose/<datum>/` und nie unter das Repository. Es protokolliert `cpu.stat` (`nr_periods`, `nr_throttled`, `throttled_usec`) des PostgreSQL-Containers und des JVM-Prozesses jede Sekunde, `/proc/pressure/cpu` der Maschine jede Sekunde, `pg_stat_user_tables.last_autovacuum` und `last_autoanalyze` vor und nach jedem Lauf, `pg_stat_wal` vor und nach jedem Lauf sowie `tb-status`. Mit `--instrumented` startet es die Datenbank mit dem Overlay, ohne nur mit dem Profil.

- [ ] **Schritt 1: Fehlschlagende Tests.**

| Test | Zusicherung |
|---|---|
| `diagnosis mode records lock type, relation and blocking query` | Testcontainers: zwei Verbindungen, eine hält `UPDATE` auf einer Zeile; die Diagnosedatei enthält `transactionid` oder `tuple`, den Tabellennamen und die blockierende Query |
| `diagnosis mode leaves the measured value unchanged` | gleiche Folge mit und ohne Modus ergibt dieselbe Stichprobenliste |
| `measure accepts lockdiag and rejects unknown options` | `PerfArgsTest` |
| `a results root inside the working tree is rejected` | `PerfMainTest`: relativer Pfad oder Pfad unter dem Repository → `IllegalArgumentException`; ohne Property bleibt `perf/results` |
| `the diagnose overlay changes no limit of the profile` | `ComposeFilesTest`: `docker compose config` mit Overlay hat dieselben Limits und `max_connections` wie ohne |
| `diagnose script never writes below the repository` | `DiagnoseScriptTest` (`--dry-run`): Zielpfad außerhalb des Repositorys, sonst Exit-Code ≠ 0 |

- [ ] **Schritt 2:** Tests rot sehen. **Schritt 3:** Umsetzung. **Schritt 4:** grün und `./ci.sh fast`. **Schritt 5:** Commit mit Ist-Aufwand: `git commit -m "feat(perf): ergänze Diagnose für generische Pläne, Sperren und CPU-Drosselung"`.

### Aufgabe 44: Diagnoselauf am heutigen Stand (Tor 1)

Läuft auf `testbox` über `tb-run`, allein, mit dem Commit von `main` nach Aufgabe 43 (Code der Lesewege unverändert).

- [ ] **Schritt 1: Datensatz je Suite protokollieren.** `db.sh` nutzt ein Volume je Suite. Für `protrack-perf-baseline` und `protrack-perf-runtime-b` je: Volume vorhanden (`docker volume ls`), Stand der Migrationen (`flyway_schema_history`), Zeilenzahlen `work_item` gesamt und offen, Zahl der Tickets im heißen Projekt, Zahl der durch frühere Läufe angelegten Tickets und migrierten Gruppen, Zeitpunkt des letzten `ANALYZE`. Fehlt ein Volume, wird `arch-1m` aus Seed 1 neu erzeugt, unter `timeout 12h` nach der Betriebsgrenze des Stufe-0-Plans. `/srv/tbdata` wird nur für kalte Daten genutzt. Weichen die Volumes voneinander oder vom Seed-Stand ab, steht das im Befund.
- [ ] **Schritt 2:** `explain-all.sql` auf S und M, je Volume. Ablage `perf/diagnose/<datum>/explain-ist-*.txt` (über das Ziel außerhalb des Baums, siehe Festlegungen).
- [ ] **Schritt 3:** Je Profil drei warme Diagnoseläufe mit der Lastform aus `LoadProfile` (Mix baseline und Mix runtime-b), mit `diagnose.sh --instrumented`, Sperrprotokoll, `cpu.stat`, `pg_stat_statements` und `auto_explain`.
- [ ] **Schritt 4: Kosten ohne Last.** Auf S, ohne Lasttreiber, mit `diagnose.sh` ohne Instrumentierung: (a) ein `migrate_batch`-Stapel über 500 Tickets fünfmal, mit Zeit je Ticket, je Commit (`pg_stat_wal`: `wal_sync`, `wal_sync_time`) und Zahl der Statements; (b) je 200 Aufrufe von `get`, `update_title`, `rerank`, `transition`, `start` nacheinander, mit Zeit je Transaktion.
- [ ] **Schritt 5: Befundliste** `perf/diagnose/<datum>/befund.md`, je verletzter Operation mit Beleg. Zu beantworten sind sieben Fragen: (a) Ist das Prädikat je Zeile im generischen Plan wie im Custom-Plan der Hauptkostenblock? (b) Ist die Drosselung messbar (Anteil `nr_throttled/nr_periods`)? (c) Welche `locktype` und Relationen stehen hinter `db.lock_wait`? (d) Kippt der Plan nach fünf Ausführungen? (e) Was unterscheidet den langsamen vom schnellen Modus (Plan-Flip, Autovacuum, JIT unter Konkurrenz, SerialGC bei `ActiveProcessorCount=1`)? (f) Wie teuer ist ein `migrate_batch`-Stapel ohne Last, und welcher Anteil entfällt auf `openTickets`, Statements und Commits? (g) Liegen die leichten Operationen ohne Last weit unter Budget (Erwartung p95 < 10 ms)?
- [ ] **Schritt 6: Tor 1.** Ist die Ursache je verletzter Operation belegt und die Streuung erklärt oder wenigstens eingegrenzt, beginnt Aufgabe 47. Liegt `migrate_batch` nach (f) schon ohne Last über 4 000 ms abzüglich des Anteils von `openTickets`, wird E-G3-7 sofort vorgelegt (parallel zu 45–47). Sonst Stopp und Vorlage an den Auftraggeber, ohne weitere Optimierung.
- [ ] **Schritt 7:** Dateien aus `~/work/protrack-diagnose/<datum>/` nach `perf/diagnose/<datum>/` kopieren; Commit nur der Diagnoseablage mit Ist-Aufwand: `git commit -m "docs(perf): halte die Diagnose der Lesewege vor der Nacharbeit fest"`. Danach Aufräumen nach dem Abschnitt „Ausführung in Wellen".

### Aufgabe 47: Plan-Form-Tests für die schweren Lesewege (rot vor 45; Tor 2)

Die Tests liegen in `perf/src/test`, weil die SQL von `board`, `gantt` und `get` in `perf/.../KernelOperations.kt` steht und `perf` von `:app` abhängt. Sie rufen die echten Methoden von `KernelOperations` auf (für `list` und `count` also auch `JdbcWorkItemQueries`); es gibt keine Kopie der SQL.

**Dateien:** `perf/src/test/kotlin/org/protrack/perf/plan/PlanShapeSupport.kt`, `perf/src/test/kotlin/org/protrack/perf/plan/ReadPathPlanShapeIT.kt` (neu).

**Festlegungen:**

- **Planmitschnitt:** Im Testcontainer `ALTER ROLE protrack SET session_preload_libraries = 'auto_explain'`, `auto_explain.log_min_duration = 0`, `log_analyze = on`, `log_buffers = on`, `log_format = json`, `log_nested_statements = on` und `plan_cache_mode = force_generic_plan`. `PlanShapeSupport` liest die JSON-Pläne aus dem Container-Log. Das gilt nur im Test, nie in Messläufen.
- **Testdatensatz mit der Selektivität von `arch-1m`:** eigenes Testprofil über den vorhandenen `CopyDataGenerator`, rund 110 000 Arbeitspakete in 100 Projekten, heißes Projekt rund 2 % der Zeilen (wie 20 998 von 1,1 Mio.), Stufen, Rollen und Gruppen im Verhältnis von `arch-1m`; danach `ANALYZE`. Bei zwei Projekten mit einem großen wäre ein Seq Scan legitim, und die Tests würden aus dem falschen Grund rot.
- **Rechte-Tabellen:** `group_member`, `role_member`, `role_permission`, `project_role`, `security_level`. Die Zusicherung prüft nicht „kein SubPlan", denn ein Nested Loop Semi Join mit parametrisiertem Innenpfad liefe ebenfalls je Zeile, ohne SubPlan-Knoten. Sie prüft auch nicht „Loops ≤ 1" je Knoten, denn innerhalb der einmal berechneten Rechtemenge darf ein Nested Loop über wenige Gruppen laufen. Geprüft wird die Summe.

- [ ] **Schritt 1: Tests vor jeder Umsetzung.** `ReadPathPlanShapeIT`:

| Test | Zusicherung |
|---|---|
| `access predicate is evaluated once per query` | für `list`, `count`, `board`, beide `gantt`-Abfragen und `get`: Summe der `Actual Loops` aller Knoten auf Rechte-Tabellen ≤ 50, und Buffer-Hits dieser Knoten ≤ 5 % der Hits des Plans; beides unabhängig davon, ob das heiße Projekt 2 000 oder 4 000 Tickets hat (zweiter Datensatzstand im Test) |
| `board and count of one project do not scan a whole side table` | kein `Seq Scan` auf `work_item_agile`, `work_item_workflow`, `work_item_schedule` |
| `count does not spill to disk` | kein `temp read`/`temp written` |
| `heavy read paths stay below the JIT threshold` | kein `JIT`-Abschnitt im Plan bei Standardkonfiguration |

- [ ] **Schritt 2: Rot sehen** am heutigen Stand (`./gradlew :perf:test --tests "org.protrack.perf.plan.ReadPathPlanShapeIT"` über `tb-run`). Erwartet: rot mindestens bei `access predicate is evaluated once per query` und `board and count … do not scan a whole side table`. Ist ein Test schon grün, steht das im Commit-Text mit Begründung.
- [ ] **Schritt 3:** Commit im Zweig j3, nicht nach `main`: `git commit -m "test(perf): sichere die Planform der schweren Lesewege (rot bis Aufgabe 45)"`.
- [ ] **Schritt 4 (nach 45 und gegebenenfalls 46):** Grün. Bleibt ein Test rot, wird er nicht abgeschwächt. Er bleibt rot im Zweig, und es greift Tor 2.
- [ ] **Schritt 5: Tor 2 auf `arch-1m`.** `explain-all.sql` am Zweigstand auf `testbox`, beide Volumes (Diagnoseablage, danach Aufräumen). Ziele ohne Last (Schätzung, Schwellen dieses Plans, keine Budgets), im generischen Plan auf `arch-1m`, Profil S: `board.load` ≤ 50 ms, `count` ≤ 40 ms, `gantt.load` zusammen ≤ 100 ms, `get` ≤ 10 ms, `list` ≤ 30 ms, `openTickets` ≤ 20 ms. Erreicht eine Operation ihr Ziel nach zwei Nachbesserungen nicht: Stopp, Vorlage mit Beleg und E-1 (Abschnitt „Maßnahmen"). Weiter nur nach Entscheidung E-G3-3. Bleibt JIT trotz allem: Vorlage (Konfigurationsfrage), keine eigenmächtige Änderung.
- [ ] **Schritt 6:** Commit der Diagnoseablage mit Ist-Aufwand: `git commit -m "docs(perf): halte Tor 2 der Lesewege fest"`.

### Aufgabe 45: Rechteprädikat ohne Korrelation (sicherheitskritisch)

**Dateien:**

- Ändern: `app/src/main/kotlin/org/protrack/query/internal/AccessPredicateSql.kt`
- Test: `app/src/test/kotlin/org/protrack/query/AccessPredicateTest.kt`, `AccessPredicateEquivalenceIT.kt` (neu), `AccessPredicateAttackIT.kt` (neu); `WorkItemQueriesAccessIT`, `WorkItemQueriesPagingIT` und `QueryAccessRuleTest` bleiben unverändert grün; `ReadPathPlanShapeIT` (aus 47) wird grün
- Ändern: `docs/nachweise/sicherheitspruefungen.md`, `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:** Signatur von `AccessPredicate.workItem` unverändert; Wortlaut A aus dem Abschnitt „Schnittstellen", B nur, wenn A den Plan-Form-Test nicht besteht. `perf/.../KernelOperations.kt` übernimmt das Fragment automatisch, weil es `AccessPredicate` nutzt. Kein Kotlin-Filter, keine geänderte `_v1`-View.

- [ ] **Schritt 1: Fehlschlagender Test zum Wortlaut.** `AccessPredicateTest` → `fragment for alias w has the wording of the plan` erwartet Wortlaut A. `./gradlew :app:test --tests "org.protrack.query.AccessPredicateTest"`, erwartet rot.
- [ ] **Schritt 2: Äquivalenz als Orakel (zuerst rot gegen eine absichtlich falsche Umsetzung).** `AccessPredicateEquivalenceIT`, Property-Test mit Kotest über mindestens 500 Seeds: zufällige Projekte, Stufen, Rollen mit Freigaberang, Gruppen, Mitgliedschaften und Arbeitspakete; der Generator erzeugt auch Verletzungen der Invariante aus V0006 (Stufe per direktem `UPDATE security_level SET project_id` in ein anderes Projekt verschoben) und `NULL`-Stufen. Für jeden Nutzer, jede der 13 Aktionen und jedes Ticket gilt: sichtbar nach altem Wortlaut genau dann, wenn sichtbar nach neuem. Der alte Wortlaut liegt als Text im Test. Test: `old and new wording show the same items for every user and action`. Gegenprobe: Ohne die Bedingung `sl.rank <= rg.clearance_rank` im neuen Wortlaut wird der Test rot. Bei Option B heißt der Test `… while the level belongs to the item's project`, und der Generator lässt Invariantenverletzungen aus.
- [ ] **Schritt 3: Angriffstests.** `AccessPredicateAttackIT`:

| Test | Zusicherung |
|---|---|
| `a level above the clearance stays hidden in list, count and keyset pages` | Rechte vor Sortierung, Paginierung und Zählung |
| `an item of another project stays hidden` | – |
| `a role without the action grants nothing` | – |
| `revoking a membership takes effect on the next call` | keine zwischengespeicherte Rechtemenge |
| nur bei Option B: `an item whose level was moved to another project stays hidden` | Invariante per direktem `UPDATE security_level SET project_id` verletzt; B verbirgt das Ticket (der alte Wortlaut hätte es gezeigt) |

- [ ] **Schritt 4: Plan-Form.** `ReadPathPlanShapeIT` aus Aufgabe 47 ist der rote Test. Zusätzlich vergleicht der Befund im Commit-Text A und B: Summe der Loops und Buffer-Hits des Rechte-Teilbaums je Abfrage. B wird nur gebaut, wenn A den Test nicht besteht.
- [ ] **Schritt 5:** `AccessPredicateSql` ändern. Alle Tests aus Schritt 1 bis 3, `ReadPathPlanShapeIT` und die bestehenden Access- und Paging-ITs über `tb-run` grün; `./ci.sh fast`.
- [ ] **Schritt 6:** Commit: `git commit -m "perf(query): werte die Rechtebedingung einmal je Abfrage statt je Zeile aus"`.
- [ ] **Schritt 7: Fremdprüfung** mit `mm-zweit -q review`. Befunde selbst prüfen und in den Commit-Text des nächsten Commits schreiben.
- [ ] **Schritt 8: Menschliche Prüfung.** Neue Zeile in `docs/nachweise/sicherheitspruefungen.md`: `| Rechteprüfung in SQL, Nachtrag: Bedingung ohne Korrelation im JOIN | <commit> | <Prüfer> | <Datum> | <Ergebnis> |`. Prüfer und Datum trägt der Mensch ein bzw. bestätigt sie. Commit mit Trailer `Reviewed-by:` und Ist-Aufwand. Bis dahin bleibt der Code auf Spur j3 und wird nicht nach `main` übernommen.

### Aufgabe 46: Indizes in den Besitzer-Modulen und `openTickets` indexfähig

**Dateien:**

- Anlegen: `app/src/main/resources/db/migration/workflow/V0017__workflow_item_definition_version_idx.sql` (`CREATE INDEX work_item_workflow_definition_version_idx ON work_item_workflow (definition_version_id, work_item_id)`)
- Nur bei Befund aus 44 oder 47: Index `work_item_workflow (work_item_id) INCLUDE (status_id)` (Modul `workflow`); Index `dependency (successor_id)` (Modul `planning`)
- Ändern: `app/src/main/kotlin/org/protrack/workflow/internal/BatchWorkflowMigrationJob.kt` (`openTickets`)
- Test: `app/src/test/kotlin/org/protrack/workflow/OpenTicketsPlanShapeIT.kt` (neu); bestehende Tests von `BatchWorkflowMigrationJob` und `MigrationErrorCasesTest`; `TableOwnershipTest`, `ViewContractTest`, `BudgetsFrozenTest`

Nicht in dieser Aufgabe: Covering-Index auf `work_item_agile` (der PK erlaubt die Nested-Loop-Probe schon), Index `work_item (parent_id)` (keine Wirkung auf G3; Kandidat für S1-1b).

- [ ] **Schritt 1: Fehlschlagender Test.** `OpenTicketsPlanShapeIT` → `open tickets of a version are read by an index range scan`. Generischer Plan auf einem Datensatz mit 100 000 Zeilen in `work_item_workflow` und 200 Definitionsversionen (je Version rund 0,5 % der Zeilen; auf `arch-1m` sind es 500 von 1,1 Mio.), danach `ANALYZE`. Für den ersten und einen späteren Stapel wird `Index Scan` oder `Index Only Scan` auf `work_item_workflow_definition_version_idx` mit Index Cond auf beiden Spalten erwartet, kein `Seq Scan` auf `work_item_workflow`. Erwartet rot. Maßgeblich bleibt der Plan auf `arch-1m` (Tor 2, Aufgabe 47 Schritt 5).
- [ ] **Schritt 2: Verhaltens-Test zuerst.** `the first batch starts after the nil uuid and the order is unchanged`: gleiche Tickets, gleiche Reihenfolge, gleiche Stapel wie vorher, auch bei genau 500 offenen Tickets.
- [ ] **Schritt 3:** Migration und Änderung von `openTickets`: Startwert `UUID(0, 0)`, Bedingung `w.work_item_id > :after`, Schleife unverändert.
- [ ] **Schritt 4:** Alle genannten Tests grün. `ruleSha256` unverändert (`BudgetsFrozenTest`). `./ci.sh fast`.
- [ ] **Schritt 5:** Commit mit Ist-Aufwand: `git commit -m "perf(workflow): lies offene Tickets einer Version über einen Index"`. Die Änderung berührt den Runtime-Weg von Variante B (G1); im Commit-Text steht, dass `RuntimeRule.kt` und `migration-error-cases.json` unverändert sind.

### Aufgabe 48: Probelauf, nicht gewertet (Tor 3)

Vorbedingung: Vermerk aus Aufgabe 45 eingetragen, 45 bis 47 in `main`, sauberer Commit.

- [x] **Schritt 1:** Auf `testbox`, exklusiv, über `tb-run`: neue Migrationen auf `protrack-perf-baseline` und `protrack-perf-runtime-b` anwenden, je `ANALYZE`, Datensatzprotokoll wie Aufgabe 44 Schritt 1.
- [x] **Schritt 2:** Je **drei** warme Läufe S baseline und S runtime-b, ein warmer Lauf M baseline. Bedingungen wie die formale Reihe: `diagnose.sh` **ohne** `--instrumented`, kein Sperrprotokoll, kein `pg_stat_statements`, kein `auto_explain`; nur der passive Mitschnitt von `cpu.stat` und `/proc/pressure/cpu` außerhalb von PostgreSQL (sofern E-G3-6 ihn erlaubt). Ausgabe nur unter `~/work/protrack-diagnose/<datum>/` (`-PresultsRoot`); keine Datei unter `perf/results`.
- [x] **Schritt 3:** Auswertung mit dem vorhandenen `BudgetCheck` auf die Diagnosedateien (Maximum über die drei Läufe wie in der formalen Wertung).
- [ ] **Schritt 4: Tor 3.** Weiter zu Aufgabe 50 nur, wenn alle diese Bedingungen gelten:
  - alle p95 und p99 auf S liegen bei höchstens 80 % des Budgets (auch `transition` p99 ≤ 240 ms und `start` p99 ≤ 240 ms, heute 298 und 293);
  - es gibt 0 Fehler;
  - die drei warmen Läufe je Art zeigen keine bimodale Streuung: Durchsatz jedes Laufs innerhalb von ±20 % des Medians der drei (Schwelle dieses Plans);
  - Drosselung: Anteil `nr_throttled/nr_periods` des PostgreSQL-Containers im Messfenster ≤ 10 % je Lauf (Schwelle dieses Plans);
  - Fremdlast: `/proc/pressure/cpu` `some avg10` außerhalb der Projekt-Container und `tb-status` während des ganzen Laufs ohne fremden Slot.

  Sonst gilt: höchstens zwei Nachbesserungsrunden über 46, 47 oder 49, danach Stopp und Vorlage. Reißt nur `migrate_batch` oder nur leichte Operationen (`get`, `update_title`, `rerank`, `transition`, `start`): Vorlage E-G3-7, keine eigenmächtige Runde.
- [x] **Schritt 5:** Dateien nach `perf/diagnose/<datum>/` kopieren, Befund `perf/diagnose/<datum>/probelauf.md`, Commit mit Ist-Aufwand: `git commit -m "docs(perf): halte den Probelauf nach der Nacharbeit fest"`. Danach Aufräumen nach dem Abschnitt „Ausführung in Wellen".

### Aufgabe 49: Schreibwege, nur bei Beleg

Beginnt nur, wenn 44 oder 48 eine dieser Ursachen belegt.

- **Zählerzeile:** `work_item_number_seq` ist als Hauptquelle von `db.lock_wait` belegt, und `create` oder `db.lock_wait` liegen im Probelauf über 80 % des Budgets. Maßnahme nach Entscheidung E-G3-5: Der Lasttreiber vergibt die Nummer auf dem Produktweg (`JdbcWorkItemNumbers`, `INSERT … ON CONFLICT DO UPDATE`), und die Transaktion von `create` wird gekürzt. Die Nummer muss vor dem `INSERT` in `work_item` feststehen, deshalb lässt sich das Zähler-Update nicht ans Ende legen. Eine Vergabe mit Lücken (eigene Transaktion oder `SEQUENCE`) ist eine fachliche Entscheidung und wird nur nach ausdrücklicher Antwort gebaut.
- **`statusBelongsToVersion`:** Ist die Abfrage im Plan teuer, wird sie je Stapel einmal gelesen statt je Ticket. Die Datei ist Teil des `StatusProjector`-Umfelds und damit sicherheitsnah: Es braucht Fremdprüfung und, falls `JdbcStatusProjector` berührt wird, einen Vermerk.

- [ ] **Schritt 1: Roter Test.** `numbers stay unique and gapless under 20 parallel creates in one project` (bzw. ohne „gapless", wenn E-G3-5 Lücken erlaubt). Für den Statuscheck: `migrate batch yields the same MigrationReport as before` gegen `migration-error-cases.json`.
- [ ] **Schritt 2:** Umsetzung, grün, `ruleSha256` unverändert, `./ci.sh fast`.
- [ ] **Schritt 3:** Commit mit Ist-Aufwand: `git commit -m "perf(workitem): verkürze die Sperre der Zählerzeile beim Anlegen"` bzw. `perf(workflow): …`.

### Aufgabe 50: Neue Messreihe und Auswertung

Vorbedingungen: Aufgabe 42 in `main`, Tor 3 bestanden, E-G3-1 und E-G3-2 beantwortet, Vermerk aus 45 eingetragen.

- [ ] **Schritt 1:** Sauberer, committeter Arbeitsbaum. Ein einziger Commit bestimmt die Reihe (`gitCommit`). `MeasureGuard` verlangt ein angenommenes ADR 0002 und einen sauberen Baum außerhalb von `perf/results`.
- [ ] **Schritt 2: Datensatz je Suite.** Drei Volumes: `protrack-perf-baseline`, `protrack-perf-runtime-a`, `protrack-perf-runtime-b`. `runtime-a` wird aus Seed 1 neu erzeugt (Dauer 2026-12-08: 977 s), falls das Volume fehlt oder Engine-Zustand früherer Läufe trägt; die Entscheidung steht im Protokoll. Neue Migrationen werden auf allen drei Volumes einmal vor dem ersten kalten Lauf angewendet, danach je `ANALYZE` (Vorbild V0016). Protokoll je Volume wie Aufgabe 44 Schritt 1 (Migrationsstand, Zeilenzahlen, heißes Projekt, Zustand aus früheren Läufen). Vorbereitung und Neuerzeugung liegen **vor** dem Messtag.
- [ ] **Schritt 3: Ein UTC-Tag.** `ResultWriter` ordnet nach dem UTC-Datum von `startedAt`. Alle 36 Läufe (3 Suiten × 2 Profile × 6) müssen am selben UTC-Tag starten; der Start wird so gelegt, dass die geschätzte Dauer (rund 6 h) mit mindestens 6 h Reserve vor 24:00 UTC endet. Ein Lauf, der am nächsten UTC-Tag starten würde, startet nicht; dann gilt Schritt 5.
- [ ] **Schritt 4:** `testbox` exklusiv: kein fremder Slot belegt, CPU-Druck beim Start auf dem Niveau vom 2026-12-07 (rund 1 %), `tb-status` im Protokoll. Bei Fremdlast wird gewartet, nicht gemessen. Während jedes Laufs zeichnet `diagnose.sh` (ohne `--instrumented`) `tb-status` jede Minute und `/proc/pressure/cpu` jede Sekunde auf; die Aufzeichnung liegt außerhalb des Baums und wird mit der Reihe unter `perf/results/<ordner>/logs/` abgelegt.
- [ ] **Schritt 5: Gültigkeit, vorab festgelegt.** `measure.sh` für die Suiten `baseline`, `runtime-a` und `runtime-b`, je Profil S und M, je 3 kalte und 3 warme Läufe. Messung 300 s, warm nach 120 s. Die Dateien von `runtime-a` und `runtime-b` tragen `budgetsSha256` `fd5555…c81e` und `ruleSha256` `b649d1…e908c`. Die Diagnose-Instrumentierung ist aus. Ein Lauf ist ungültig genau dann, wenn während seiner Messung ein fremder Slot in `tb-status` steht oder `some avg10` außerhalb der Projekt-Container über 10 % liegt (Schwelle dieses Plans), oder wenn er abbricht. Einzelne Läufe werden **nicht** nachgeholt: `ResultWriter` schreibt mit `CREATE_NEW` unter festem Namen, und ein Ersatzlauf neben der erhaltenen Datei ginge ins Maximum ein. Ist ein Lauf ungültig, erhält der ganze Ordner `FEHLVERSUCH.md` mit dem Grund (Präzedenz 2026-12-06), und die ganze Reihe wird an einem neuen UTC-Tag wiederholt. Das Kriterium hängt nicht am Ergebnis; eine gültige Reihe wird nie wiederholt.
- [ ] **Schritt 6: Markierungen und Prüfung vor dem Commit.** Ist die Reihe vollständig und gültig: `perf/results/2026-12-07/ABGELOEST.md` und `perf/results/2026-12-08/ABGELOEST.md` mit Verweis auf den neuen Ordner im Arbeitsbaum anlegen. Die Tests lesen das Dateisystem, nicht Git; erst mit Markierung sind `BaselineCompletenessTest` (`all baseline runs come from one commit`) und `ComparisonCompletenessTest` erfüllbar. Dann `./gradlew :perf:test --tests "org.protrack.perf.*CompletenessTest" --tests "org.protrack.perf.result.*"` über `tb-run`. Rot: Markierungen wieder entfernen (nicht committet), Befund, Vorlage. Die alten Rohdateien bleiben unberührt.
- [ ] **Schritt 7:** `./gradlew :perf:evaluate`. Der Bericht entsteht nur so. Erwartet werden drei Zeilen. Lautet G1 nicht `Variante B`, folgt Stopp und Vorlage (siehe Abbruchregeln). Erwartet ist `B`, weil Bedingung (2) an der Größe der Engine-Tabellen hängt und nicht an der Latenz.
- [ ] **Schritt 8:** `./gradlew :perf:test` über `tb-run`. Die beiden Tests zu ADR 0003 bleiben grün, weil sie fest die Ordner 2026-12-07 und 2026-12-08 lesen (Aufgabe 42). Rot ist nur der neue Test zu ADR 0007 aus Aufgabe 51, sobald dieser angelegt ist; beide Commits gehen gemeinsam nach `main`.
- [ ] **Schritt 9:** Ein Commit für Reihe und Markierungen, mit Ist-Aufwand: `git add perf/results/<neuer ordner> perf/results/2026-12-07/ABGELOEST.md perf/results/2026-12-08/ABGELOEST.md docs/nachweise/stufe-0-nachweisbericht.md docs/nachweise/stufe-0-ist-aufwand.md`, `git commit -m "perf(perf): miss Kernoperationen und Laufzeit B nach der Nacharbeit an den Lesewegen"`.
- [ ] **Schritt 10:** Aufräumen nach dem Abschnitt „Ausführung in Wellen", für alle sechs Kombinationen aus Profil und Suite `perf/scripts/db.sh down`. Die Volumes bleiben bis zur Annahme von ADR 0007, danach werden sie gelöscht (aus Seed 1 wiederherstellbar). `df -h ~` und `tb-status` prüfen.

### Aufgabe 51: ADR 0007 und Anschluss an Aufgabe 40

**Dateien:** `docs/adr/0007-g3-nach-nacharbeit-lesewege.md` (neu), `docs/adr/README.md` (Zeile 0007 in der Zuordnungstabelle: `0007-g3-nach-nacharbeit-lesewege.md`, S0-4/S0-6b, G3 nach der Nacharbeit an den Lesewegen, Aufgabe 51), `perf/src/test/kotlin/org/protrack/perf/eval/DecisionRecordTest.kt`, `docs/roadmap.md` (Risikozeile Abschnitt 9: Stand), `docs/nachweise/stufe-0-ist-aufwand.md`.

- [ ] **Schritt 1: Roter Test.** `DecisionRecordTest` → `ADR 0007 is dated after every run it rests on and states the G3 line of the report`, über `readResults` (also die neue Reihe). ADR 0003 bleibt angenommen und unverändert; seine Tests lesen nach Aufgabe 42 fest 2026-12-07 und 2026-12-08. Dazu ein Test, der die README-Zeile 0007 verlangt.
- [ ] **Schritt 2:** ADR 0007 mit ADR-Kopf, `Aufgabe: S0-4/S0-6b`.
  - „Kontext": Entscheidung vom 2026-12-10, Ursachen mit Belegen.
  - „Entscheidung": Zeile `Ergebnis G3: …` genau wie im Bericht.
  - „Belege": Dateinamen der neuen Reihe, Verweis auf `perf/diagnose`.
  - „Folgen": Absatz „Grenzen der Messung" wörtlich aus dem Kopf des Stufe-0-Plans.

  Den Status setzt der Auftraggeber.
- [ ] **Schritt 3:** Lautet G3 `gehalten`: In der Roadmap wird der Stand der Risikozeile nachgetragen. Die Budgets sind ab jetzt Freigabekriterium jeder Stufe. Aufgabe 40 darf beginnen. Lautet G3 `verletzt`: siehe Abbruchregel 7.
- [ ] **Schritt 4:** Tests grün, Commit mit Ist-Aufwand: `git commit -m "docs(adr): halte G3 nach der Nacharbeit an den Lesewegen fest (ADR 0007)"`.

## Messplan

**Einordnung:** Die neue Reihe misst den nachgearbeiteten Code. Die Entscheidung vom 2026-12-10 deckt sie („danach neue Messung"). Sie wiederholt die gültige Basis nicht. Präzedenzfall für die Form ist 2026-12-06 → 2026-12-07: eigener Ordner, ein Commit, alter Ordner bleibt im Repository.

**Bedingungen (unverändert nach ADR 0002 und den Messregeln):**

- Profile: S mit PG `--cpus=1 --memory=2g` und JVM `-XX:ActiveProcessorCount=1 -Xmx1536m`; M mit PG `--cpus=2 --memory=5g` und JVM `2`, `-Xmx3g`.
- Pool S30/M105, `max_connections` S100/M150, Sampler außerhalb des Pools. PostgreSQL sonst auf Standard, auch JIT und Autovacuum.
- Datensatz `arch-1m`, Seed 1 (1,1 Mio. Arbeitspakete, 1 Mio. offen, heißes Projekt mit 20 998 Tickets), ein Volume je Suite, Stand je Volume protokolliert.
- Lastform: Closed Loop, 25 VUs auf S und 100 auf M, Pacing 1 s, 80 % im heißen Projekt, Mix aus `LoadProfile`.
- Je Suite und Profil 3 kalte und 3 warme Läufe. Kalt bedeutet Container-Neustart, Seitencache geleert, neue JVM. Warm bedeutet 120 s Vorlauf, danach 300 s Messung.
- Suiten: `baseline` (Kennung `S0-4`, siehe E-G3-2), `runtime-a` und `runtime-b` am selben Commit, alle an einem UTC-Tag. `rechenkern` wird nicht neu gemessen; das Ergebnis ist gehalten und hängt nicht an der Datenbank.
- `testbox` exklusiv, alle Läufe über `tb-run`, `tb-status` und `/proc/pressure/cpu` während der Läufe im Protokoll.

**Wertung (unverändert):** nur warme Läufe, Maximum über drei Läufe, `errors > 0` gilt als Verletzung. Über G3 entscheidet S, M steht im Bericht. Dazu kommt `db.total.bytes` aus baseline und aus der gewählten Variante; die neuen Indizes werden mitgewertet.

**Alte Reihen:** `2026-12-07` und `2026-12-08` bleiben unverändert im Repository und tragen nach Abschluss der neuen Reihe `ABGELOEST.md` (im selben Commit wie die neue Reihe). Sie zählen dann für keine Auswertung außer den beiden Tests zu ADR 0003, die fest auf sie zeigen; `ResultFilesTest` prüft sie weiter. `FEHLVERSUCH.md` wird für sie nicht verwendet, denn sie sind gültige Messungen. G1 wird mit der neuen Reihe nach derselben eingefrorenen Regel erneut ausgewertet.

**Diagnose:** Diagnose- und Probeläufe liegen unter `perf/diagnose/` und zählen für keine Wertung. Eine gültige formale Reihe wird nicht wiederholt, um ein besseres Maximum zu bekommen; ungültig ist eine Reihe nur nach dem vorab festgelegten Kriterium aus Aufgabe 50, Schritt 5.

## Abbruchregeln

1. **Budgets nie ändern.** Kein Budget, keine Schwelle, keine Regel, keine Hardware-, JIT-, `work_mem`-, `plan_cache_mode`- oder Pool-Einstellung wird angepasst, damit G3 hält. Wäre das nötig: Stopp und Vorlage nach Roadmap, Abschnitt 5.
2. **Ohne Ablöseregel keine Messung.** Ohne Antwort zu E-G3-1 und E-G3-2 startet Aufgabe 50 nicht. Eine Reihe neben 2026-12-07 würde sonst mit den alten Werten verrechnet.
3. **Sicherheit.** Ist ein Äquivalenz- oder Angriffstest rot oder fehlt der Vermerk mit `Reviewed-by:`, wird der neue Wortlaut nicht übernommen, und es gibt keine Messung mit ihm. Bei einem Leck gilt sofort wieder der alte Wortlaut.
4. **Tor 1 (Aufgabe 44).** Ursache nicht belegt oder Streuung nicht eingegrenzt: keine Optimierung, Vorlage.
5. **Tor 2 (Aufgabe 47).** Verfehlt eine Operation ihr Ziel ohne Last nach zwei Nachbesserungen: Vorlage E-1. Weiter nur nach Entscheidung.
6. **Tor 3 (Aufgabe 48).** Liegt auf S ein p95 oder p99 über 80 % des Budgets, gibt es Fehler, streuen die Läufe bimodal, ist die Drosselung über der Schwelle oder lief Fremdlast: keine formale Messung. Höchstens zwei Nachbesserungsrunden, danach Vorlage.
7. **Budget mit vertretbarem Aufwand nicht erreichbar.** Zeitbox 14,0 PT ohne Eskalation (Schätzung). Bei Überschreitung um mehr als 30 % oder wenn die formale Reihe G3 erneut verletzt: Stopp. Der Bericht kommt aus `evaluate` („G3 ist verletzt …"), dazu eine Vorlage mit Belegen und den Kosten weiterer Maßnahmen (E-1, E-G3-7, anderer Nummernmechanismus). Stufe 1 beginnt nicht, und es gibt keine eigenmächtige weitere Runde. Strukturell gefährdet sind nach heutiger Kenntnis `workitem.create` (eine Zählerzeile im heißen Projekt, 100 ms p95), `workflow.migrate_batch` (500 Einzeltransaktionen auf 1 CPU, auch in schnellen Läufen p95 rund 9,5 s) und die leichten Operationen mit p95 nahe 80–90 ms in schnellen Läufen.
8. **G1 kippt.** Liefert `evaluate` mit der neuen Reihe nicht `Variante B`: Stopp, ADR 0007 wird nicht geschrieben, Vorlage. Ein Mensch überstimmt die Regel nicht, und die Regel wird nicht angepasst.
9. **Fremdlast.** Ist `testbox` beim Start eines Messblocks nicht exklusiv: warten. Lief ein Lauf nach dem Kriterium aus Aufgabe 50, Schritt 5 unter Fremdlast: ganze Reihe `FEHLVERSUCH.md`, Wiederholung an einem neuen UTC-Tag; kein Nachholen einzelner Läufe.
10. **Roadmap-Treue.** Verlangt ein Schritt eine geänderte `_v1`-View, eine Kopie fremder Spalten oder Tabellen über Modulgrenzen hinweg, eine geänderte Definition einer gemessenen Operation, eine neue Funktion, eine Oberfläche, eine API oder Rechteverwaltung: abbrechen und vorlegen. Neue `_v2`-Leseviews im Besitzer-Modul und Indizes sind erlaubt. Einzige Ausnahme: die Kopie von `status_key` in `work_item_agile` nach ADR 0008 (Entscheidung E-G3-3, Nachtrag 2026-12-12), befristet bis S1-6b.

## Auswirkungen auf Aufgabe 40, G5 und Roadmap

- **Aufgabe 40** beginnt erst nach Aufgabe 51 mit `Ergebnis G3: gehalten`. Bis dahin gilt ihre Festlegung „G3 verletzt: Stufe 0 ist nicht abgeschlossen, die Kalibrierung nennt den Stand vorläufig". Die Aufgaben 41 bis 51 tragen eigene Zeilen in `stufe-0-ist-aufwand.md` und werden in der Kalibrierung dem Paket S0-4 (41 bis 44, 47, 48, 50), S0-2 (45, 46) bzw. S0-6b (49, 51) zugeordnet. Die Nacharbeit erhöht den Ist-Aufwand von Stufe 0 und damit `r` für die Nicht-Routine-Gruppe. Sie wird in der Kalibrierung als eigene Zeile „Nacharbeit G3" ausgewiesen.
- **G5** (Zeitrahmen, Teamgröße) verschiebt sich um die Dauer dieser Gruppe einschließlich der Wartezeiten auf Entscheidungen, Prüfstunde und Messung.
- **Roadmap:** Stufe 0 verlängert sich wie in G3 vorgesehen. Die Risikozeile „Schwere Lesevorgänge mit Rechteprüfung sind CPU-gebunden" wird bei G3 gehalten mit Stand und Verweis auf ADR 0007 ergänzt. Der Kandidat „Optimierung der Rechteprüfung in S1-1b" entfällt dann für den Lesepfad. Der Schutz von `security_level.rank` und `security_level.project_id` bleibt in S1-1b. Bei G3 gehalten sind die Budgets ab sofort Freigabekriterium jeder Stufe, also muss jede Stufe-1-Abfrage das neue Fragment nutzen und die Plan-Form-Tests bestehen.
- Offene Entscheidungen E8 und E10 berühren diese Gruppe nicht. E1 bis E8 müssen vor dem Abschluss von Stufe 0 vollständig sein.

## Offene Entscheidungen des Auftraggebers

| Nr. | Frage | Empfehlung | Sperrt |
|---|---|---|---|
| E-G3-1 | Wie werden die gültigen Reihen 2026-12-07 und 2026-12-08 nach der Neumessung behandelt? | Markierung `ABGELOEST.md` mit Verweis auf die neue Reihe, gesetzt im selben Commit wie die vollständige neue Reihe. Ausschluss aus Wertung und Completeness-Tests; die Tests zu ADR 0003 lesen fest die alten Ordner; `ResultFilesTest` liest weiter streng. | 42, 50 |
| E-G3-2 | Wird `runtime-a` am neuen Commit mitgemessen, und wie wird G3 dokumentiert? | `runtime-a` mitmessen, Volume bei Bedarf neu erzeugen (`ComparisonCompletenessTest` bleibt unverändert; G1 wird nach derselben Regel bestätigt, Kippen ist Abbruchgrund). Neues ADR 0007 statt Änderung von ADR 0003. Baseline-Reihe mit Kennung `S0-4`. | 50, 51 |
| E-G3-3 | Falls Tor 2 bei `board.load` verfehlt wird: welche Option aus E-1 (a: Regelausnahme mit Kopie von `status_key` in `agile`; b: `project_id` und Index je Modul über `_v2`-View; c: Stopp)? | Erst nach Beleg aus Tor 2 entscheiden. Vorab: E-1b nur, wenn der Join die Kosten trägt; E-1a nur als bewusste Ausnahme vom Tabellenbesitz mit Ablaufdatum S1-6b; sonst E-1c. Keine Trigger-Projektion im Besitz von `query`. | 47 (nur bei Eskalation) |
| E-G3-4 | Freigabe des neuen Wortlauts von `AccessPredicate.workItem` im Plan-Kopf, und wer hält die neue Prüfstunde „Rechteprüfung in SQL"? | Wortlaut A freigeben: bedeutungsgleich, nur die äußere Bedingung wandert vom `JOIN … ON` ins `WHERE`. B nur als Rückfall, falls A den Plan-Form-Test nicht besteht (nie offener, unter V0006 gleichwertig), dann mit erneuter Freigabe. Prüfer wie beim bisherigen Vermerk (MR). | 45 (Merge) |
| E-G3-5 | Nur bei Beleg: Darf der Lasttreiber auf den Produktweg der Nummernvergabe (`JdbcWorkItemNumbers`) umgestellt werden, und dürfen Ticketnummern Lücken haben? | Produktweg ja. Lücken nein, solange Kürzen der Transaktion reicht. | 49 |
| E-G3-6 | Dürfen Diagnoseläufe mit Instrumentierung (`pg_stat_statements`, `auto_explain`, Sperrprotokoll) laufen, und darf ein passiver Mitschnitt von `cpu.stat`, `/proc/pressure/cpu` und `tb-status` außerhalb von PostgreSQL Probelauf und formale Reihe begleiten? | Instrumentierung nur in Aufgabe 44. Passiver Mitschnitt in Probelauf und formaler Reihe ja: er ändert die Messbedingung nicht und ist Grundlage des Gültigkeitskriteriums. Alles in PostgreSQL bleibt dort aus. | 44, 48, 50 |
| E-G3-7 | Nur bei Beleg (Tor 1 Frage f oder Tor 3): Darf `migrate_batch` Tickets in Gruppen zu je N in einer Transaktion verarbeiten, mit `SAVEPOINT` je Ticket für die Fehlerisolation? Und falls leichte Operationen allein Tor 3 reißen: Vorlage statt weiterer Runde? | Erst messen (Aufgabe 44, Schritt 4). Bei Beleg ja zu Gruppen mit Savepoint, weil `MigrationReport` und `migration-error-cases.json` je Ticket gleich bleiben müssen (Test gegen die Fehlerfälle, `ruleSha256` unverändert); berührt den G1-Weg von B, daher Fremdprüfung. Für die leichten Operationen keine Maßnahme ohne Beleg aus `cpu.stat`. | 46/49 (nur bei Beleg) |

Nicht als Entscheidung vorgelegt, weil der Plan es festlegt: Board, Gantt und Get bleiben eigenes SQL im Lasttreiber (ein App-Weg wäre vorgezogenes S1-6b). Sie nutzen dasselbe Fragment wie die App, deshalb misst G3 dieselbe Rechteprüfung.

## Risiken

- **Sicherheit.** Ein neuer Wortlaut der Rechteprüfung kann ein Leck öffnen. Mit Option A ist das Risiko kleiner, weil die Bedeutung gleich bleibt; Gegenmittel bleiben das Äquivalenz-Orakel über mindestens 500 Seeds (auch mit Invariantenverletzungen), Angriffstests, Fremdprüfung und eine menschliche Prüfstunde vor dem Merge.
- **Option A reicht dem Planer nicht.** Wählt PostgreSQL trotz Semi-Join einen Nested Loop mit parametrisiertem Innenpfad, läuft der Rechte-Teilbaum wieder je Zeile. Der Plan-Form-Test misst deshalb Loops und Buffer-Hits des Teilbaums, nicht das Fehlen eines SubPlan-Knotens. Rückfall ist Option B mit erneuter Freigabe.
- **Testdaten und echte Daten weichen ab.** Plan-Form-Tests auf rund 110 000 Zeilen können andere Pläne zeigen als `arch-1m`. Maßgeblich ist Tor 2 auf `arch-1m`; die Tests sichern nur die Form gegen Rückfälle.
- **`board.load` bleibt zu teuer.** Nach dem Prädikat-Umbau bleibt ein Join über rund 20 500 Zeilen mit Sort. Die Plankosten können über `jit_above_cost` bleiben, dann bleibt auch JIT. Ob 15–40 ms CPU je Aufruf auf 1 CPU unter 25 VUs reichen, ist offen. Ein Index in Ausgabereihenfolge ist ohne Regelausnahme nicht möglich (E-1).
- **Streuung der Läufe ungeklärt.** S hatte 796 gegen 3 277 Operationen bei gleichem Commit. Weil das Maximum zählt, kann ein einzelner langsamer Lauf G3 erneut kippen. Gegenmittel sind Tor 1, Tor 3 mit drei Läufen je Art und 80 % Reserve, und eine exklusive, während des Laufs überwachte `testbox`.
- **Leichte Operationen und `transition`/`start` knapp, auch ohne schwere Lesewege.** In den schnellen B-Läufen lagen `get`, `update_title`, `rerank` über Budget und `transition` über 80 %; p99 von `transition` und `start` liegen schon heute bei 99 % bzw. 98 %. Die Hypothese CPU-Drosselung ist nicht gemessen; ist sie falsch, gibt es keine vorbereitete Maßnahme, und der Ausgang ist eine Vorlage (E-G3-7).
- **`migrate_batch`.** Auch die schnellen Läufe lagen bei p95 9,5–9,9 s und p99 bis 12,4 s. Der Index macht `openTickets` billig; die 500 Einzeltransaktionen je Stapel auf 1 CPU bleiben. Erwartung: ohne E-G3-7 hält `migrate_batch` das Budget wahrscheinlich nicht. Bei wenigen Stichproben reißt ein einzelner Ausreißer das Budget.
- **`db.lock_wait` und `create` strukturell knapp.** Auf S gibt es 1–7 Stichproben je Lauf, damit ist p95 das Maximum. Eine Zählerzeile mit 20 VUs im heißen Projekt bei einem Budget von 100 ms für `create`. Möglicher Ausgang ist eine Vorlage, keine Budgetänderung.
- **Ungültige Reihe kostet einen Messtag.** Ohne Nachholen einzelner Läufe wird bei Fremdlast die ganze Reihe wiederholt (rund 6 h). Das ist der Preis eines vorab festen, nicht ergebnisabhängigen Kriteriums.
- **Datensatzstand der Volumes.** Frühere Läufe haben Tickets angelegt und Gruppen migriert; die drei Volumes sind nicht identisch. Gegenmittel: Protokoll je Volume, bei Zweifel Neuerzeugung vor dem Messtag.
- **G1 könnte bei der Neumessung kippen.** Das ist unwahrscheinlich, weil Bedingung (2) an der Größe der Engine-Tabellen hängt (A rund 6,1 Mio. Zeilen gegen 3,5 Mio.). Es ist trotzdem als Abbruchregel 8 geregelt.
- **Governance vor Technik.** Ablöseregel, `runtime-a`, ADR-Form, Prüfstunde und gegebenenfalls E-1/E-G3-7 können die Messung länger blockieren als die Technik. Stufe 0 verlängert sich.
- **`db.total.bytes`.** Neue Indizes vergrößern die Datenbank. Die Wirkung ist voraussichtlich gering (Schätzung), sie wird aber mitgewertet.
