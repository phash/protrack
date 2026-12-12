# Probelauf nach der Nacharbeit (Aufgabe 48, Tor 3), 2026-12-12

Stand: `main` `f780cde` (Aufgaben 45 bis 47 und Aufwärmen je Verbindung nach E-G3-9). Der Lauf ist nicht gewertet; er entscheidet nur, ob Aufgabe 50 (neue Messreihe) beginnen darf.

## Ablauf

- `testbox`, ein Auftrag über `tb-run` (`protrack:probelauf-48`), Skript `skripte/probelauf.sh`.
- Schritt 1: V0017 auf `protrack-perf-baseline` und `protrack-perf-runtime-b` angewandt (`migrate-*.txt`), danach je `ANALYZE` und Datensatzprotokoll (`dataset-migrate-*.txt`, nach den Läufen `dataset-*-after.txt`).
- Schritt 2: je drei warme Läufe S baseline und S runtime-b, ein warmer Lauf M baseline, je 420 s Messfenster, `connectionWarmupRounds` 10. `diagnose.sh` ohne `--instrumented`, kein `pg_stat_statements`, kein `auto_explain`; nur der passive Mitschnitt von `cpu.stat` (`*-cpu.tsv`), `/proc/pressure/cpu` (`*-pressure.tsv`), `/proc/pressure/io` (`host-io.tsv`) und `tb-status` (`*-tb-status.txt`). Ergebnisdateien unter `results/2026-12-12/`, keine Datei unter `perf/results`.
- Vor jedem Lauf wartet das Skript, bis höchstens ein Slot belegt ist (der eigene) und `some avg10` unter 10 % liegt. Diese Prüfung gilt nur für den Start; Aufträge, die während eines Laufs über `tb-run` einen Slot bekommen, hält sie nicht auf.

## Ergebnis Profil S (Maximum über die drei Läufe, ms)

| Operation | Budget p95 / p99 | 80 % p95 / p99 | gemessen p95 / p99 | Tor 3 |
|---|---|---|---|---|
| `workitem.get` | 50 / 150 | 40 / 120 | 91,7 / 102,6 | nein (p95) |
| `workitem.list` | 150 / 400 | 120 / 320 | 270,9 / 384,7 | nein |
| `workitem.count` | 200 / 500 | 160 / 400 | 2 891 / 4 288 | nein |
| `workitem.create` | 100 / 300 | 80 / 240 | 199,3 / 302,0 | nein |
| `workitem.update_title` | 75 / 200 | 60 / 160 | 244,8 / 486,3 | nein |
| `board.load` | 300 / 800 | 240 / 640 | 3 704 / 5 489 | nein |
| `agile.rerank` | 75 / 200 | 60 / 160 | 283,7 / 406,4 | nein |
| `gantt.load` | 500 / 1 200 | 400 / 960 | 2 109 / 2 624 | nein |
| `db.lock_wait` | 50 / 250 | 40 / 200 | 1 816 / 1 816 | nein |
| `workflow.transition` | 100 / 300 | 80 / 240 | 249,0 / 391,7 | nein |
| `workflow.start` | 100 / 300 | 80 / 240 | 221,3 / 402,9 | nein |
| `workflow.migrate_batch` | 5 000 / 10 000 | 4 000 / 8 000 | 17 889 / 30 064 | nein |

`planning.recalculate` ist wie bisher nicht gemessen. Die Gauges liegen weit unter ihren Grenzen.

Der beste Lauf (baseline 3) liegt ebenfalls deutlich darüber: `board.load` p95 1 003 ms, `count` p95 717 ms, `gantt.load` p95 649 ms.

Profil M (ein Lauf): `board.load` p95 6 710 ms, `create` p95 8 793 ms, `count` p95 2 787 ms. Fünf Fehler bei `board.load`: `HikariPool-1 - Connection is not available, request timed out after 30000ms (total=105, active=105, idle=0, …)`.

## Bedingungen von Tor 3

| Bedingung | Ergebnis |
|---|---|
| alle p95 und p99 auf S ≤ 80 % des Budgets | nein, nur `get` p99 hält; alle anderen Zeilen reißen, die meisten auch das volle Budget |
| 0 Fehler | S ja; M nein (5 Zeitüberschreitungen des Pools bei `board.load`) |
| Durchsatz je Lauf ±20 % um den Median | ja: baseline 23,2 / 22,6 / 25,0 Operationen/s (0 / −2,6 / +7,8 %), runtime-b 24,9 / 24,3 / 24,2 (+2,5 / 0 / −0,4 %); Stichproben je 300-s-Messfenster (`durationSec` 420 enthält 120 s Vorlauf) |
| Drosselung PostgreSQL ≤ 10 % der Perioden | nein: baseline 80 / 82 / 48 %, runtime-b 50 / 67 / 69 %, M 57 %; PostgreSQL nutzt im Mittel 0,58 bis 0,87 von 1 CPU (M 1,64 von 2) |
| keine Fremdlast | nein: `some avg10` des Hosts im Mittel 22 bis 56 % je Lauf (Spitzen bis 99 %); in jedem Lauf lief zeitweise ein fremder Slot (`lumen:*`, `onkohub:ci`, `auffi:ci`) |

Tor 3 ist nicht bestanden.

## Vergleich mit den gewerteten Reihen vor der Nacharbeit

| | `board.load` p95 S | `workitem.count` p95 S | `transition` p99 S |
|---|---|---|---|
| 2026-12-07 baseline (`fc0b663`) | 15 302 – 73 591 | 19 081 – 73 302 | – |
| 2026-12-08 runtime-b (`0cb4351`) | 3 611 – 65 708 | – | 94 – 298 |
| Probelauf baseline | 1 003 – 3 704 | 717 – 2 891 | – |
| Probelauf runtime-b | 1 789 – 3 094 | – | 104 – 392 |

Die Lesewege sind um eine bis zwei Größenordnungen schneller geworden, die Budgets verfehlen sie aber weiter um etwa das Zehnfache.

## Deutung

- **PostgreSQL ist an seiner CPU-Grenze.** In 48 bis 82 % der 100-ms-Perioden ist das Kontingent von 1 CPU erschöpft. Leichte Operationen, die allein 0,1 ms brauchen (Tor 2), zeigen unter Last p95 um 90 ms: Das ist die Wartezeit bis zur nächsten Periode, nicht ihre eigene Arbeit.
- **Die Einzelkosten aus Tor 2 erklären die Last nur zum Teil.** Raten im 300-s-Messfenster: `board.load` 2,25–2,49/s, `count` 1,03–1,12/s, `gantt.load` 1,17–1,28/s. `board.load` läuft im generischen Plan als einziger Leseweg mit einem Parallel-Worker (`Gather Merge`, `Workers Launched: 1`, `perf/diagnose/2026-12-11-tor2/tor2-explain-S-baseline.txt`) und verbraucht so etwa 2 × 70 ms CPU je Aufruf. Zusammen mit `count` (42–100 ms) und `gantt.load` (rund 20 ms) ergeben sich grob 0,4 bis 0,5 CPU (abgeleitet); das passt zum ungestörtesten Lauf (baseline 3, 0,47 CPU im Messfenster), nicht aber zu den Läufen mit hohem Host-Druck (bis 0,86 CPU). Ob dort Custom-Pläne, Pufferverdrängung (512 MB `shared_buffers`, rund 950 MB Datenbank) oder Mehrkosten durch Gleichzeitigkeit den Rest tragen, lässt sich ohne `pg_stat_statements` nicht sagen. Nachtrag 2026-12-12: Die erste Fassung dieses Absatzes und der Durchsatzzeile teilte durch 420 statt 300 s.
- **Die Fremdlast verfälscht die Werte stark.** Die Latenzen folgen dem CPU-Druck des Hosts: baseline 1 und 2 (Druck 53 und 56 %) `board.load` p95 3,3 und 3,7 s, baseline 3 (22 %) 1,0 s; runtime-b 1 bis 3 (24 / 38 / 45 %) 1,8 / 2,9 / 3,1 s. Auch der beste Lauf reißt die Budgets aber noch um den Faktor drei bis vier.
- **Profil M** erschöpft den Pool (105 Verbindungen belegt): Die Operationen werden langsamer, als Verbindungen frei werden. Das ist eine Folge, keine eigene Ursache.

## Folgen

- Nach E-G3-3 folgt jetzt der Umbau E-1a oder E-1b für `board.load`. Weil nicht nur `migrate_batch` oder leichte Operationen reißen, ist E-G3-7 nicht einschlägig.
- Vor einer Entscheidung über den Umbau fehlt ein Beleg, welche Abfragen unter Last die CPU verbrauchen. Ein Diagnoselauf wie in Aufgabe 44 (mit `pg_stat_statements`, `--instrumented`) würde das klären.
- Ein gültiger Lauf braucht eine echte Sperre von `testbox` für die ganze Dauer. Die Prüfung beim Start reicht nicht, weil `tb-run` während des Laufs weitere Slots vergibt. Das gilt auch für die formale Reihe in Aufgabe 50.
- Die Volumes tragen jetzt zusätzlich die Schreibspuren von sieben Lastläufen (`dataset-*-after.txt`).
