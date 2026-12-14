# Probelauf nach dem Umbau E-1a (Aufgabe 48 Wdh., Tor 3), 2026-12-14

Plan: `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`, Aufgabe 48, wiederholt nach `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md` (Aufgaben 59 bis 62). Freigegeben durch E-G3-13 nach dem Kontrolllauf (Aufgabe 62). Stand: `main` bei `2c1e3c6`. Der Lauf wird nicht gewertet. Er entscheidet nur, ob Aufgabe 50 beginnen darf. Es gab keine Änderung an Code, Budgets, Tests, Profilen oder am Plan.

**Ergebnis: Tor 3 ist nicht bestanden.** Auf S liegen vier Zeilen über 80 % des Budgets: `db.lock_wait` (p95 und p99), `workflow.migrate_batch` (p95 und p99), `workitem.update_title` (p99) und `agile.rerank` (p99). Alle anderen Bedingungen gelten: 0 Fehler, Durchsatz eng beieinander, Drosselung höchstens 4,4 %, keine Fremdlast. Jede Überschreitung fällt in einen Lauf, in dem die NVMe der testbox gestaut hat oder schwächer verzögert war. Die beiden Läufe ohne jede Verzögerung (S baseline 1 und 3) halten alle Zeilen mit großem Abstand. Die Vorlage steht am Ende.

## Skripte

Unter `skripte/`:

- `probelauf-e1a.sh`: Ablauf, auf testbox in `tb-run 'protrack:probelauf-e1a (cachytop)'`, Ausgabe `probelauf-e1a-lauf.log`. Wie `perf/diagnose/2026-12-12-probelauf/skripte/probelauf.sh`, mit zwei Unterschieden. Erstens sperrt das Skript die testbox nach E-G3-10 (`perf/scripts/testbox-lock.sh`) über alle Lastläufe. Nach jedem Lauf prüft es `testbox_still_locked` und sucht in den `tb-status`-Proben des Laufs nach fremden Slots. Ein Lauf mit fremdem Slot oder mit Abbruch gilt als ungültig und wird bis zu zweimal wiederholt, mit eigenem Label (`…-wdh<n>`) und eigenem Ergebnisordner. Zweitens stoppt es bei weniger als 8 GB freiem Platz.
- `lauf.sh`: ein warmer Lauf (`:perf:measure`) als Kommando von `perf/scripts/diagnose.sh` ohne `--instrumented`. Daneben schreibt es jede Sekunde leichte Host-Zähler mit (`<label>-io.tsv.gz`): `/proc/pressure/{cpu,io,memory}`, die erste Zeile von `/proc/stat`, `/sys/block/nvme0n1/stat` und `/sys/block/dm-0/stat`, `Dirty`/`Writeback` sowie `io.pressure`/`io.stat` der PostgreSQL-Cgroup. Es setzt keine PostgreSQL-Diagnose-Einstellung, es gibt weder `pg_stat_statements` noch `auto_explain` noch ein Sperrprotokoll.
- `Migrate.java`, `classpath.init.gradle`: unverändert aus `2026-12-12-probelauf/skripte/`. `dataset-protocol.sql`: unverändert aus `2026-12-14-kontrolllauf/skripte/`.
- `auswertung.py` (neu): Tor 3 je Lauf und als Maximum über die drei Läufe je Art, wie `BudgetCheck` (warm, Maximum, `errors > 0` verletzt). Budgets aus `perf/budgets.json` (ADR 0002). Durchsatz = alle Stichproben / 300 s wie am 2026-12-12. Drosselung, CPU- und IO-Druck im Messfenster `[startedAt + 120 s, startedAt + durationSec]`. Stausekunden wie in Aufgabe 62 (mittlere Flush-Zeit der NVMe je Sekunde über 50 ms, zusätzlich über 10 ms). Ausgabe `auswertung.txt`. Vor einem erneuten Aufruf die `*-io.tsv.gz` entpacken.

Die Skripte lagen neben dem Spiegel (`MeasureGuard`). Kein Dateiname im Ausgabeordner beginnt mit dem Label eines späteren `diagnose.sh`-Aufrufs, denn `<label>-io.tsv` entsteht erst im Kommando. Kein Lauf brauchte deshalb einen zweiten Versuch.

## Ablauf und Sperre

| Zeit (UTC) | Schritt |
|---|---|
| 08:03:19 | Slot ohne Wartezeit in der Queue |
| 08:03:57–08:04:23 | Schritt 1 ohne Sperre: Flyway auf `protrack-perf-baseline` und `-runtime-b` (`Schema "public" is up to date`, Stand V0020, keine Migration offen), je `ANALYZE`, Datensatzprotokoll (`migrate-*.txt`, `dataset-migrate-*.txt`) |
| 08:04:23 | Sperre angefordert. Belegt waren `protrack:ci` und `lumen-light:ci` (tb-ci). Die Platzhalter für die Extra-Slots warteten, bis tb-run sie zuließ. |
| 08:28:02 | Sperre gesetzt (23,7 min Wartezeit), 3 Platzhalter, `some avg10` 0,03 % |
| 08:28:03–09:22:41 | sieben warme Läufe (S baseline 1–3, S runtime-b 1–3, M baseline 1), alle im ersten Versuch gültig |
| 09:22:41 | Sperre gelöst (gehalten 54,7 min). Platzhalter beendet, Queue leer. |
| 09:22:41–09:22:59 | Datensatzprotokoll nach den Läufen ohne Sperre (`dataset-*-after.txt`) |

**Fremdlast.** In allen 57 `tb-status`-Proben der sieben Läufe (8 bzw. 9 je Lauf) stehen nur der eigene Slot und die drei Platzhalter. `testbox_still_locked` war nach jedem Lauf wahr. Auf dem Host liefen wie in den Aufgaben 58 bis 62 die sechs ruhenden Container `fanhub-*` außerhalb von tb-run. Der CPU-Druck des Hosts blieb im Messfenster bei höchstens 3,6 % auf S und 7,1 % auf M.

Datensatz: Die Abweichung von `status_key` sowie die Projektspalten bleiben auf beiden Volumes 0. Die Läufe haben Tickets angelegt und Titel geändert (baseline +3 758 Tickets, runtime-b +1 632, siehe `dataset-*-after.txt`).

## Ergebnis je Lauf

p95 / p99 in ms. **Fett** = über 80 % des Budgets.

| Operation (Budget p95 / p99, 80 %) | S baseline 1 | S baseline 2 | S baseline 3 | S runtime-b 1 | S runtime-b 2 | S runtime-b 3 |
|---|---|---|---|---|---|---|
| `workitem.get` (50 / 150; 40 / 120) | 3,1 / 5,0 | 3,1 / 6,2 | 2,8 / 5,1 | 4,0 / 7,8 | 4,6 / 6,7 | 5,0 / 9,0 |
| `workitem.list` (150 / 400; 120 / 320) | 12,2 / 45,9 | 11,4 / 14,9 | 11,5 / 14,9 | 16,1 / 89,7 | 18,0 / 83,4 | 14,7 / 24,4 |
| `workitem.count` (200 / 500; 160 / 400) | 90,6 / 137,6 | 92,6 / 204,3 | 84,6 / 120,5 | – | – | – |
| `workitem.create` (100 / 300; 80 / 240) | 12,3 / 54,7 | 18,2 / 67,3 | 12,1 / 19,8 | – | – | – |
| `workitem.update_title` (75 / 200; 60 / 160) | 2,7 / 4,7 | 5,4 / 40,2 | 2,7 / 4,2 | 15,5 / 96,6 | 38,2 / **186,4** | 3,7 / 14,0 |
| `board.load` (300 / 800; 240 / 640) | 60,8 / 87,5 | 24,0 / 87,8 | 26,9 / 101,9 | 92,1 / 105,2 | 93,0 / 106,7 | 36,6 / 103,8 |
| `agile.rerank` (75 / 200; 60 / 160) | 2,8 / 5,3 | 8,2 / 46,2 | 2,7 / 4,4 | 23,3 / 89,0 | 51,5 / **178,9** | 3,8 / 9,9 |
| `gantt.load` (500 / 1 200; 400 / 960) | 182,7 / 296,2 | 149,4 / 381,1 | 148,9 / 206,0 | – | – | – |
| `workflow.transition` (100 / 300; 80 / 240) | – | – | – | 20,7 / 91,4 | 68,3 / 193,5 | 10,9 / 28,8 |
| `workflow.start` (100 / 300; 80 / 240) | – | – | – | 18,4 / 69,3 | 73,4 / 209,9 | 10,3 / 72,0 |
| `workflow.migrate_batch` (5 000 / 10 000; 4 000 / 8 000) | – | – | – | 1 085 / 7 484 | **4 250 / 8 176** | 1 026 / 3 406 |
| `db.lock_wait` (50 / 250; 40 / 200) | 13,6 / 13,6 | **47,3** / 50,0 | 15,3 / 15,3 | **78,9** / 82,8 | **79,3 / 204,9** | **169,9** / 174,9 |
| Stichproben `db.lock_wait` | 16 | 28 | 16 | 21 | 40 | 21 |
| Fehler | 0 | 0 | 0 | 0 | 0 | 0 |
| Durchsatz (Op/s, 300 s) | 25,05 | 25,09 | 25,05 | 25,21 | 25,27 | 25,21 |
| Drosselung PG (`nr_throttled/nr_periods`) | 4,4 % | 3,4 % | 3,6 % | 2,2 % | 3,2 % | 1,8 % |
| CPU-Druck Host `some avg10` Mittel / max | 1,3 / 3,1 % | 1,1 / 2,6 % | 1,1 / 2,2 % | 1,3 / 3,6 % | 1,8 / 3,3 % | 1,1 / 2,5 % |
| fremder Slot | nein | nein | nein | nein | nein | nein |
| Stau (Flush > 50 ms je s) | nein | nein | nein | nein | **ja, im Fenster** (6 s) | **ja, im Vorlauf** (2 s) |
| schwächere Verzögerung (Flush > 10 ms je s) | nein | 29 s, +103 bis +131 s (über den Fensterbeginn) | nein | 10 s, +390 bis +400 s (im Fenster) | 17 s im Fenster | 8 s im Vorlauf, 2 s im Fenster |
| Flush je s: max im Fenster / im ganzen Lauf | 0,5 / 0,6 ms | 23,3 / 28,6 ms | 0,6 / 1,0 ms | 36,4 / 36,4 ms | 107,6 / 107,6 ms | 12,0 / 72,0 ms |
| IO-Druck Host `some avg10` max im Fenster | 0,0 % | 2,0 % | 0,0 % | 15,2 % | 18,6 % | 4,5 % |

Die Gauges liegen weit unter ihren Grenzen (`db.total.bytes` höchstens 1,22 GB gegen 20 GiB, `engine.tables.rows` 6). `outbox.backlog.max` und `planning.recalculate` werden wie bisher nicht gemessen.

**Profil M** (ein Lauf, nicht Teil der Tor-3-Bedingungen, die S verlangen): 0 Fehler (2026-12-12: 5 Pool-Zeitüberschreitungen), 100,6 Op/s, Drosselung 4,0 %, kein Stau (Flush je Sekunde höchstens 2,4 ms). Alle Zeilen unter 80 % außer `db.lock_wait` p95 52,4 ms (105 % des Budgets, 169 Stichproben, p99 88,1 ms). `board.load` 30,9 / 75,4 ms, `count` 72,3 / 156,3 ms, `create` 17,2 / 59,5 ms.

## Tor 3

Maximum über die drei warmen Läufe je Art auf S (beide Suiten zusammen, wie `BudgetCheck`):

| Operation | Budget p95 / p99 | 80 % | gemessen p95 / p99 | Anteil am Budget | Tor 3 |
|---|---|---|---|---|---|
| `workitem.get` | 50 / 150 | 40 / 120 | 5,0 / 9,0 | 10 / 6 % | ja |
| `workitem.list` | 150 / 400 | 120 / 320 | 18,0 / 89,7 | 12 / 22 % | ja |
| `workitem.count` | 200 / 500 | 160 / 400 | 92,6 / 204,3 | 46 / 41 % | ja |
| `workitem.create` | 100 / 300 | 80 / 240 | 18,2 / 67,3 | 18 / 22 % | ja |
| `workitem.update_title` | 75 / 200 | 60 / 160 | 38,2 / **186,4** | 51 / 93 % | **nein** (p99, runtime-b 2) |
| `board.load` | 300 / 800 | 240 / 640 | 93,0 / 106,7 | 31 / 13 % | ja |
| `agile.rerank` | 75 / 200 | 60 / 160 | 51,5 / **178,9** | 69 / 89 % | **nein** (p99, runtime-b 2) |
| `gantt.load` | 500 / 1 200 | 400 / 960 | 182,7 / 381,1 | 37 / 32 % | ja |
| `db.lock_wait` | 50 / 250 | 40 / 200 | **169,9 / 204,9** | 340 / 82 % | **nein** (p95 in vier Läufen, p99 in runtime-b 2) |
| `workflow.transition` | 100 / 300 | 80 / 240 | 68,3 / 193,5 | 68 / 64 % | ja |
| `workflow.start` | 100 / 300 | 80 / 240 | 73,4 / 209,9 | 73 / 70 % | ja |
| `workflow.migrate_batch` | 5 000 / 10 000 | 4 000 / 8 000 | **4 250 / 8 176** | 85 / 82 % | **nein** (runtime-b 2) |

| Bedingung | Ergebnis |
|---|---|
| alle p95 und p99 auf S ≤ 80 % des Budgets | **nein**: `db.lock_wait`, `migrate_batch`, `update_title` p99, `rerank` p99 |
| 0 Fehler | ja (S und M) |
| Durchsatz je Lauf ±20 % um den Median | ja: baseline 25,05 / 25,09 / 25,05 (0 / +0,2 / 0 %), runtime-b 25,21 / 25,27 / 25,21 (0 / +0,2 / 0 %) |
| Drosselung PostgreSQL ≤ 10 % je Lauf | ja: 1,8 bis 4,4 % (M 4,0 %) |
| keine Fremdlast | ja: kein fremder Slot in 57 Proben, Sperre in jedem Lauf gehalten, CPU-Druck des Hosts im Fenster höchstens 3,6 % (M 7,1 %) |

**Tor 3 ist nicht bestanden.**

## Ursache

Alle Überschreitungen fallen mit Verzögerungen der NVMe zusammen, also mit der Ursache, die Aufgabe 61 belegt hat:

- **S runtime-b 2** hat im Messfenster zwei Staus über 50 ms je Flush (09:04:18–09:04:20 und 09:05:49–09:05:51, bis 108 ms). Davor liegen jeweils 4 s mit rund 40 ms, und bei +220 s gibt es eine schwächere Phase. Dieser Lauf allein reißt `migrate_batch` (p95 4,25 s, in den anderen runtime-b-Läufen 1,03 bis 1,09 s), `update_title` p99, `rerank` p99 und `db.lock_wait` p99. Die übrigen Schreibwege (`transition`, `start`) steigen ebenfalls auf das Drei- bis Siebenfache, bleiben aber unter 80 %.
- **S runtime-b 3**: Der Stau (bis 72 ms je Flush) liegt bei +16 bis +23 s im Vorlauf. Im Fenster ist alles ruhig, und alle Operationen bleiben unter 80 %, nur `db.lock_wait` liegt bei p95 169,9 ms. Wie in Aufgabe 62 erklärt sich das so: Der `LockWaitSampler` zählt auch die Wartefälle der Aufwärmphase, die Operationen zählen erst ab +120 s. Eine zeitliche Zuordnung der einzelnen Wartefälle fehlt, weil der Probelauf ohne Sperrprotokoll lief (Messlauf). Der Schluss ist deshalb abgeleitet, nicht belegt.
- **S baseline 2** und **S runtime-b 1** zeigen keinen Stau über 50 ms, aber schwächere Phasen mit 20 bis 36 ms je Flush (29 s um den Fensterbeginn bzw. 10 s im Fenster). Dort liegt nur `db.lock_wait` p95 über 40 ms (47,3 und 78,9 ms).
- **S baseline 1 und 3** haben keine Sekunde über 1 ms je Flush. Sie halten alle Zeilen, `db.lock_wait` p95 liegt bei 13,6 und 15,3 ms.

Gegen Code oder CPU als Ursache spricht dreierlei. Die Lesewege liegen in allen Läufen bei höchstens 46 % des Budgets. Die Drosselung liegt bei höchstens 4,4 %. Die Läufe ohne Plattenverzögerung halten auch die Schreibwege und `migrate_batch` (p95 höchstens 1,09 s) mit großem Abstand. Eine Nachbesserungsrunde über 46, 47 oder 49 hätte deshalb keinen Ansatzpunkt. Aufgabe 49 (Zählerzeile) ist auf S nicht belegt, denn ohne Plattenverzögerung liegt `db.lock_wait` bei 14 bis 15 ms. E-G3-7 hilft gegen die Platte nicht, und die Abbruchregel für E-G3-7 greift nicht, weil neben `migrate_batch` und den leichten Operationen auch `db.lock_wait` reißt.

Hinweis zu M: Dort liegt `db.lock_wait` p95 ohne jede Plattenverzögerung bei 52,4 ms (100 VUs). G3 entscheidet auf S, M steht nur im Bericht. Das ist ein Hinweis auf die Zählerzeile unter hoher Gleichzeitigkeit, kein Beleg im Sinne von Aufgabe 49.

**Häufigkeit.** In 7 Läufen zu je rund 7 min (49 min Last) gab es 2 Läufe mit Stau über 50 ms und 4 mit Verzögerung über 10 ms. Nach dem fstrim vom 2026-12-14 sind die Staus kürzer und schwächer als in Aufgabe 61 (dort 150 bis 250 ms über 20 bis 25 s). Verschwunden sind sie nicht. Am Platz hat sich gegenüber dem Kontrolllauf kaum etwas geändert (38 GB frei, 83 % belegt).

## Vergleich mit dem Probelauf vom 2026-12-12

| | 2026-12-12 (`f780cde`, ohne Sperre) | 2026-12-14 (`2c1e3c6`, mit Sperre) |
|---|---|---|
| `board.load` p95 / p99 S (max) | 3 704 / 5 489 | 93,0 / 106,7 |
| `workitem.count` p95 / p99 | 2 891 / 4 288 | 92,6 / 204,3 |
| `gantt.load` p95 / p99 | 2 109 / 2 624 | 182,7 / 381,1 |
| `workitem.list` p95 / p99 | 270,9 / 384,7 | 18,0 / 89,7 |
| `workitem.get` p95 / p99 | 91,7 / 102,6 | 5,0 / 9,0 |
| `workitem.create` p95 / p99 | 199,3 / 302,0 | 18,2 / 67,3 |
| `workitem.update_title` p95 / p99 | 244,8 / 486,3 | 38,2 / 186,4 |
| `agile.rerank` p95 / p99 | 283,7 / 406,4 | 51,5 / 178,9 |
| `workflow.transition` p95 / p99 | 249,0 / 391,7 | 68,3 / 193,5 |
| `workflow.start` p95 / p99 | 221,3 / 402,9 | 73,4 / 209,9 |
| `workflow.migrate_batch` p95 / p99 | 17 889 / 30 064 | 4 250 / 8 176 |
| `db.lock_wait` p95 / p99 | 1 816 / 1 816 | 169,9 / 204,9 |
| Zeilen über 80 % (von 24) | 23 | 6 |
| Zeilen über 100 % des Budgets | 22 | 1 (`db.lock_wait` p95) |
| Durchsatz S (Op/s) | 22,6 – 25,0 | 25,05 – 25,27 |
| Drosselung PG S | 48 – 82 % | 1,8 – 4,4 % |
| CPU-Druck Host im Mittel je Lauf | 22 – 56 % | 1,1 – 1,8 % |
| fremder Slot | in jedem Lauf | in keinem |
| Fehler M | 5 (Pool erschöpft) | 0 |

Die Lesewege sind nach dem Umbau E-1a und E-G3-11 um den Faktor 11 bis 40 schneller und liegen alle deutlich unter 80 %. PostgreSQL ist nicht mehr an seiner CPU-Grenze. Was jetzt noch reißt, hängt an der Platte der testbox.

## Vorlage für den Auftraggeber: Plattenverzögerung der testbox nach Tor 3

**Frage:** Tor 3 scheitert nur noch an Läufen, in denen die NVMe der testbox den Flush verzögert. Der Code und die CPU tragen nach den Belegen nicht dazu bei. Der fstrim hat die Staus abgeschwächt, aber nicht beseitigt (2 von 7 Läufen über 50 ms, 4 von 7 über 10 ms). `db.lock_wait` reißt schon bei Verzögerungen von 20 bis 36 ms je Flush, auch wenn sie im Vorlauf liegen. Die formale Reihe (Aufgabe 50) umfasst 36 Läufe, wertet das Maximum und lässt keine einzelnen Läufe nachholen. Bei der heutigen Häufigkeit wäre sie mit hoher Wahrscheinlichkeit von der Platte bestimmt (Schätzung). Wie geht es weiter?

| Option | Inhalt | Wirkung (Beleg / Schätzung) | Aufwand (Schätzung) |
|---|---|---|---|
| **A (empfohlen)** | Andere Messumgebung für die Volumes (Option C aus Aufgabe 61): eine eigene oder andere SSD in der testbox nur für `/var/lib/docker` bzw. die Volumes `protrack-perf-*`, Nachtrag zu ADR 0002 (Abschnitt Datenträger). Vorher `pg_test_fsync` und ein Kontrolllauf wie in Aufgabe 62 auf der neuen Platte, danach der Probelauf erneut. | Beseitigt die Ursache, wenn die neue SSD keine solchen Verzögerungen hat (Schätzung). Ohne Änderung an Code, Budget, Profil oder den Regeln der Reihe. Die USB-HDD `/srv/tbdata` scheidet aus (langsam, abziehbar). | Hardware und Einbau, Volumes kopieren oder neu erzeugen (je rund 16 min); 0,2 PT plus ADR-Nachtrag |
| B | Platz auf der testbox schaffen, Ziel über 20 % frei (Option A3 aus Aufgabe 61), danach Kontrolllauf und Probelauf erneut | Unsicher: Zwischen 61 (14 GB frei) und 62/48 (38 bis 39 GB frei) wurden die Staus schwächer, blieben aber. Mehr freier Platz kann sie weiter verringern (Schätzung). Berührt fremde Daten und braucht die Freigabe des Nutzers. | Abhängig von der Freigabe; 0,05 PT Kontrolllauf, 0,3 PT Probelauf |
| C | Plattenverzögerung als Gültigkeitskriterium (Option D aus Aufgabe 61): Ein Lauf mit einer Sekunde über X ms je Flush, auch im Vorlauf, gilt wie Fremdlast als ungültig. Nachtrag zu ADR 0002 und zur Regel aus Aufgabe 50, Schritt 5. | Die Schwelle müsste nach heutigem Beleg bei etwa 10 ms liegen, denn schon 20 bis 36 ms heben `db.lock_wait` über 40 ms. Damit wären heute 4 von 7 Läufen ungültig gewesen. Mit der Regel „ganze Reihe wiederholen“ wird eine Reihe von 36 Läufen dann praktisch nie gültig. Die Option ginge nur zusammen mit einer Regel zum Nachholen einzelner Läufe, und das widerspricht `CREATE_NEW` und der Präzedenz von 2026-12-06. | 0,3 PT plus ADR-Nachtrag und neue Nachholregel |
| D | Probelauf ohne Änderung wiederholen | Der Ausgang hängt vom Zufall der Platte ab. Ein bestandener Probelauf sagt dann wenig über die 36 Läufe der formalen Reihe. | ~1,5 h mit Sperre, 0,2 PT |

Nicht empfohlen und nicht ohne eigenes ADR zulässig (Abbruchregel 1): `synchronous_commit = off`, `commit_delay` oder geänderte Checkpoint-Einstellungen. Sie ändern das, was gemessen wird, oder treffen die Ursache nicht. Ebenso wenig gibt es eine Nachbesserungsrunde über 46, 47 oder 49 oder E-G3-7. Ohne Plattenverzögerung halten alle Operationen, es gibt also keinen Ansatzpunkt im Code.

Empfehlung A: Nur sie beseitigt die Ursache, ohne Budgets, Profile oder die Regeln der formalen Reihe anzufassen. Bis zur Entscheidung startet weder ein weiterer Probelauf noch Aufgabe 50. B kann als billiger Zwischenschritt vorangehen, wenn die Hardware länger dauert. Der Kontrolllauf entscheidet dann, ob die Verzögerungen ausbleiben. Ob die Zählung der Aufwärmphase in `db.lock_wait` gewollt ist, regelt ADR 0002. Das bleibt hier unverändert und wird nur als verstärkender Effekt genannt.

## Volumes und Ablage

- An `protrack-perf-baseline` und `protrack-perf-runtime-b` wurde nichts geändert außer `ANALYZE` und den Schreibspuren der sieben Läufe. `protrack-perf-runtime-a` wurde nicht berührt. Kein Volume wurde gelöscht.
- `results/<label>/2026-12-14/` enthält die sieben Messdateien. Sie sind keine Messreihe im Sinne von ADR 0002, und keine Datei liegt unter `perf/results`.
- Gepackt sind die `*-io.tsv` (je rund 570 KB). Das Image `postgres:18.7` bleibt auf testbox liegen.
