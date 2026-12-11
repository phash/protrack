# Befund Diagnose Lesewege (Aufgabe 44, Tor 1), 2026-12-11

Stand: Zweig `spur/j2` (`e51a555`, Code der Lesewege wie `main` nach Aufgabe 43), Datensatz `arch-1m` (Seed 1), `testbox`, Slot `protrack:44-diagnose`. Instrumentierung nach E-G3-6: `pg_stat_statements`, `auto_explain` ab 200 ms (ohne `log_analyze`), Sperrprotokoll, `cpu.stat` von PostgreSQL und JVM, `/proc/pressure/cpu`, `tb-status`.

## Datensatz (Schritt 1)

Beide Volumes (`protrack-perf-baseline`, `protrack-perf-runtime-b`) wurden am Morgen aus `arch-1m`, Seed 1, neu erzeugt (Generator 242 s bzw. 345 s, `*-generate.txt`); der Generator schließt mit `ANALYZE` ab (`CopyDataGenerator.kt:114`). Protokoll vor den Läufen (`dataset-*-before.txt`), für beide Volumes gleich: 16 Migrationen bis `0016`, 1 100 000 Arbeitspakete, davon 1 000 000 offen, heißes Projekt 20 000 (alle offen), 0 durch frühere Läufe angelegt, 0 Titel geändert, alle Migrationsgruppen `perf_mig_*` auf Version 1 mit je 500 offenen Tickets. Die Volumes weichen damit weder voneinander noch vom Seed-Stand ab. Hinweis: Die Basismessung vom 2026-12-07 lief auf einem Volume, in dem frühere Läufe das heiße Projekt auf 20 998 Tickets gebracht hatten.

`pg_stat_user_tables` zeigt vor den Läufen keine Zeitpunkte für `last_analyze`: Die Statistik-Zähler gehen beim Neustart des Containers verloren, der Zeitpunkt des `ANALYZE` aus dem Generator ist deshalb nicht ablesbar. Die Läufe starten erst nach dem Generator; ein fehlendes `ANALYZE` würde sich in grob falschen Zeilenschätzungen zeigen, die in `explain-ist-*.txt` nicht auffallen (nicht systematisch geprüft).

Nach allen Läufen (`dataset-runtime-b-after.txt`): 1 101 832 Arbeitspakete, heißes Projekt 21 442, 1 766 von den Läufen angelegt, 3 226 Titel geändert; im Volume runtime-b sind die Gruppen `perf_mig_01` bis `_05` und weitere auf Version 2 migriert.

## Ablauf und Vorbehalte

- Schritte 1 bis 4 liefen in einer Pipeline (`pipeline.sh`) von 10:26 bis 18:43 (Ortszeit).
- **Ein Lauf verloren:** `M baseline warm 3` brach um 17:29 ab. Ursache ist ein `apt upgrade` auf `testbox` (17:28:11 bis 17:29:15, `containerd.io` 2.4.2 → 2.4.3, `docker-ce-cli` 29.10.1 → 29.10.2). Das Update startete die Container neu; PostgreSQL meldete `terminating connection due to administrator command`. Kein Fehler im Code. Nachgeholt um 18:46 (`rerun-m-baseline-3.sh`, gleicher Klon, gleiche Befehlszeile, `exclusive` vorher erfüllt, kein fremder Slot während des Laufs). Die Dateien des abgebrochenen Versuchs liegen unter `abgebrochen/`.
- **Fremdlast:** `exclusive` prüft vor jedem Lauf, nicht während des Laufs. Während dieser Läufe belegten andere Aufträge zeitweise einen zweiten Slot: S baseline warm 1 (lumen-n6), S runtime-b warm 3 (lumen-light CI), M baseline warm 1 und 2 (lumen-n6), M runtime-b warm 1 bis 3 (onkohub CI, lumen). Belege: `*-tb-status.txt`. Die Wirkung ist klein: PostgreSQL schöpfte in jedem Lauf seine Quote aus (S 0,98 von 1 CPU, M 1,96 von 2 CPU, Mittel über den Lauf), auch in den Läufen mit Fremdlast. Die Host-Kennzahl `cpu some` liegt in allen Läufen bei rund 90 bis 93 % und taugt hier nicht als Fremdlastmaß, weil sie die Drosselung der eigenen Container mitzählt.
- **Instrumentierung:** `auto_explain` ohne `log_analyze` und der Sperrsampler (`4 328` Aufrufe, 41 s Summe je S-Lauf) verändern die Werte wenig: `board.load` S p95 57–63 s gegenüber 73,6 s in der Basismessung, `count` 54–61 s gegenüber 73,3 s.

## Ablage

Alle Dateien aus `~/work/protrack-diagnose/2026-12-11/` auf `testbox`. Dateien über 300 KB (Server-Logs mit `auto_explain`, Mitschnitte von CPU, Druck und IO) liegen gzip-komprimiert als `*.gz` vor. `results/` enthält die Messdateien der Diagnoseläufe; sie sind keine Messreihe im Sinne von ADR 0002 und liegen deshalb nicht unter `perf/results/`. `abgebrochen/` enthält den ersten Versuch von M baseline warm 3. `skripte/` enthält die Steuerskripte der Läufe (`pipeline.sh`, `rerun-m-baseline-3.sh`, `repeat-cost-runtime-b.sh`) sowie `dataset-protocol.sql` und `plan-cache-experiment.sql`.

## Ergebnisse der Lastläufe (p95 in ms, Budget in Klammern)

| Profil | Suite | Operation | Budget p95 | warm 1 | warm 2 | warm 3 |
|---|---|---|---|---|---|---|
| M | baseline | `agile.rerank` | 75 | 2 582 | 2 181 | 474 |
| M | baseline | `board.load` | 300 | 98 192 | 99 683 | 117 569 |
| M | baseline | `db.lock_wait` | 50 | 1 400 | 2 377 | 1 194 |
| M | baseline | `gantt.load` | 500 | 42 739 | 41 711 | 54 644 |
| M | baseline | `workitem.count` | 200 | 89 921 | 94 082 | 116 240 |
| M | baseline | `workitem.create` | 100 | 2 562 | 3 890 | 1 460 |
| M | baseline | `workitem.get` | 50 | 478 | 301 | 590 |
| M | baseline | `workitem.list` | 150 | 684 | 682 | 1 008 |
| M | baseline | `workitem.update_title` | 75 | 2 394 | 2 336 | 498 |
| M | runtime-b | `agile.rerank` | 75 | 214 | 383 | 383 |
| M | runtime-b | `board.load` | 300 | 39 494 | 98 795 | 111 382 |
| M | runtime-b | `db.lock_wait` | 50 | 814 | 1 030 | 902 |
| M | runtime-b | `workflow.migrate_batch` | 5000 | 50 709 | 63 008 | 116 247 |
| M | runtime-b | `workflow.start` | 100 | 290 | 414 | 468 |
| M | runtime-b | `workflow.transition` | 100 | 301 | 424 | 469 |
| M | runtime-b | `workitem.get` | 50 | 172 | 408 | 433 |
| M | runtime-b | `workitem.list` | 150 | 221 | 578 | 679 |
| M | runtime-b | `workitem.update_title` | 75 | 290 | 380 | 410 |
| S | baseline | `agile.rerank` | 75 | 156 | 193 | 189 |
| S | baseline | `board.load` | 300 | 58 714 | 59 496 | 59 699 |
| S | baseline | `db.lock_wait` | 50 | 293 | 110 | 10 |
| S | baseline | `gantt.load` | 500 | 25 220 | 27 209 | 25 732 |
| S | baseline | `workitem.count` | 200 | 54 489 | 60 787 | 53 993 |
| S | baseline | `workitem.create` | 100 | 707 | 485 | 502 |
| S | baseline | `workitem.get` | 50 | 297 | 295 | 282 |
| S | baseline | `workitem.list` | 150 | 475 | 481 | 493 |
| S | baseline | `workitem.update_title` | 75 | 195 | 199 | 196 |
| S | runtime-b | `agile.rerank` | 75 | 109 | 190 | 190 |
| S | runtime-b | `board.load` | 300 | 59 993 | 62 891 | 56 999 |
| S | runtime-b | `db.lock_wait` | 50 | 508 | 192 | 99 |
| S | runtime-b | `workflow.migrate_batch` | 5000 | 78 495 | 72 893 | 72 298 |
| S | runtime-b | `workflow.start` | 100 | 195 | 197 | 201 |
| S | runtime-b | `workflow.transition` | 100 | 197 | 209 | 199 |
| S | runtime-b | `workitem.get` | 50 | 289 | 300 | 204 |
| S | runtime-b | `workitem.list` | 150 | 481 | 492 | 404 |
| S | runtime-b | `workitem.update_title` | 75 | 197 | 192 | 190 |

Alle Läufe: 0 Fehler bis auf den abgebrochenen ersten Versuch von M baseline warm 3 (Ablage `abgebrochen/`, nicht gewertet).

## Antworten auf die sieben Fragen

### (a) Ist das Prädikat je Zeile im generischen Plan wie im Custom-Plan der Hauptkostenblock?

Ja. In `explain-ist-*.txt` steht in beiden Modi bei `get`, `list`, `count`, `board.load` und `gantt.load` ein `SubPlan` für das Rechteprädikat. Ohne Last, heißes Projekt, Profil S baseline:

| Operation | Custom (ms) | Generisch (ms) | JIT im Custom-Plan |
|---|---|---|---|
| `workitem.count` | 724 | 239 | ja |
| `board.load` | 673 | 369 | ja |
| `gantt.load` (Plan + Abhängigkeiten) | 77 + 106 | 50 + 101 | ja (Abhängigkeiten auch generisch) |
| `workitem.get` | 1,3 | 0,1 | nein |
| `workitem.list` | 1,2 | 1,9 | nein |

`count` läuft auch generisch noch auf die Platte aus (`temp read=2005 written=2005`). Auf den anderen Volumes und auf M sind die Werte gleich (Abweichung unter 15 %, Ausnahme `count` hot custom runtime-b 957 ms).

### (b) Ist die Drosselung messbar?

Ja, und sie ist durchgehend. PostgreSQL wurde in **99 % der CFS-Perioden** gedrosselt (`nr_throttled/nr_periods`), in jedem der 12 Läufe, S wie M. Gedrosselte Zeit je Lauf: S rund 2 000–2 200 s, M rund 1 400–1 600 s, bei rund 450 s Laufzeit. Die JVM des Lasttreibers wurde nie gedrosselt (0,13–0,20 CPU). Damit ist Ursache 4 des Plans (CPU-Sättigung) gemessen, nicht mehr nur abgeleitet. Die p50 der leichten Operationen liegen in den langsamen Läufen bei 90–94 ms, also knapp unter der CFS-Periode von 100 ms.

### (c) Welche `locktype` und Relationen stehen hinter `db.lock_wait`?

Nur die Zählerzeile `work_item_number_seq`. In allen 12 Läufen wartet `UPDATE work_item_number_seq SET next_number = next_number + 1 … RETURNING` auf `transactionid` (ShareLock) oder `tuple` eines anderen `create`, das die Zeile bis zum Commit hält. Die übrigen Wartefälle (auf M 1 bis 8 je Lauf) sind `INSERT` derselben `create`-Transaktionen, die auf eine andere `create`-Transaktion warten, dazu vereinzelt `COMMIT` und ein `UPDATE work_item SET title` in M runtime-b warm 3. Keine Wartefälle auf `FOR UPDATE` in `fire` oder `migrate`, keine auf FK-Prüfungen.

| Lauf | Wartefälle | davon Zählerzeile |
|---|---|---|
| M baseline warm 1 / 2 / 3 | 42 / 94 / 34 | 38 / 86 / 33 |
| M runtime-b warm 1 / 2 / 3 | 114 / 65 / 65 | 111 / 62 / 61 |
| S baseline warm 1 / 2 / 3 | 3 / 1 / 1 | 3 / 1 / 1 |
| S runtime-b warm 1 / 2 / 3 | 7 / 5 / 2 | 7 / 5 / 2 |

Auf S sind es 1 bis 7 Wartefälle je Lauf, auf M 34 bis 114. Die Haltedauer wächst mit der Drosselung (siehe b). Das ist der Beleg, den Aufgabe 49 und E-G3-5 verlangen; ob er nach Aufgabe 45 noch trägt, zeigt erst der Probelauf (Tor 3).

### (d) Kippt der Plan nach fünf Ausführungen?

Ja, je Verbindung nach der **neunten** Ausführung. `auto_explain` zeigt für `board.load` je Backend dieselbe Folge: die ersten neun Ausführungen mit JIT und Seq Scan auf `work_item_agile` (Custom-Plan), ab der zehnten ohne JIT (generischer Plan). Neun = vier Ausführungen vor dem Server-Prepare des JDBC-Treibers (`prepareThreshold=5`) plus fünf Custom-Pläne, nach denen PostgreSQL (`plan_cache_mode=auto`) den generischen Plan wählt. Beispiel S runtime-b warm 3, Backend 98: `JJJJJJJJJ-------`.

Gegenprobe ohne Last in einer psql-Sitzung (`plan-cache-S-baseline.txt`, `skripte/plan-cache-experiment.sql`, je Abfrage acht `EXECUTE` mit `plan_cache_mode = auto`): Nach fünf Custom-Plänen wechselt PostgreSQL auf den generischen Plan (`pg_prepared_statements`: `custom_plans` 5, `generic_plans` 3). Dauer je Ausführung in ms:

| Abfrage | Ausführung 1–5 (Custom) | Ausführung 6–8 (generisch) |
|---|---|---|
| `board.load` | 672, 537, 491, 465, 460 | 264, 259, 339 |
| `workitem.count` | 474, 456, 482, 512, 507 | 202, 198, 196 |
| `gantt.load` (Planteil) | 63, 64, 61, 63, 64 | 175, 172, 256 |

Für `gantt.load` ist der generische Plan also schlechter als der Custom-Plan; das trifft Aufgabe 45 und Tor 2 (Ziele gelten im generischen Plan).

Unter Last kostet `board.load` mit Custom-Plan im Median 34–40 s, mit generischem Plan 2,2 s (S runtime-b warm 3: 224 Custom, 76 generisch). `count` zeigt dasselbe Muster mit Unterbrechungen (kalte Benutzer erhalten auch als Custom-Plan keinen JIT).

### (e) Was unterscheidet den langsamen vom schnellen Modus?

Wie viele Verbindungen im Lauf die neunte Ausführung der schweren Lesewege hinter sich bringen. Jeder Lauf startet eine neue JVM mit neuem Pool; „warm" heißt nur, dass der Datenbank-Cache warm ist, nicht die Plan-Caches der Verbindungen. Solange die Verbindungen Custom-Pläne mit JIT ausführen, verbraucht jede schwere Abfrage ein Vielfaches an CPU; bei 99 % Drosselung verlängert das alle anderen Operationen. Kommen die Verbindungen früh über die Schwelle, wird CPU frei, die Verbindungen erreichen die Schwelle noch schneller, und der Lauf kippt in den schnellen Modus. Ein Zufall im Mix reicht dafür.

Beleg im Diagnoselauf: S runtime-b warm 3 lief schneller als warm 1 und 2 (`board.load` p50 17,7 s statt 38,6 und 39,6 s; `update_title` p50 8 ms statt 90 und 92 ms; `migrate_batch` p50 14,0 s statt 68,8 und 67,6 s). Genau in diesem Lauf liefen 76 von 300 `board.load` generisch, in warm 1 und 2 nur 10 von 225 und 5 von 216.

Nicht die Ursache: Autovacuum (`autovacuum_count` von `work_item`, `work_item_agile` und `work_item_workflow` vor und nach jedem S-runtime-b-Lauf 0; tote Zeilen wachsen nur bis 13 488 in `work_item_workflow`), SerialGC (JVM nie gedrosselt, 0,2 CPU). JIT unter Konkurrenz ist ein Teil der Ursache: die Custom-Pläne tragen 250–280 ms JIT-Kosten je Ausführung ohne Last (Inlining und Optimierung).

Folge für die Messung: Die Streuung ist ein Effekt der Messanordnung (frische Verbindungen, kurze Läufe), nicht der Daten. Im Betrieb mit langlebigem Pool liefen die schweren Lesewege überwiegend generisch. Auch generisch reißen sie die Budgets: `board.load` 290–370 ms ohne Last (Budget p95 300 ms), unter Last 2,2 s im Median. Aufgabe 45 bleibt nötig. Ob Aufgabe 50 die Plan-Caches vor der Messung füllt (Aufwärmen je Verbindung), ist eine Frage an den Auftraggeber, weil sie die Messbedingung ändert (siehe Tor 1).

### (f) Wie teuer ist ein `migrate_batch`-Stapel ohne Last?

Weit unter 4 000 ms. Fünf Stapel zu je 500 Tickets auf S, nacheinander, ohne Lasttreiber (`cost-S-runtime-b-summary.txt`):

| Stapel | Dauer (ms) | je Ticket (ms) | Statements (Anteil Client-Zeit) | `openTickets` (2 Aufrufe) | Commits |
|---|---|---|---|---|---|
| 1 | 515 | 1,03 | 1 504 (53 %) | 31,7 ms | 502, je 0,36 ms |
| 2 | 422 | 0,84 | 1 502 (55 %) | 33,6 ms | 500, je 0,32 ms |
| 3 | 390 | 0,78 | 1 502 (54 %) | 27,8 ms | 500, je 0,31 ms |
| 4 | 420 | 0,84 | 1 507 (57 %) | 32,8 ms | 505, je 0,32 ms |
| 5 | 859 | 1,72 | 1 502 (71 %) | 265,8 ms | 500, je 0,43 ms |

Je Stapel rund 1 500 Statements (je Ticket `SELECT … FOR UPDATE`, `statusBelongsToVersion`, `UPDATE`) und 500 Commits mit WAL-Flush (`io_wal_fsyncs` 501). Die Commits kosten zusammen 150–220 ms, also 30–40 % des Stapels; `openTickets` 6–8 %, im fünften Stapel 31 %. Der Sprung im fünften Stapel passt zu (d): Ab der fünften Wiederverwendung wählt PostgreSQL den generischen Plan, und der ist für `openTickets` teurer (EXPLAIN ohne Last: Custom 32 ms, generisch 142–221 ms für den ersten Aufruf).

Der Stapel ohne Last liegt damit bei rund einem Zehntel des Budgets (5 000 ms). Unter Last lag er bei p95 50,7 s (M) bis 78,5 s (S). Die Differenz ist Warten auf CPU (siehe b). **E-G3-7 wird nicht fällig**: Die Schwelle „ohne Last über 4 000 ms abzüglich `openTickets`" ist weit verfehlt. In der Wiederholung der Probe (siehe g) dauerte ein Stapel 19,4 s; das lag am IO-Stau des Hosts (Commits bis 440 ms), nicht an den Kosten des Stapels.

### (g) Liegen die leichten Operationen ohne Last weit unter Budget?

Für `get`, `update_title` und `rerank` ja. Für `transition` und `start` im Median ja, im p95 nicht eindeutig. Je 200 Aufrufe nacheinander auf S (ms):

| Operation | Suite | p50 | p95 | p99 | Budget p95 |
|---|---|---|---|---|---|
| `workitem.get` | baseline | 1,4 | 3,3 | 4,2 | 50 |
| `workitem.get` | runtime-b | 0,5 | 1,7 | 2,9 | 50 |
| `workitem.update_title` | baseline | 0,7 | 1,5 | 2,9 | 75 |
| `workitem.update_title` | runtime-b | 0,4 | 0,9 | 1,1 | 75 |
| `agile.rerank` | baseline | 0,7 | 2,2 | 2,9 | 75 |
| `agile.rerank` | runtime-b | 0,6 | 1,8 | 2,0 | 75 |
| `workflow.transition` | runtime-b | 1,1 | 97,8 | 164,4 | 100 |
| `workflow.start` | runtime-b | 1,6 | 192,0 | 206,0 | 100 |

Die Ausreißer bei `transition` und `start` liegen ausschließlich im Commit (`commit_ms` gleich Aufrufdauer bis auf 1–3 ms) und in einem zusammenhängenden Zeitfenster: `transition` Aufrufe 141–200 und `start` Aufrufe 1–39. Im selben Fenster (17:42:06 bis 17:42:30 UTC) stieg der IO-Druck des Hosts (`/proc/pressure/io`, `some avg10`) von unter 1 % auf bis zu 44 % (`host-io.tsv`). Außerhalb des Fensters liegen beide Operationen unter 2 ms. Woher der IO-Druck kam, ist nicht ermittelt; `tb-status` zeigt keinen anderen Auftrag. **Wiederholung** (18:55, `cost-S-runtime-b-wdh-*`, IO-Druck mitgeschnitten in `host-io-cost-wdh.tsv`): `transition` p50 1,0 / p95 1,7 / p99 2,6 ms, `start` p50 0,8 / p95 1,0 / p99 2,2 ms, alle Commits unter 5 ms. Dafür traf der IO-Stau diesmal den zweiten `migrate_batch`-Stapel: 504 Commits mit p95 190 ms (126 über 20 ms), Stapeldauer 19,4 s; die anderen vier Stapel 430–580 ms. Der IO-Druck stieg wieder auf bis zu 46 % für rund 30 s, diesmal 48 s nach Start der Probe (im ersten Lauf nach 18 s). Damit ist belegt: Die Ausreißer kommen aus einem wiederkehrenden IO-Stau des Hosts, der die WAL-Flushes der Commits um 90–200 ms verzögert; sie hängen nicht an der Operation. Die Quelle ist nicht ermittelt (Kandidaten: Checkpoint der eigenen Datenbank nach den vielen Schreibvorgängen, Writeback des Hosts). Vorschlag für Aufgabe 48 und 50 im Rahmen von E-G3-6 (passiver Mitschnitt): `/proc/pressure/io` und `io.stat` des PostgreSQL-Containers mitschreiben, damit ein Stau im Lauf erkennbar ist.

Bewertung: Ohne Last und ohne IO-Stau liegen alle leichten Operationen weit unter Budget (Erwartung p95 < 10 ms erfüllt). Die Budgetverletzungen unter Last stammen aus der CPU-Sättigung (b). Die Empfindlichkeit von `transition` und `start` für Commit-Latenz ist ein Risiko für Tor 3: Beide schreiben je Aufruf mit Flush, und ihr Budget von 100 ms lässt bei einem IO-Stau keinen Raum.

## Tor 1

**Bestanden.** Für jede verletzte Operation ist die Ursache belegt, die Streuung ist erklärt.

| Operation | Ursache (Beleg) | Maßnahme laut Plan |
|---|---|---|
| `board.load`, `workitem.count`, `gantt.load` | Rechteprädikat je Zeile, Seq Scans, `count` mit Spill, JIT in den Custom-Plänen (a, d); ohne Last 300–720 ms je Abfrage | 47 (rot zuerst), 45, 46 |
| `workitem.get`, `workitem.list`, `create`, `update_title`, `rerank`, `transition`, `start` | Warten auf CPU: PostgreSQL in 99 % der Perioden gedrosselt (b); ohne Last p50 0,4–1,6 ms (g) | keine eigene; Entlastung durch 45; Prüfung in Tor 3 |
| `workflow.migrate_batch` | Warten auf CPU (b); ohne Last 0,4–0,9 s je Stapel (f), bei IO-Stau des Hosts bis 19,4 s (g) | 46 (Index und `openTickets`); E-G3-7 nicht fällig |
| `db.lock_wait` | Zählerzeile `work_item_number_seq`, Haltedauer wächst mit der Drosselung (c) | 49 nur, wenn Tor 3 es verlangt (E-G3-5) |
| Streuung zwischen Läufen | Planwechsel je Verbindung nach der neunten Ausführung; frische Verbindungen in jedem Lauf (d, e) | siehe Vorlage unten |

Damit beginnen Aufgabe 47 (Plan-Form-Tests, rot zuerst), danach 45 im selben Zweig, und Aufgabe 46.

**Vorlage an den Auftraggeber (neu, sperrt nicht 45 bis 47, aber 48 und 50):** Die Messanordnung startet jeden Lauf mit neuen Verbindungen. Die ersten neun Ausführungen jeder schweren Abfrage je Verbindung laufen mit Custom-Plan und JIT, danach generisch. Ob ein Lauf „schnell" oder „langsam" wird, hängt davon ab, wie früh die Verbindungen diese Schwelle erreichen. Das verfälscht vor allem den Vergleich der Läufe, und das Maximum über drei Läufe nimmt immer den ungünstigsten. Optionen:

- **A: Messanordnung unverändert.** Ehrlich gegenüber einem frisch gestarteten Server, aber Streuung bleibt.
- **B: Aufwärmen je Verbindung vor dem Messfenster** (jede Verbindung führt jede Abfrage mindestens zehnmal aus, bevor gemessen wird). Entspricht dem Dauerbetrieb mit langlebigem Pool. Ändert die Messbedingung gegenüber ADR 0002 und den Reihen 2026-12-07 und 2026-12-08; braucht eine Entscheidung des Auftraggebers und einen Nachtrag zu ADR 0002.

Nach Aufgabe 45 kann die Frage kleiner werden: Fällt das Prädikat je Zeile weg und sinken die Plankosten unter `jit_above_cost`, unterscheiden sich Custom- und generischer Plan weniger. Das zeigt Tor 2. Empfehlung: Entscheidung nach Tor 2, vor Aufgabe 48.
