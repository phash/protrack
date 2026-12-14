# Nachweisbericht Stufe 0

## G1

Ergebnis G1: Variante B

Bedingung (1): verletzt

Auswertung: `S workflow.transition p95 682.665542 ms, budget 100.0 ms; M workflow.transition p95 1699.987105 ms, budget 100.0 ms`

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | workflow.transition | p95 | 100.0 | 682.665542 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| M | workflow.transition | p95 | 100.0 | 1699.987105 | verletzt | runtime-a-M-warm-1.json, runtime-a-M-warm-2.json, runtime-a-M-warm-3.json |

Bedingung (2): verletzt

Auswertung: `engine.tables.bytes warm run 3 / warm run 1 on S = 1.0202 (at most 1.1); engine.tables.rows 6080166.0 (budget 3500000.0) VIOLATED; engine.tables.bytes 3.980771328E9 (budget 2.147483648E9) VIOLATED; engine.tables.dead_tuple_ratio 0.046735158238798 (budget 0.2) HELD`

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | engine.tables.rows | gauge | 3500000.0 | 6080166.0 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| S | engine.tables.bytes | gauge | 2.147483648E9 | 3.980771328E9 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| S | engine.tables.dead_tuple_ratio | gauge | 0.2 | 0.046735158238798 | gehalten | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |

Bedingung (3): gehalten, A = 3, B = 3

## G2

Ergebnis G2: günstig
Netzlimit: 5000 Aufgaben

Heißes Projekt: 5000 Aufgaben; Budget `planning.recalculate` p95 auf S: 1000.0 ms.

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

## G3

Ergebnis G3: verletzt

Stand 2026-12-14: Nach der Nacharbeit (Pläne `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md` und `2026-12-12-g3-umbau-e1a.md`) ist die Nachmessung auf einen größeren Messrechner zurückgestellt (Entscheidung E-G3-16); die Roadmap geht bis dahin ohne Performance-Gates weiter. Die Zeile oben bleibt das Ergebnis der Messreihe vom 2026-12-07 und 2026-12-08.

Entscheidend ist Profil S; die Zeilen für M zählen nicht für das Ergebnis.

Suite `baseline`

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | workitem.get | p95 | 50.0 | 303.121411 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.get | p99 | 150.0 | 497.895545 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.list | p95 | 150.0 | 586.392673 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.list | p99 | 400.0 | 786.80467 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.count | p95 | 200.0 | 73302.448268 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.count | p99 | 500.0 | 78486.965742 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.create | p95 | 100.0 | 597.449187 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.create | p99 | 300.0 | 800.74879 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.update_title | p95 | 75.0 | 195.712955 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | workitem.update_title | p99 | 200.0 | 510.767751 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | board.load | p95 | 300.0 | 73591.255216 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | board.load | p99 | 800.0 | 80702.854899 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | agile.rerank | p95 | 75.0 | 194.293458 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | agile.rerank | p99 | 200.0 | 684.007832 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | gantt.load | p95 | 500.0 | 30325.274043 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | gantt.load | p99 | 1200.0 | 32311.561571 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | db.lock_wait | p95 | 50.0 | 190.435757 | verletzt | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | db.lock_wait | p99 | 250.0 | 190.435757 | gehalten | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| S | db.total.bytes | gauge | 2.147483648E10 | 8.93597375E8 | gehalten | baseline-S-warm-1.json, baseline-S-warm-2.json, baseline-S-warm-3.json |
| M | workitem.get | p95 | 50.0 | 681.145507 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.get | p99 | 150.0 | 1074.075535 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.list | p95 | 150.0 | 1048.974654 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.list | p99 | 400.0 | 1289.0356 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.count | p95 | 200.0 | 137809.069416 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.count | p99 | 500.0 | 158418.962373 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.create | p95 | 100.0 | 1372.939472 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.create | p99 | 300.0 | 1609.957218 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.update_title | p95 | 75.0 | 392.810668 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | workitem.update_title | p99 | 200.0 | 683.256179 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | board.load | p95 | 300.0 | 141378.80092 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | board.load | p99 | 800.0 | 160347.313244 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | agile.rerank | p95 | 75.0 | 395.746786 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | agile.rerank | p99 | 200.0 | 602.657732 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | gantt.load | p95 | 500.0 | 60805.570775 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | gantt.load | p99 | 1200.0 | 69225.509493 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | db.lock_wait | p95 | 50.0 | 887.714169 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | db.lock_wait | p99 | 250.0 | 902.899609 | verletzt | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |
| M | db.total.bytes | gauge | 2.147483648E10 | 8.95342271E8 | gehalten | baseline-M-warm-1.json, baseline-M-warm-2.json, baseline-M-warm-3.json |

Suite `runtime-b` (gewählte Variante)

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | db.lock_wait | p95 | 50.0 | 208.501339 | verletzt | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | db.lock_wait | p99 | 250.0 | 208.501339 | gehalten | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.transition | p95 | 100.0 | 203.058875 | verletzt | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.transition | p99 | 300.0 | 298.135586 | gehalten | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.start | p95 | 100.0 | 194.141355 | verletzt | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.start | p99 | 300.0 | 292.605541 | gehalten | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.migrate_batch | p95 | 5000.0 | 76188.038976 | verletzt | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | workflow.migrate_batch | p99 | 10000.0 | 76188.038976 | verletzt | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| S | db.total.bytes | gauge | 2.147483648E10 | 8.96046783E8 | gehalten | runtime-b-S-warm-1.json, runtime-b-S-warm-2.json, runtime-b-S-warm-3.json |
| M | db.lock_wait | p95 | 50.0 | 804.552507 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | db.lock_wait | p99 | 250.0 | 1000.885533 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.transition | p95 | 100.0 | 483.812349 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.transition | p99 | 300.0 | 622.026409 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.start | p95 | 100.0 | 503.70362 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.start | p99 | 300.0 | 705.695193 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.migrate_batch | p95 | 5000.0 | 88289.93629 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | workflow.migrate_batch | p99 | 10000.0 | 88289.93629 | verletzt | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |
| M | db.total.bytes | gauge | 2.147483648E10 | 9.00535999E8 | gehalten | runtime-b-M-warm-1.json, runtime-b-M-warm-2.json, runtime-b-M-warm-3.json |

Suite `rechenkern`, nur Netze mit 5000 Aufgaben

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | planning.recalculate | p95 | 1000.0 | 358.58556 | gehalten | rechenkern-S-warm-1.json, rechenkern-S-warm-2.json, rechenkern-S-warm-3.json |
| S | planning.recalculate | p99 | 2000.0 | 358.86694 | gehalten | rechenkern-S-warm-1.json, rechenkern-S-warm-2.json, rechenkern-S-warm-3.json |
| M | planning.recalculate | p95 | 1000.0 | 425.174757 | gehalten | rechenkern-M-warm-1.json, rechenkern-M-warm-2.json, rechenkern-M-warm-3.json |
| M | planning.recalculate | p99 | 2000.0 | 443.330589 | gehalten | rechenkern-M-warm-1.json, rechenkern-M-warm-2.json, rechenkern-M-warm-3.json |

`outbox.backlog.max`: ab Stufe 1 gemessen.

G3 ist verletzt. Der Auftraggeber entscheidet vor Stufe 1 zwischen Nacharbeit an Schema und Leseviews und geänderten Hardware-Richtwerten (Roadmap, Abschnitt 5).

## Grenzen der Messung

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: siehe ADR 0002, Abschnitt „Folgen". Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.
