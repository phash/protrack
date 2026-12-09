# ADR 0004: Netzlimit je Projekt für die synchrone Rechnung

- Status: angenommen
- Datum: 2026-12-08
- Aufgabe: S0-8
- Geprüft von: MR (Auftraggeber), angenommen am 2026-12-09 im Chat, eingetragen durch Claude in seinem Auftrag

## Kontext

Konzept 6.2 verlangt ein hartes Netzlimit je Projekt, in Stufe 0 gemessen. Eine direkte Planungsänderung rechnet synchron: Projektsperre nehmen, Netz lesen, Zyklus prüfen, rechnen, geänderte Planzeilen schreiben. Überschreitet ein Projekt das Limit, wechselt das ganze Projekt in den asynchronen Modus.

Definition (Plan, Kopf, Abschnitt „Rechenkern"): Das Netzlimit ist die größte Aufgabenzahl N, bei der `computePlan` für ein Netz aus N Aufgaben und 1,5 × N Abhängigkeiten auf Profil S im 95. Perzentil das Budget der Operation `planning.recalculate` aus `perf/budgets.json` hält. Gemessen wird für N aus 1 000, 2 000, 5 000, 10 000, 20 000, 50 000, mit Bürozeiten in `Europe/Berlin` (Montag bis Freitag 8 bis 12 und 13 bis 17 Uhr) und 10 Feiertagen je Jahr (feste Liste im Generator für 2027 bis 2226), damit die Rechnung die Kosten von 1.0 trägt. Die Netze erzeugt `PlanNetworkGenerator` mit `seed = 1`, nur Abhängigkeiten der Art FS.

Budget: `planning.recalculate` hält im 95. Perzentil 1 000 ms und im 99. Perzentil 2 000 ms (ADR 0002, angenommen am 2026-12-08, `decidedAt` 2026-12-08). Es gilt für S und M gleich.

Messung je Größe, Profil (S: `-XX:ActiveProcessorCount=1 -Xmx1536m`, M: `-XX:ActiveProcessorCount=2 -Xmx3g`, ohne PostgreSQL) und Zustand (`cold`: neue JVM, 30 gemessene Aufrufe ab dem ersten; `warm`: 120 Sekunden Vorlauf, dann 30 gemessene Aufrufe) mit je 3 Läufen, zusammen 72 Läufe.

## Entscheidung

Netzlimit: 5000 Aufgaben

Ein Projekt mit mehr Aufgaben im Netz wechselt als Ganzes in den asynchronen Modus (Konzept 6.2).

Das Budget wird in diesem ADR nicht geändert.

## Belege

Ausgabe von `./gradlew :perf:evaluateNetLimit` am 2026-12-08, unverändert (Werte in ms, je Zeile das schlechteste p95 und p99 der drei Läufe):

| N | Profil | Zustand | p95 max | p99 max | Budget p95 | hält |
|---|---|---|---|---|---|---|
| 1000 | S | cold | 43.563947 | 164.409837 | 1000.0 | ja |
| 1000 | S | warm | 22.804118 | 23.137685 | 1000.0 | ja |
| 1000 | M | cold | 58.631814 | 148.59127 | 1000.0 | ja |
| 1000 | M | warm | 24.139936 | 24.706499 | 1000.0 | ja |
| 2000 | S | cold | 143.922864 | 310.010153 | 1000.0 | ja |
| 2000 | S | warm | 70.569343 | 70.803709 | 1000.0 | ja |
| 2000 | M | cold | 105.370019 | 272.844103 | 1000.0 | ja |
| 2000 | M | warm | 71.797031 | 72.979657 | 1000.0 | ja |
| 5000 | S | cold | 406.05466 | 611.634527 | 1000.0 | ja |
| 5000 | S | warm | 358.58556 | 358.86694 | 1000.0 | ja |
| 5000 | M | cold | 398.987278 | 666.194425 | 1000.0 | ja |
| 5000 | M | warm | 425.174757 | 443.330589 | 1000.0 | ja |
| 10000 | S | cold | 1532.393552 | 1723.976843 | 1000.0 | nein |
| 10000 | S | warm | 1532.874067 | 1545.562084 | 1000.0 | nein |
| 10000 | M | cold | 1412.928632 | 1756.416333 | 1000.0 | nein |
| 10000 | M | warm | 1761.582048 | 1771.016657 | 1000.0 | nein |
| 20000 | S | cold | 6233.221737 | 6599.724454 | 1000.0 | nein |
| 20000 | S | warm | 5480.44968 | 5492.261923 | 1000.0 | nein |
| 20000 | M | cold | 6355.173191 | 6367.477285 | 1000.0 | nein |
| 20000 | M | warm | 5587.324384 | 5640.163659 | 1000.0 | nein |
| 50000 | S | cold | 35589.973304 | 36620.534364 | 1000.0 | nein |
| 50000 | S | warm | 41509.267348 | 43450.831693 | 1000.0 | nein |
| 50000 | M | cold | 45062.35915 | 45437.250689 | 1000.0 | nein |
| 50000 | M | warm | 40517.576032 | 41734.785796 | 1000.0 | nein |

Netzlimit: 5000 Aufgaben

- Rohergebnisse: `perf/results/netzlimit-*/2026-12-08/rechenkern-<S|M>-<cold|warm>-<1..3>.json`, 72 Dateien, eingecheckt mit Commit `96f80c7`; gemessen an Commit `573ee85` (Feld `gitCommit`). Kein Lauf hat Fehler.
- Rechnername: `testbox`. JVM: OpenJDK 64-Bit Server VM 25.0.5.1+2-LTS (`javaVersion` 25.0.5.1, aus `environment` der Messdateien).
- Jede Datei trägt den Hash der angenommenen `perf/budgets.json` (`budgetsSha256` `fd5555048ea329038d49ef7c1846ecdeb992482d708e5fc593297506c9bfc81e`); gemessen am 2026-12-08 von 15:32 bis 20:55 UTC, also nicht vor `decidedAt`.
- Zur Einordnung, Profil M: Es entscheidet nicht über das Limit, liegt aber bei jeder Größe in derselben Stufe wie S (5 000 hält mit höchstens 425 ms, 10 000 reißt mit mindestens 1 413 ms). Der Rechenkern rechnet in einem Thread; eine zweite CPU bringt ihm nichts.
- Zur Einordnung, kalte Läufe: Bei 1 000 bis 5 000 Aufgaben liegt das p95 kalt bis zum Doppelten über warm (JIT-Übersetzung in den ersten Aufrufen), bei 5 000 auf S 406 ms kalt gegen 359 ms warm. Ab 10 000 Aufgaben überwiegt die Rechnung selbst; kalt und warm liegen nah beieinander.
- Wachstum: Je Verdopplung von 5 000 auf 10 000 und von 10 000 auf 20 000 Aufgaben steigt das schlechteste p95 auf S etwa um das 3,6- bis 4,3-Fache. Die Rechenzeit wächst damit ungefähr quadratisch mit N. Das wahre Limit liegt zwischen 5 000 und 10 000; die Messung löst nur die Stufen aus `NetLimitEvaluator.SIZES` auf.
- Belegung von `testbox`: Vor dem Start (2026-12-08 15:32 UTC) waren alle Slots von `tb-run` frei, nur die Messung lief (`tb-status` am Anfang des Protokolls `perf/results/2026-12-08/logs/rechenkern-netlimit.txt` auf `testbox`, nicht eingecheckt). Während der Messung liefen trotzdem fremde Aufträge anderer Projekte in weiteren Slots: ein CI-Lauf (`tb-ci`, act) von 16:43 bis 17:27 UTC, das betrifft die S-warm-Läufe 1 mit 20 000 und 50 000 Aufgaben und die S-warm-Läufe 2 mit 1 000 bis 50 000 Aufgaben; ab 19:25 UTC ein `claude -p`-Auftrag, ab 19:40 UTC weitere CI-Läufe und ab 20:45 UTC ein Testlauf, das betrifft die M-warm-Läufe 1 mit 20 000 und 50 000 Aufgaben und alle M-warm-Läufe 2 und 3. Kurze `tb-run`-Läufe ohne Spur in `tb-ci` lassen sich nachträglich nicht ausschließen. Die betroffenen S-Läufe ändern das Ergebnis nicht: S-warm bei 5 000 liegt mit höchstens 359 ms unter den unbelasteten kalten Läufen derselben Größe, bei 10 000 reißen auch die unbelasteten Läufe S-cold und S-warm-3 das Budget.

## Folgen

- Ausgang von G2: günstig. Das Limit von 5 000 Aufgaben erreicht das heiße Projekt des Lastprofils (`DatasetProfile.ARCH_1M.hotProjectNetworkTasks` = 5 000). Der asynchrone Projektmodus ist ein Randfall (Roadmap, Abschnitt 5). Der Abstand ist klein: Das Limit liegt genau auf der Größe des heißen Projekts, und die nächste gemessene Größe (10 000) reißt das Budget um rund die Hälfte. Wächst ein Projekt über das heiße Projekt hinaus, ist es asynchron.
- Stufe 2 wiederholt die Messung mit Abhängigkeitsarten (SS, FF, SF) und Einschränkungen.

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-08). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.
