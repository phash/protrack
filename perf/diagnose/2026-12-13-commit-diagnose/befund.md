# Diagnose der Commit-Latenz (Aufgabe 61, E-G3-12), 2026-12-13

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 61; Entscheidung E-G3-12, Variante A. Nicht gewertet. Keine Code-, Budget-, Test- oder Profiländerung. Stand: `main` bei `f8cd75c`, Datensatz `arch-1m` (Seed 1) auf den Volumes `protrack-perf-baseline` und `protrack-perf-runtime-b` mit den Schreibspuren der Aufgaben 59 und 60.

Skripte unter `skripte/`:

- `commit-diagnose.sh`: Ablauf, auf testbox in `tb-run 'protrack:commit-diagnose (cachytop)'`; Ausgabe `commit-diagnose-lauf.log`.
- `diagnose-mit-io.sh`: Kopie von `perf/scripts/diagnose.sh` (Stand `f8cd75c`). Die Abweichungen stehen im Kopf der Datei: zusätzliches Overlay und zusätzliche Mitschnitte; das Original im Repo ist unverändert.
- `docker-compose.commit-diagnose.yml`: Diagnose-Einstellungen, nur als Kommandozeile des Diagnose-Containers.
- `pg-zaehler.sql`: WAL-, IO- und Checkpointer-Zähler, jede Sekunde über `\watch`, eine Sitzung.
- `pg-warten.sql`: Wartereignisse der Client-Backends, alle 0,2 s.
- `lauf-mit-statements.sh` und `dataset-protocol.sql`: unverändert aus Aufgabe 60.
- `auswertung-commit.py`: Ausgabe `auswertung.txt`. Die Eingaben `S-*-io.tsv` und `S-baseline-warm-1-postgres.log` liegen gepackt als `.gz` vor; vor einem erneuten Aufruf entpacken.

Wie in 58 bis 60 lagen die Skripte neben dem Spiegel (`MeasureGuard`). Kein Dateiname im Ausgabeordner beginnt mit dem Label eines späteren Aufrufs.

## Ablauf

1. **Sperre** nach E-G3-10 (`perf/scripts/testbox-lock.sh`): 4,5 min Warten (21:39:11 bis 21:43:43 UTC), weil `lumen:catalog-bench` noch lief. Danach nur der eigene Slot und drei Platzhalter. `testbox_still_locked` war nach jedem der vier Schritte wahr. Gelöst um 22:02:07 UTC, Platzhalter beendet. Schritte 1 bis 3 liefen unter derselben Sperre.
2. **`pg_test_fsync`** (Image `postgres:18.7`, 5 s je Test), vor und nach den Läufen. Ziel war ein frisches Verzeichnis `~/work/protrack-commit-diagnose-fsync`. Es liegt im selben ext4-Dateisystem wie `/var/lib/docker` (`/dev/mapper/ubuntu--vg-ubuntu--lv` auf `nvme0n1`, HP SSD EX900 250 GB, flüchtiger Schreibcache `write back`), aber nicht in einem Volume. Das Verzeichnis wurde jeweils gelöscht.
3. **Je ein warmer Lauf** S baseline (21:45:51 UTC) und S runtime-b (21:53:40 UTC), wie in Aufgabe 60 (`pg_stat_statements` alle 15 s, `auto_explain` ab 200 ms, Sperrprotokoll `-Plockdiag`). PostgreSQL lief zusätzlich mit `track_wal_io_timing`, `track_io_timing`, `log_checkpoints`, `log_lock_waits` und `log_min_duration_statement = 50ms`, gesetzt nur auf der Kommandozeile des Containers. Mitgeschrieben wurde:
   - jede Sekunde `/proc/pressure/{cpu,io,memory}`, `/sys/block/nvme0n1/stat` und `/sys/block/dm-0/stat`, `Dirty`/`Writeback` aus `/proc/meminfo`, `io.pressure` und `io.stat` der Cgroup von PostgreSQL sowie die Zähler aus `pg_stat_wal`, `pg_stat_io` und `pg_stat_checkpointer`;
   - alle 0,2 s die Wartereignisse;
   - das Server-Log mit Checkpoint-Zeilen und allen Anweisungen ab 50 ms, auch `COMMIT`.
4. **Danach**, ohne Sperre, je Volume nur mit der Profildatei: `DROP EXTENSION pg_stat_statements` (danach nur `plpgsql`), Kontrolle der Einstellungen und Datensatzprotokoll (`after-<suite>-drop-extension.txt`, `dataset-<suite>-after.txt`):
   - `track_wal_io_timing`, `track_io_timing`, `log_lock_waits` und `log_min_duration_statement` stehen auf `default`; im Volume ist keine Diagnose-Einstellung geblieben.
   - Abweichung `status_key` auf beiden Volumes 0.

Messfenster wie in 59 und 60: `[startedAt + 120 s, startedAt + durationSec]`, 300 s. Zahlen aus `auswertung.txt`.

## 1. `pg_test_fsync` auf der testbox-Platte

Werte in µs je Vorgang:

| Test | vorher (21:43 UTC) | nachher (22:00 UTC) |
|---|---|---|
| ein 8-kB-Schreibvorgang, `fdatasync` (Standard `wal_sync_method`) | **29 492** | 201 |
| ein 8-kB-Schreibvorgang, `open_datasync` | 110 | 23 |
| zwei 8-kB-Schreibvorgänge, `fdatasync` | 202 | 221 |
| `open_sync` 1 × 16 kB / 2 × 8 kB / 4 × 4 kB / 8 × 2 kB | 69 298 / 128 275 / 3 805 / 2 900 | 30 059 / 128 467 / **256 808 / 538 328** |
| write, fsync, close | 91 518 | 261 |

Die Platte war bei beiden Tests sonst unbelastet (Sperre, keine Last). Derselbe Vorgang dauert mal 0,2 ms und mal 30 bis 540 ms, je nachdem, in welche 5 Sekunden er fällt. Ein Sync auf dieser Platte hat also bereits ohne PostgreSQL zeitweise Wartezeiten von Hunderten Millisekunden.

## 2. WAL-Sync-Latenz in den Läufen

Gemessen über `pg_stat_io` (WAL, `track_wal_io_timing`) und die Block-Zähler der NVMe (`/sys/block/nvme0n1/stat`, Felder Flush-Anzahl und Flush-Zeit). Alle Werte im Messfenster.

| Größe | S baseline | S runtime-b |
|---|---|---|
| WAL-Syncs der Client-Backends | 2 198 | 22 525 |
| Sync-Zeit gesamt / Mittel | 1,16 s / **0,53 ms** | 67,0 s / **2,98 ms** |
| mittlere Sync-Zeit je Sekunde: p50 / p95 / max | 0,37 / 1,05 / 26 ms | 0,36 / **217 / 291 ms** |
| Flushes der NVMe / mittlere Flush-Zeit | 2 592 / 0,20 ms | 23 427 / 2,65 ms |
| mittlere Flush-Zeit je Sekunde: p95 / max | 0,33 / 0,57 ms | **212 / 251 ms** |
| WAL-Menge | 19 MB | 144 MB |
| Schreibmenge der NVMe | 62 MB | 430 MB |
| IO-Druck `some` des Hosts: Mittel / p95 / max | 0,4 / 1,0 / 3,9 % | 8,7 / 43,6 / 136 % |
| CPU-Druck `some` des Hosts, Mittel | 3,0 % | 1,2 % |
| Speicherdruck | 0 | 0 |
| `Dirty` max | 2 MB | 8 MB |
| Drosselung PostgreSQL | 5,4 % | 1,1 % |
| `wal_buffers_full` | 0 | 0 |

Im Normalfall dauert ein WAL-Sync 0,2 bis 0,4 ms, auch in runtime-b. Die langen Syncs häufen sich in wenigen Abschnitten von 20 bis 25 s (`auswertung.txt`, Zeitreihe in 10-s-Schritten). In diesen Abschnitten zeigt der Block-Zähler der Platte rund 1 000 ms Flush-Zeit je Sekunde bei nur 4 bis 7 Flushes, also 150 bis 250 ms je Flush, einer nach dem anderen. Der Durchsatz sinkt auf 0,1 bis 0,3 MB/s; IO-Druck `full` des Hosts und der PostgreSQL-Cgroup liegt bei 30 bis 40 %.

## 3. Zeitliche Lage: Plattenstau, Checkpoint, langsame Schreib-Operationen

**S runtime-b** (Fenster 21:55:40 bis 22:00:40 UTC, Checkpoint `starting: time` um 21:57:58 UTC, im Lauf nicht beendet):

| Abschnitt (UTC) | Flush je Vorgang | `COMMIT` ≥ 50 ms (max) | Sperrwartefälle ≥ 50 ms | Wartende Backends (Proben) | Checkpoint |
|---|---|---|---|---|---|
| 21:55:31–21:55:54 (Beginn kurz vor dem Fenster) | ~190 ms | 336 (857 ms) | 26 | `LWLock:WALWrite` 536, `Lock:*` 49 | **nein** |
| 21:57:20–21:57:48 | ~180 ms | 325 (926 ms) | 3 | `LWLock:WALWrite` 590 | **nein**, endet 10 s vor dem Start |
| 21:59:10–21:59:42 | 165–190 ms | 390 (820 ms) | 15 | `LWLock:WALWrite` 735 | ja |
| übrige Zeit (rund 230 s des Fensters) | 0,17–0,21 ms | 0 | 0 | keine | teils |

- Alle 919 `COMMIT`-Zeilen ≥ 50 ms im Fenster fallen in diese drei Abschnitte (p50 329 ms, max 926 ms). Dasselbe gilt für die langsamen Einzelanweisungen: `UPDATE work_item_number_seq` 28-mal bis 1 274 ms, `UPDATE work_item_agile` 67-mal und weitere DML. Sie warten auf die Sperre einer Transaktion, deren Commit gerade hängt, oder selbst auf das WAL.
- Außerhalb dieser Abschnitte gibt es im Fenster eine einzige Anweisung über 50 ms und keinen Sperrwartefall über 50 ms.
- Die Abschnitte folgen im Abstand von rund 110 s aufeinander. Zwei der drei liegen **vor** dem Checkpoint. Während des Checkpoints vergingen 70 s (21:58:00 bis 21:59:10) mit normaler Flush-Zeit, obwohl der Checkpointer Seiten schrieb. Die Datenschreibvorgänge des Checkpoints sind gering (`pg_stat_io`: 10 096 Seitenschreibvorgänge mit 195 ms Schreibzeit, noch kein Sync).
- Fremdlast: Alles, was die NVMe im Lauf schrieb, stammt aus der Cgroup von PostgreSQL (`io.stat`); kein fremder Slot (Sperre gehalten). `fanhub-*` lief wie immer im Hintergrund (`docker-stats-*.txt`).

**S baseline** (Fenster 21:47:51 bis 21:52:51 UTC, Checkpoint ab 21:50:15 UTC im Fenster): **kein Stau**. Flush-Zeit je Sekunde höchstens 0,57 ms, mittlere WAL-Sync-Zeit je Sekunde höchstens 26 ms. 3 `COMMIT`-Zeilen ≥ 50 ms (max 80 ms), ein Sperrwartefall ≥ 50 ms. Der Checkpoint lief hier 2,5 min im Fenster ohne jede Wirkung auf die Schreibwege.

Latenzen in ms (Ergebnisdatei, nicht gewertet; Budget p95/p99 und 80 % wie in Aufgabe 60). Je Zelle p95 / p99; „Nachm.“ = Nachmessung (Aufgabe 60):

| Operation | baseline heute | baseline Nachm. | runtime-b heute | runtime-b Nachm. | runtime-b Aufgabe 59 |
|---|---|---|---|---|---|
| `workitem.create` | 19,4 / 84,7 | 142,8 / 223,6 | – | – | – |
| `workitem.update_title` | 4,5 / 8,5 | 138,5 / 216,1 | **392,5 / 631,8** | 43,7 / 209,8 | 7,2 / 161,4 |
| `agile.rerank` | 3,9 / 7,2 | 136,7 / 206,6 | **419,4 / 614,4** | 124,3 / 236,7 | 4,2 / 104,6 |
| `workflow.transition` | – | – | **421,8 / 627,8** | 114,6 / 212,3 | 72,9 / 135,0 |
| `workflow.start` | – | – | **429,3 / 821,8** | 91,1 / 300,1 | 85,4 / 165,4 |
| `db.lock_wait` | 98,0 / 185,0 | 122,4 / 212,0 | **510,8 / 617,7** | 232,6 / 317,6 | 108,7 / 108,7 |
| `workflow.migrate_batch` | – | – | 22 539 / 23 556 | 970,7 / 20 852,7 | 6 637 / 12 403 |
| `workitem.get` | 5,3 / 9,0 | 3,3 / 5,3 | 2,3 / 2,9 | 3,9 / 7,9 | – |
| `workitem.list` | 16,2 / 80,2 | 12,4 / 17,5 | 11,1 / 11,9 | 14,6 / 23,0 | – |
| `board.load` | 93,8 / 109,9 | 49,2 / 89,4 | 23,4 / 25,5 | 33,9 / 44,2 | – |

0 Fehler. Der Median der Schreibwege liegt in allen Läufen bei 1 bis 7 ms. Bei den Schreibwegen entscheidet über p95 und p99 nur, wie viel Zeit des Laufs in Stauabschnitte fällt: in runtime-b heute rund 70 von 300 s, in der Nachmessung nach dem Sperrprotokoll einer von rund 45 s (baseline) bzw. 6 s (runtime-b), in baseline heute keiner. Dass in baseline heute `board.load` (p95 94 statt 49 ms) und `list` (p99 80 statt 18 ms) höher liegen, ist nicht untersucht; beide bleiben unter 80 % des Budgets. Mögliche Ursache ist der Aufwand der Diagnose-Einstellungen bei 5,4 % Drosselung; in 33 Fällen brauchte die Planung von `board.load` (`bind`) über 50 ms.

## 4. Vergleich zu Aufgabe 59

| Größe (ganzer Lauf, runtime-b) | Aufgabe 59 | Nachmessung (60) | heute (61) |
|---|---|---|---|
| WAL-Menge | 288 MB | 225 MB | 216 MB |
| WAL-Syncs der Client-Backends | 36 483 | 35 048 | 32 740 |
| Checkpoint-Start nach Laufbeginn | +249 s | +257 s | +258 s |
| `update_title` p95 | 7 ms | 44 ms | 392 ms |

Die Last auf die Platte war in allen drei Läufen gleich: dieselbe WAL-Menge, dieselbe Zahl an Syncs, der Checkpoint an derselben Stelle im Fenster. In 59 hatte PostgreSQL zudem 34 % Drosselung, heute 1 %. Anders war nur das Verhalten der Platte: Das kurze Ende in 59 (p99 105 bis 165 ms) deutet auf wenige oder kurze Stauabschnitte, die Nachmessung auf einen, heute waren es drei. Die Flush-Zeit der Platte wurde in 59 und 60 nicht mitgeschrieben; der Vergleich stützt sich auf die Latenzen und das Sperrprotokoll.

## Ursache

**Belegt:**

- Die langen Schreib-Latenzen entstehen beim Warten auf das WAL-Flush beim Commit. In den Stauabschnitten warten die Backends auf `LWLock:WALWrite` hinter einem Backend in `IO:WalSync`.
- Dieses Flush dauert lange, weil die NVMe der testbox in Abschnitten von 20 bis 25 s jeden Flush-Befehl erst nach 150 bis 250 ms abschließt (Block-Zähler des Geräts, unterhalb von Dateisystem und PostgreSQL). `pg_test_fsync` zeigt dieselben Wartezeiten ohne PostgreSQL und ohne Last.
- `db.lock_wait` und die langsamen `work_item_number_seq`-Updates sind Folgen: Die Zählerzeile bleibt gesperrt, bis der Commit des Halters zurückkommt.

**Belegt nicht die Ursache:**

- Checkpoint: zwei von drei Staus liegen vor dem Checkpoint, 70 s Checkpoint ohne Stau, baseline-Checkpoint ohne Wirkung.
- WAL-Puffer: `wal_buffers_full` ist 0.
- CPU: Drosselung 1,1 %, CPU-Druck 1,2 %.
- Speicher: Druck 0, `Dirty` höchstens 8 MB.
- Fremdlast: alle Schreibvorgänge stammen von PostgreSQL.
- Die Zählerzeile `work_item_number_seq`: sie wartet nur in den Stauabschnitten.

**Vermutet, nicht belegt:**

- Die Staus entstehen in der SSD selbst, durch Aufräumarbeit (Garbage Collection oder Leeren des SLC-Caches). Dafür spricht, dass es eine NVMe ohne DRAM-Cache ist und das Dateisystem zu 94 % belegt ist (14 GB frei). Unter der Schreiblast von runtime-b (rund 1,5 MB/s, über 100 Flushes/s) kommen die Staus etwa alle 110 s.
- Der letzte `fstrim` lief am 2026-12-07 und hat 65,9 GiB freigegeben. Der nächste startet über `fstrim.timer` am 2026-12-14 um 00:01 CET.
- Die Temperatur der NVMe lag nach dem Lauf bei 40 °C; während des Laufs wurde sie nicht mitgeschrieben.

## Vorlage für den Auftraggeber: Plattenstau der testbox vor dem Probelauf

**Frage:** Die Schreibwege reißen 80 % des Budgets nicht wegen des Codes, der PostgreSQL-Konfiguration oder des Checkpoints, sondern weil die SSD der testbox zeitweise 20 bis 25 s lang jeden Flush um 150 bis 250 ms verzögert. Wie viele solcher Staus in ein Messfenster fallen, schwankt von Lauf zu Lauf: heute in runtime-b drei, in baseline keiner, in 59 wenige. Was soll vor dem Probelauf (Aufgabe 48 Wdh.) geschehen?

| Option | Inhalt | Wirkung (Beleg / Schätzung) | Aufwand (Schätzung) |
|---|---|---|---|
| **A (empfohlen)** | Plattenzustand herstellen und prüfen, ohne Änderung an Code, Budget oder Profil: (1) Nach dem automatischen `fstrim` (2026-12-14, 00:01 CET; im Journal prüfen) einen Kontrolllauf S runtime-b mit `skripte/commit-diagnose.sh` (gekürzt auf runtime-b und `pg_test_fsync`) unter Sperre fahren. (2) Ohne Stau folgt der Probelauf. (3) Mit Stau Platz auf der testbox schaffen, Ziel über 20 % frei; das berührt fremde Daten und braucht die Freigabe des Nutzers. Danach den Kontrolllauf wiederholen. | Schätzung: Trim und freier Platz geben der SSD freie Blöcke und verkürzen oder vermeiden die Staus. Der Kontrolllauf zeigt das über die Flush-Zeit, bevor Messzeit für den Probelauf verbraucht wird. | 0,05 PT je Kontrolllauf, rund 15 min mit Sperre; Platz schaffen abhängig von der Freigabe |
| B | Probelauf wie geplant | Ausgang hängt von der Zahl der Staus im Fenster ab. Reißt er an Schreibwegen, ist das die Messumgebung, nicht die Software, und der Ausgang wäre regulär Vorlage E-G3-7, die hier nicht hilft. | ~1 Tag Wanduhr, 0,1 PT Auswertung |
| C | Andere Messumgebung für die Volumes: andere oder zusätzliche SSD in der testbox, Nachtrag zu ADR 0002 (Abschnitt Datenträger) | Schätzung: beseitigt die Ursache, wenn die neue SSD keine solchen Staus hat (vorher mit `pg_test_fsync` und einem Kontrolllauf prüfen). Die USB-HDD `/srv/tbdata` scheidet aus (langsamer, abziehbar). | Hardware und Einbau; 0,2 PT plus ADR-Nachtrag |
| D | Plattenstau als Bedingung der Messanordnung: das Laufskript schreibt die Flush-Zeit der NVMe mit, ein Lauf mit Stau im Fenster (z. B. mittlere Flush-Zeit über 50 ms in einer Sekunde) gilt wie Fremdlast als ungültig und wird wiederholt; Nachtrag zu ADR 0002 | macht die Wertung unabhängig vom Plattenzustand. Ändert die Messregeln und das Messskript, verlängert die Messzeit um die Wiederholungen. | 0,3 PT plus ADR-Nachtrag |

Nicht empfohlen:

- **Checkpoint-Einstellungen des Profils ändern** (`checkpoint_timeout`, `max_wal_size`, `checkpoint_completion_target`): Die Daten belegen, dass der Checkpoint nicht die Ursache ist.
- **`synchronous_commit = off` oder `commit_delay`**: Der Commit wartet nachweislich auf das WAL-Flush, `synchronous_commit = off` würde die Staus deshalb aus den Latenzen nehmen. Es ändert aber die Dauerhaftigkeitszusage und damit das, was gemessen wird. Nur mit eigenem ADR und nicht als Mittel gegen eine Eigenschaft der Messplatte.

Empfehlung A: Sie kostet wenig, ändert weder Code noch Budget noch Profil, und der Trim läuft ohnehin heute Nacht. Der Kontrolllauf zeigt mit denselben Mitschnitten wie heute, ob die Staus danach ausbleiben. Bleiben sie, ist C oder D zu entscheiden, bevor Messzeit für den Probelauf verbraucht wird. Aufgabe 49 und E-G3-7 helfen gegen diese Ursache nicht und bleiben offen.

## Volumes und Ablage

- An den Volumes wurde nichts geändert außer `pg_stat_statements` an und wieder aus (wie in 59 und 60) und den Schreibspuren beider Läufe. Diagnose-Einstellungen standen nur auf der Kommandozeile der Container. `protrack-perf-runtime-a` wurde nicht berührt.
- `results/2026-12-13/` enthält die Messdateien der beiden Läufe; sie sind keine Messreihe im Sinne von ADR 0002.
- Dateien über 300 KB sind gepackt: `S-*-io.tsv.gz` und `S-baseline-warm-1-postgres.log.gz`.
- Auf testbox fehlte das Image `postgres:18.7`; es wurde vor dem Lauf neu geladen und bleibt für den Probelauf liegen.
