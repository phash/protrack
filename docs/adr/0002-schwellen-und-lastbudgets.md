# ADR 0002: Schwellen zu 5.5 und Lastbudgets

- Status: angenommen
- Datum: 2026-12-08
- Aufgabe: S0-5
- Geprüft von: MR (Auftraggeber), angenommen am 2026-12-08 im Chat, eingetragen durch Claude in seinem Auftrag

## Kontext

Konzept 5.5 legt vorab fest, wann Variante A („immer Engine") gilt: (1) Transitionen halten im 95. Perzentil das Budget, (2) die Engine-Tabellen halten das in Stufe 0 gesetzte Größenbudget, und eine Installation der Stufe S läuft ohne zusätzliche Wartungsschritte, (3) der Migrationsauftrag für einfache Workflows kennt in A nicht mehr Fehlerfälle als in B. Ist eine Bedingung verletzt, gilt Variante B. Die Schwellen zu (1) und (2) werden vor der Messung festgeschrieben, nicht danach.

Konzept 11.2 verlangt Budgets für das 95. und 99. Perzentil je Kernoperation, für die Sperrwartezeit und für den Rückstand der Outbox. Stufe 0 setzt sie nach der ersten Messung; danach sind sie Freigabekriterium jeder Stufe.

Messregel 1 (Roadmap): erst die Basismessung (S0-4), dann Schwellen und Budgets als ADR (S0-5), danach die Vergleichsmessung (S0-6b). Kein Schwellenwert wird nach der Vergleichsmessung geändert. Messregel 4: Die Budgets richten sich nach dem, was für die Bedienung annehmbar ist, nicht nach den Messwerten. G3 prüft die Messwerte aus S0-4, S0-6b und S0-8 gegen diese Budgets.

Die Basismessung liegt in `perf/results/2026-12-07` (Commit `b1b9c3e`, gemessen an `fc0b663`); der Auftraggeber hat sie am 2026-12-07 als Basis für dieses ADR bestimmt. Der Ordner `perf/results/2026-12-06` ist ein Fehlversuch (`FEHLVERSUCH.md`, Poolsättigung) und zählt für keine Auswertung.

Die Zahlen unten sind der Vorschlag des Plans (Aufgabe 15). Sie sind nicht aus der Basismessung abgeleitet. Der Auftraggeber hat sie am 2026-12-08 mit E4 unverändert bestätigt ("Bestätigen wie vorgeschlagen"; Annahme im Chat, eingetragen durch Claude) und ADR 0002 angenommen ("Ja, ADR 0002 annehmen"). `Datum` und `decidedAt` stehen auf dem Tag der Annahme.

## Entscheidung

### Budgets je Operation

Serverzeiten ohne Netz und Darstellung. Die Zahlen folgen aus drei Bedienklassen: direkte Eingabe (Antwort unter 100 ms wirkt sofort), Wechsel einer Ansicht (unter 300 bis 500 ms flüssig), Hintergrundarbeit. Sie gelten für S und M gleich, weil die Bedienung auf beiden gleich annehmbar sein muss.

| Operation | 95. Perzentil (ms) | 99. Perzentil (ms) | Bedienklasse |
|---|---|---|---|
| `workitem.get` | 50 | 150 | direkte Eingabe |
| `workitem.list` | 150 | 400 | Ansicht |
| `workitem.count` | 200 | 500 | Ansicht |
| `workitem.create` | 100 | 300 | direkte Eingabe |
| `workitem.update_title` | 75 | 200 | direkte Eingabe |
| `board.load` | 300 | 800 | Ansicht |
| `agile.rerank` | 75 | 200 | direkte Eingabe |
| `gantt.load` | 500 | 1 200 | Ansicht |
| `db.lock_wait` | 50 | 250 | Anteil an direkter Eingabe |
| `workflow.transition` | 100 | 300 | direkte Eingabe |
| `workflow.start` | 100 | 300 | direkte Eingabe |
| `workflow.migrate_batch` | 5 000 | 10 000 | Hintergrund, Stapel von 500 |
| `planning.recalculate` | 1 000 | 2 000 | synchrone Planänderung (6.2) |

### Budgets je Messgröße

| Messgröße | Höchstwert | Begründung |
|---|---|---|
| `engine.tables.rows` | 3 500 000 | drei Zeilen je offenem Ticket bei 1 Mio. (Instanz, Execution, Task) plus Reserve |
| `engine.tables.bytes` | 2 147 483 648 | 2 GiB; die Engine-Tabellen sollen in den Arbeitsspeicher der Stufe S passen |
| `engine.tables.dead_tuple_ratio` | 0,2 | Standardgrenze von Autovacuum; darüber wäre ein Wartungsschritt nötig |
| `db.total.bytes` | 21 474 836 480 | 20 GiB bei 1,1 Mio. Tickets |
| `outbox.backlog.max` | 1 000 | gemessen ab Stufe 1 |

Maschinenlesbare Quelle: `perf/budgets.json` (Profile `S` und `M`, je 13 Operationen und 5 Messgrößen).

### Bedingungen aus 5.5

- **Bedingung (1):** `workflow.transition` der Suite `runtime-a` hält das 95. Perzentil auf S und auf M.
- **Bedingung (2):** `engine.tables.rows` und `engine.tables.bytes` der Suite `runtime-a` halten den Höchstwert auf S. „Ohne zusätzliche Wartungsschritte" heißt: PostgreSQL mit Standardwerten für Autovacuum, kein `VACUUM`, `REINDEX` oder Aufräumen von Hand während und zwischen den drei warmen Läufen auf S. Das ist erfüllt, wenn `engine.tables.dead_tuple_ratio` in jedem dieser Läufe den Höchstwert hält und `engine.tables.bytes` im dritten Lauf höchstens das 1,10-Fache des ersten beträgt.
- **Bedingung (3):** Gezählt wird nach Ergebnisarten (Antwort (b) zu E2, Vorlage `docs/vorlagen/g1-bedingung-3.md`): Gezählt werden die Ergebnisse, die der Betreiber unterscheidet (Blockerarten nach 5.8 und Fehler am einzelnen Ticket). Erfüllt, wenn A nicht mehr Ergebnisarten hat als B. Diese Bedingung hängt nicht an einer Messung; die Messung von A findet trotzdem statt.

  Stand: Bei einfachen Workflows hat jede Variante drei Ergebnisarten: `BLOCKED_STATUS_MISSING` (F1, F2), `BLOCKED_END_STATUS` (F6) und `FAILED` am einzelnen Ticket (F3, F4, in A auch F5). Danach steht es gleich, (3) ist erfüllt, und die Messung von (1) und (2) entscheidet G1. Nachweis: `docs/nachweise/migration-fehlerfaelle.md`, Abschnitt (a). Die Zuordnung der Fälle F1 bis F6 nach `perf/migration-error-cases.json` überträgt Aufgabe 16; die Datei besteht noch nicht.

  Zum Vergleich, nach Antwort (b) nicht maßgeblich: Zählregel zu Bedingung (3) aus 5.5 (Plan, Kopf, Abschnitt „Workflow-Modell und Laufzeit"): „Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in `MigrationErrorCasesTest` (Aufgabe 23); Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall. Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall. Ein Fall zählt für jede Variante, in der seine Methode läuft. Die Zuordnung steht maschinenlesbar in `perf/migration-error-cases.json` (Aufgabe 16)." Danach steht es seit Fall F6 am 2026-12-07 A = 6, B = 5. Gemeinsam sind F1 (Status fehlt im Ziel), F2 (Zuordnung zeigt auf fehlenden Status), F3 (Ticket wird während des Laufs geändert), F4 (Ziel gehört zu einer anderen Definition) und F6 (Zuordnung zeigt auf einen End-Status, `BLOCKED_END_STATUS`); nur in A gibt es F5 (Zeile verweist auf eine Instanz, die in der Engine fehlt). Nach der Zählregel wäre (3) verletzt.

  Antwort des Auftraggebers zu E2: (b) – 2026-12-06, MR (Auftraggeber); nach Berichtigung des Sachverhalts (A = 6, B = 5) am 2026-12-07 erneut bestätigt, MR (Auftraggeber) (Vorlage `docs/vorlagen/g1-bedingung-3.md`; Zusage im Chat, eingetragen durch Claude).

### Wertung und Messweise

- Wertungsregel: nur warme Läufe, Maximum über drei Läufe, `errors > 0` ist Verletzung. Für G3 entscheidet Profil S; M steht im Bericht. `planning.recalculate` wird für G3 am Netz des heißen Projekts geprüft (5 000 Aufgaben, 7 500 Abhängigkeiten). `db.total.bytes` zählt für G3 in der Suite `baseline` und in der Suite der gewählten Variante.
- Messweise von `db.lock_wait`: Abtastung alle 10 ms über eine eigene Verbindung außerhalb des Pools; eine Wartezeit ist „zuletzt gesehen − Beginn des Wartens". Wartezeiten unter dem Abtastabstand bleiben unsichtbar. Ohne jeden Fund steht eine Stichprobe von 0 ms in der Messdatei.
- Lastform: 25 Benutzer auf S, 100 auf M, eine Operation je Sekunde und Benutzer, 80 Prozent im heißen Projekt, Mischung aus `LoadProfile`.
- Einfrieren: Jede Messdatei der Suiten `runtime-a`, `runtime-b` und `rechenkern` trägt den Hash von `perf/budgets.json`, jede der Suiten `runtime-a` und `runtime-b` zusätzlich den Hash über `RuntimeRule.kt` und `perf/migration-error-cases.json`. Wer Budget oder Regel nach einer Messung ändert, macht jede abhängige Messdatei ungültig. `BudgetsFrozenTest` prüft das.

## Belege

Ausgabe des Tests `baseline covers every kernel budget on S and M` (`BudgetsTest`) über die Basismessung `perf/results/2026-12-07` (Suite `baseline`, warme Läufe 1 bis 3 je Profil; der Fehlversuchsordner `perf/results/2026-12-06` ist ausgeschlossen), Lauf am 2026-12-07 auf `testbox`, nach der Annahme am 2026-12-08 erneut erzeugt und unverändert, Budgets wie oben (angenommen). Werte in ms beziehungsweise in der Einheit der Messgröße; `measured` ist das Maximum über die drei warmen Läufe.

```text
S workitem.get p95 budget=50 measured=303.121411 VIOLATED
S workitem.get p99 budget=150 measured=497.895545 VIOLATED
S workitem.list p95 budget=150 measured=586.392673 VIOLATED
S workitem.list p99 budget=400 measured=786.80467 VIOLATED
S workitem.count p95 budget=200 measured=73302.448268 VIOLATED
S workitem.count p99 budget=500 measured=78486.965742 VIOLATED
S workitem.create p95 budget=100 measured=597.449187 VIOLATED
S workitem.create p99 budget=300 measured=800.74879 VIOLATED
S workitem.update_title p95 budget=75 measured=195.712955 VIOLATED
S workitem.update_title p99 budget=200 measured=510.767751 VIOLATED
S board.load p95 budget=300 measured=73591.255216 VIOLATED
S board.load p99 budget=800 measured=80702.854899 VIOLATED
S agile.rerank p95 budget=75 measured=194.293458 VIOLATED
S agile.rerank p99 budget=200 measured=684.007832 VIOLATED
S gantt.load p95 budget=500 measured=30325.274043 VIOLATED
S gantt.load p99 budget=1200 measured=32311.561571 VIOLATED
S db.lock_wait p95 budget=50 measured=190.435757 VIOLATED
S db.lock_wait p99 budget=250 measured=190.435757 HELD
S workflow.transition p95 budget=100 measured=null NOT_MEASURED
S workflow.transition p99 budget=300 measured=null NOT_MEASURED
S workflow.start p95 budget=100 measured=null NOT_MEASURED
S workflow.start p99 budget=300 measured=null NOT_MEASURED
S workflow.migrate_batch p95 budget=5000 measured=null NOT_MEASURED
S workflow.migrate_batch p99 budget=10000 measured=null NOT_MEASURED
S planning.recalculate p95 budget=1000 measured=null NOT_MEASURED
S planning.recalculate p99 budget=2000 measured=null NOT_MEASURED
S engine.tables.rows gauge budget=3500000 measured=6 HELD
S engine.tables.bytes gauge budget=2147483648 measured=1581056 HELD
S engine.tables.dead_tuple_ratio gauge budget=0.2 measured=0 HELD
S db.total.bytes gauge budget=21474836480 measured=893597375 HELD
S outbox.backlog.max gauge budget=1000 measured=null NOT_MEASURED
M workitem.get p95 budget=50 measured=681.145507 VIOLATED
M workitem.get p99 budget=150 measured=1074.075535 VIOLATED
M workitem.list p95 budget=150 measured=1048.974654 VIOLATED
M workitem.list p99 budget=400 measured=1289.0356 VIOLATED
M workitem.count p95 budget=200 measured=137809.069416 VIOLATED
M workitem.count p99 budget=500 measured=158418.962373 VIOLATED
M workitem.create p95 budget=100 measured=1372.939472 VIOLATED
M workitem.create p99 budget=300 measured=1609.957218 VIOLATED
M workitem.update_title p95 budget=75 measured=392.810668 VIOLATED
M workitem.update_title p99 budget=200 measured=683.256179 VIOLATED
M board.load p95 budget=300 measured=141378.80092 VIOLATED
M board.load p99 budget=800 measured=160347.313244 VIOLATED
M agile.rerank p95 budget=75 measured=395.746786 VIOLATED
M agile.rerank p99 budget=200 measured=602.657732 VIOLATED
M gantt.load p95 budget=500 measured=60805.570775 VIOLATED
M gantt.load p99 budget=1200 measured=69225.509493 VIOLATED
M db.lock_wait p95 budget=50 measured=887.714169 VIOLATED
M db.lock_wait p99 budget=250 measured=902.899609 VIOLATED
M workflow.transition p95 budget=100 measured=null NOT_MEASURED
M workflow.transition p99 budget=300 measured=null NOT_MEASURED
M workflow.start p95 budget=100 measured=null NOT_MEASURED
M workflow.start p99 budget=300 measured=null NOT_MEASURED
M workflow.migrate_batch p95 budget=5000 measured=null NOT_MEASURED
M workflow.migrate_batch p99 budget=10000 measured=null NOT_MEASURED
M planning.recalculate p95 budget=1000 measured=null NOT_MEASURED
M planning.recalculate p99 budget=2000 measured=null NOT_MEASURED
M engine.tables.rows gauge budget=3500000 measured=6 HELD
M engine.tables.bytes gauge budget=2147483648 measured=1581056 HELD
M engine.tables.dead_tuple_ratio gauge budget=0.2 measured=0 HELD
M db.total.bytes gauge budget=21474836480 measured=895342271 HELD
M outbox.backlog.max gauge budget=1000 measured=null NOT_MEASURED
```

`NOT_MEASURED` ist erwartet: Die Basismessung läuft ohne Engine und ohne Workflow-Operationen (`workflow.*`), `planning.recalculate` misst Aufgabe 31, `outbox.backlog.max` gibt es erst ab Stufe 1.

## Folgen

- Bedingung (1) und (2) prüft die Vergleichsmessung (Aufgabe 16) gegen diese Zahlen, Bedingung (3) die Zuordnung in `perf/migration-error-cases.json`. Die Auswertung schreibt ADR 0003.
- **Befund der Basismessung, offener Punkt für G3:** Auf S und auf M verletzen alle acht Kernoperationen und `db.lock_wait` das 95. Perzentil. Weit darüber liegen die schweren Lesevorgänge mit Rechteprüfung: `workitem.count` (S 73 302 ms gegen 200 ms), `board.load` (S 73 591 ms gegen 300 ms) und `gantt.load` (S 30 325 ms gegen 500 ms); auf M etwa doppelt so hoch. Die übrigen Kernoperationen liegen auf S beim 2,6- bis 6,1-Fachen ihres Budgets. Ursache nach Roadmap, Abschnitt 9, Risiko „Schwere Lesevorgänge mit Rechteprüfung sind CPU-gebunden": PostgreSQL hat auf S eine, auf M zwei CPU; der geschätzte Bedarf liegt bei 2,7 beziehungsweise 11 CPU. Alle Operationen teilen sich diese CPU; ob die leichten Operationen ohne die schweren Lesevorgänge ihr Budget halten, zeigt diese Messung nicht. Die Budgets werden wegen des Befunds nicht geändert (Messregel 4). Die Optimierung der Rechteprüfung ist nach der Roadmap ein Kandidat für S1-1b oder ein Ergebnis von G3.
- **Hinweis zur Begründung von `engine.tables.rows`:** Die Begründung rechnet drei Zeilen je offenem Ticket. Nach `docs/nachweise/migration-fehlerfaelle.md`, Abschnitt (c), führt Flowable 8.0.0 je Instanz zwei Executions, einen Task und auch bei History-Level `none` Zeilen in `act_ru_actinst` (3 nach dem Start, 7 nach einer Transition, je weiterer Transition 4 mehr). Danach ist die Begründung „drei Zeilen je offenem Ticket" für Variante A zu niedrig. **Bewusste Entscheidung des Auftraggebers (E4, 2026-12-08):** Er lässt `engine.tables.rows` bei 3 500 000 („Zahl bewusst lassen"; Zusage im Chat, eingetragen durch Claude), in Kenntnis, dass G1 damit voraussichtlich auf Variante B fällt, wenn A die Zahl reißt.
- Das Einfrieren über Hash gilt ab der Annahme am 2026-12-08. Eine Messung der Suiten `runtime-a`, `runtime-b` oder `rechenkern` trägt den Hash der angenommenen Fassung von `perf/budgets.json`; wer die Zahlen danach ändert, macht sie ungültig.

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-07; das Docker-Volume der Messdatenbank liegt unter `/var/lib/docker` auf diesem Datenträger). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.

## Nachtrag 2026-12-12: Aufwärmen je Verbindung (Entscheidung E-G3-9)

Die Diagnose der G3-Nacharbeit (`perf/diagnose/2026-12-11/befund.md`, Fragen d und e) zeigt: Jeder Lauf startet mit einem frischen Verbindungspool. Auf jeder Verbindung plant PostgreSQL die ersten Ausführungen einer Abfrage einzeln (Custom-Plan); erst ab der zehnten Ausführung je Verbindung (PgJDBC bereitet ab der fünften serverseitig vor, PostgreSQL vergleicht danach fünf Custom-Pläne) steht die Wahl fest: generischer Plan, oder weiter Custom-Pläne, wenn der generische teurer geschätzt wird (so bei der ersten Listenseite auf den Testdaten). Bei den schweren Lesewegen ist der Custom-Plan um ein Vielfaches langsamer (`board.load` ohne Last nach Tor 2: 336–554 ms gegen rund 80 ms generisch). Weil die schweren Lesewege nur einen kleinen Teil des Mix ausmachen, erreichen viele Verbindungen den generischen Plan erst spät oder im Messfenster gar nicht. Im Betrieb mit langlebigem Pool liefe dagegen fast jede Ausführung generisch.

Ab diesem Nachtrag gilt für warme Läufe (Wertungsregel oben unverändert):

- Vor dem Vorlauf hält der Messtreiber alle Verbindungen des Pools gleichzeitig und führt auf jeder Verbindung jede lesende Abfrage des Mix zehnmal aus: `workitem.get`, `workitem.list` (erste Seite und, wo das Projekt mehr als eine Seite hat, Folgeseite), `workitem.count`, `board.load` und `gantt.load` (Planzeilen und Abhängigkeiten). Schreibende Operationen und die Workflow-Operationen `workflow.transition` und `workflow.start` (sie schreiben) bleiben aus, damit das Aufwärmen den Datensatz nicht verändert; ihre Lesezugriffe gehen über den Primärschlüssel und waren im Kostenversuch der Diagnose ohne Last schnell (p95 unter 2 ms) (`ConnectionWarmup`, Test `ConnectionWarmupTest`).
- Danach folgen Vorlauf und Messfenster wie bisher. Kalte Läufe wärmen nicht auf.
- Jede Messdatei trägt `environment.connectionWarmupRounds` (10 bei warmen Läufen, 0 bei kalten). Messreihen vor diesem Nachtrag tragen den Eintrag nicht; sie sind mit späteren Reihen nur eingeschränkt vergleichbar.

Budgets und Schwellen ändern sich nicht. Entschieden vom Auftraggeber am 2026-12-11 (E-G3-9, Zusage im Chat, eingetragen durch Claude); die Zahl der Ausführungen am selben Tag auf zehn festgelegt.

## Nachtrag 2026-12-13: `board.load` ohne vorbereitete Anweisung, Parallel-Worker aus (Umbau E-1a, ADR 0008)

Der Spike zu E-1a (`perf/diagnose/2026-12-12-spike-e1a/befund.md`) zeigt zwei Eigenschaften der Messanordnung, die den neuen Index für `board.load` unwirksam machen: Der generische Plan schätzt das heiße Projekt auf ein Zehntel seiner Größe und sortiert (97–156 ms), und nach dem Aufwärmen nach E-G3-9 bleibt PostgreSQL bei diesem Plan. Der Start eines Parallel-Workers kostet im Container mit einer CPU rund 15 ms, mehr als die ganze Abfrage ohne Worker. Ohne Worker und mit Custom-Plan liest `board.load` in Ausgabereihenfolge aus dem Index (3,7–4,8 ms plus 1,5 ms Planung).

Ab diesem Nachtrag gilt, als Ausnahme von „Pool und PostgreSQL-Konfiguration unverändert“ (G3-Plan, Abbruchregel 1):

- **`board.load` läuft ohne serverseitig vorbereitete Anweisung:** PgJDBC `prepareThreshold = 0` nur auf dieser Anweisung (`PGStatement.setPrepareThreshold(0)` per `unwrap`); PostgreSQL plant jede Ausführung mit dem echten Projekt. Alle anderen Anweisungen, der Pool und die Verbindungseinstellungen bleiben unverändert; für `workitem.count`, `workitem.list`, `workitem.get` und `gantt.load` ist der generische Plan gleich gut oder besser.
- **Das Aufwärmen für `board.load` entfällt in der Wirkung:** `ConnectionWarmup` führt `board.load` weiter aus, es entsteht aber keine vorbereitete Anweisung und kein generischer Plan mehr; der Test der vorbereiteten Anweisungen nimmt `board.load` aus. Für die übrigen lesenden Abfragen gilt der Nachtrag vom 2026-12-12 unverändert.
- **`parallel_workers = 0` auf drei Tabellen:** `work_item_agile`, `work_item_workflow` und `work_item`, je als Migration im Besitzer-Modul (V0018, V0019, V0020). Das ist keine Server-Konfiguration; `max_parallel_workers_per_gather` und alle übrigen Einstellungen von PostgreSQL bleiben unverändert.

Budgets, Schwellen, Wertungsregel und Lastform ändern sich nicht. Entschieden vom Auftraggeber am 2026-12-12 nach der zweiten Runde des Spikes (E-G3-3, Nachtrag nach Aufgabe 52; Zusage im Chat, eingetragen durch Claude). Ausführung: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgaben 54 und 57.

## Nachtrag 2026-12-14: Messplatte der testbox (Entscheidung E-G3-14)

Der Probelauf nach dem Umbau E-1a (`perf/diagnose/2026-12-14-probelauf-e1a/probelauf.md`) hat Tor 3 nur in Läufen verfehlt, in denen die NVMe der testbox (HP EX900 ohne DRAM-Cache) einzelne Flushes um 50 bis 250 ms verzögert hat; Ursache belegt in `perf/diagnose/2026-12-13-commit-diagnose/befund.md`. Auf Entscheidung des Auftraggebers liegen die Volumes `protrack-perf-baseline`, `-runtime-a` und `-runtime-b` seit dem 2026-12-14 auf der USB-Platte der testbox (`/srv/tbdata/protrack/volumes/<name>`, eingebunden als bind-Volumes unter unverändertem Namen). Die Mess- und Probeläufe sind auf später verschoben.

Folgen:

- Messreihen auf der USB-Platte sind mit früheren Reihen auf der NVMe nicht vergleichbar. Jede neue Messreihe nennt im Protokoll die Messplatte; vor dem nächsten Probelauf laufen `pg_test_fsync` und ein Kontrolllauf wie Aufgabe 62 des Plans `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md` auf der neuen Platte.
- Ob Tor 3 auf der USB-Platte erreichbar ist, ist offen: Sie ist eine drehende Platte und hat höhere, aber womöglich gleichmäßigere Flush-Zeiten. Das zeigt erst der Kontrolllauf.
- `perf/scripts/db.sh` legt ein fehlendes Volume weiter mit dem Standardtreiber auf der NVMe an. Ein neu erzeugtes Volume muss vor der Messung wie die drei bestehenden auf die USB-Platte umgezogen werden, bis das Skript einen Ablageort kennt.

Budgets, Schwellen, Wertungsregel und Lastform ändern sich nicht. Entschieden vom Auftraggeber am 2026-12-14 (Zusage im Chat, eingetragen durch Claude).

## Nachtrag 2026-12-14: Messplatte nur für die Messläufe (Entscheidung E-G3-15)

`pg_test_fsync` auf der USB-Platte der testbox (Image `postgres:18.7`, 5 s je Test, Verzeichnis unter `/srv/tbdata/protrack`) ergab für `fdatasync` 35 ms je Vorgang (28 Vorgänge je Sekunde), für `open_sync` 85 ms. Auf der NVMe lag derselbe Wert nach dem fstrim bei 0,2 ms (`perf/diagnose/2026-12-14-kontrolllauf/auswertung.txt`). Jeder Commit wartet auf der USB-Platte mindestens so lange; die Schreibwege können 80 % ihres Budgets dort nicht halten (`db.lock_wait` p95 zum Beispiel 40 ms). Die USB-Platte scheidet als Messplatte aus.

Auf Entscheidung des Auftraggebers gilt:

- Die Volumes `protrack-perf-*` bleiben auf der USB-Platte abgelegt (Nachtrag E-G3-14). Für einen Messlauf kopiert `perf/scripts/messplatte.sh stage <suite>…` die nötigen Volumes nach `~/work/protrack-messvolumes` im Dateisystem von `/var/lib/docker` auf der NVMe, bindet sie dorthin und führt `fstrim /` aus. `perf/scripts/messplatte.sh release <suite>…` kopiert sie nach dem Lauf mit allen Änderungen zurück, bindet sie wieder an die USB-Platte und löscht die Kopie.
- Vor jedem Probelauf laufen `pg_test_fsync` und ein Kontrolllauf wie Aufgabe 62 des Plans `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md` auf der NVMe-Kopie. Zeigt der Kontrolllauf einen Stau, beginnt der Probelauf nicht.
- Messreihen nennen im Protokoll die Messplatte. Die Reihen auf der NVMe-Kopie sind mit den früheren Reihen auf der NVMe vergleichbar, nicht mit Reihen auf der USB-Platte.
- Das Risiko der Flush-Staus der NVMe bleibt bestehen; fstrim vor jedem Lauf und der freie Platz verringern es nur.

Budgets, Schwellen, Wertungsregel und Lastform ändern sich nicht. Entschieden vom Auftraggeber am 2026-12-14 (Zusage im Chat, eingetragen durch Claude).

## Nachtrag 2026-12-14: Performance-Gates zurückgestellt (Entscheidung E-G3-16)

Die testbox reicht für die Messungen zu G3 nicht aus (Nachträge E-G3-14 und E-G3-15). Auf Entscheidung des Auftraggebers werden der Probelauf, die Aufgaben 49 bis 51 des Plans `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md` und Tor 3 auf später auf einem größeren Messrechner verschoben. Bis dahin sind die Budgets dieses ADR kein Freigabekriterium der Stufen; die Roadmap geht ohne Performance-Gates weiter. Budgets, Schwellen, Wertungsregel und Lastform bleiben unverändert und gelten für die Nachholung. Auf dem neuen Messrechner laufen vorher `pg_test_fsync` und ein Kontrolllauf wie Aufgabe 62 des Plans `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`; die Hardware wird als Nachtrag zu diesem ADR festgehalten. Entschieden vom Auftraggeber am 2026-12-14 (Zusage im Chat, eingetragen durch Claude).

## Nachtrag 2026-12-15: Messrechner manuelcachyPC (Entscheidung E-G3-17)

Für die Nachholung von G3 (E-G3-16) misst ab sofort manuelcachyPC: AMD Ryzen 5 5600X (6 Kerne, 12 Threads), 31 GiB RAM, CachyOS mit Kernel 7.3.8, Docker mit cgroup v2. Die Volumes `protrack-perf-baseline`, `-runtime-a` und `-runtime-b` liegen in `/var/lib/docker` auf einer Samsung SSD 990 EVO 1 TB (ohne DRAM, Host Memory Buffer), Dateisystem btrfs mit `compress=zstd:1`, `discard=async`, `noatime`; `fstrim.timer` ist aktiv. `pg_test_fsync` (Image `postgres:18.7`, 5 s je Test) ergab am 2026-12-15 in zwei Läufen gleichmäßig 3,9 ms je `fdatasync` ohne Ausreißer. Das ist langsamer als die testbox-NVMe ohne Stau (0,2 ms), aber ohne deren Staus von 150 bis 250 ms. Der Auftraggeber hat diesen Wert als annehmbar bestätigt.

Folgen:

- Die Hardwareprofile S und M bleiben, wie sie sind: Sie begrenzen PostgreSQL und Lasttreiber per Container. Budgets, Schwellen, Wertungsregel und Lastform ändern sich nicht. Reihen von manuelcachyPC sind mit Reihen der testbox nicht vergleichbar; jedes Protokoll nennt den Messrechner.
- Statt der testbox-Sperre (E-G3-10) gilt auf manuelcachyPC: Ein Lauf startet nur, wenn kein fremder Container läuft und der CPU-Druck des Hosts (`some avg10`) unter 5 % liegt. Er ist ungültig, wenn während der Messung ein fremder Container läuft oder `some avg10` außerhalb der Projekt-Container 10 % übersteigt. `perf/scripts/messplatte.sh` gilt nur für die testbox.
- Vor dem Probelauf läuft ein Kontrolllauf wie Aufgabe 62 (`perf/diagnose/2026-12-15-kontrolllauf-manuelcachypc/skripte/kontrolllauf.sh`).
- Kalte Läufe (`perf/scripts/measure.sh`) brauchen passwortloses `sudo` für `drop_caches`. Das ist auf manuelcachyPC noch nicht eingerichtet und braucht die Freigabe des Auftraggebers vor der Messreihe (Aufgabe 50).

Entschieden vom Auftraggeber am 2026-12-15 (Zusage im Chat, eingetragen durch Claude).
