# Kontrolllauf nach fstrim (Aufgabe 62, E-G3-13), 2026-12-14

Plan: `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`, Aufgabe 62; Entscheidung E-G3-13, Variante A. Nicht gewertet. Keine Code-, Budget-, Test- oder Profiländerung. Stand: `main` bei `1539370`, Datensatz `arch-1m` (Seed 1) auf dem Volume `protrack-perf-runtime-b` mit den Schreibspuren der Aufgaben 59 bis 61.

**Ergebnis: kein Stau – Probelauf freigegeben nach E-G3-13.** Im ganzen Lauf gab es keine Sekunde mit einer mittleren Flush-Zeit der NVMe über 50 ms, im Messfenster lag sie höchstens bei 0,93 ms (Aufgabe 61: drei Stauphasen mit 150–250 ms je Flush). Zwei Einschränkungen stehen unter „Bewertung“: eine kurze, schwache Episode vor dem Messfenster und `db.lock_wait` über 80 % des Budgets wegen eines Wartefalls aus dieser Episode.

## Plattenzustand

- `fstrim.service` lief am 2026-12-14 von 00:01 bis 00:03:24 CET (Journal in `kontrolllauf-lauf.log`): `/` 61,8 GiB getrimmt, dazu `/boot` und `/boot/efi`.
- Freier Platz auf testbox vor dem Lauf: 39 GB von 226 GB (82 % belegt; in Aufgabe 61 waren es 14 GB frei, 94 % belegt).

## Skripte

Unter `skripte/`:

- `kontrolllauf.sh`: Ablauf, auf testbox in `tb-run 'protrack:kontrolllauf (cachytop)'`; Ausgabe `kontrolllauf-lauf.log`. Wie `commit-diagnose.sh` aus Aufgabe 61, gekürzt auf S runtime-b; zusätzlich prüft Schritt 4 `shared_preload_libraries` und den Inhalt von `postgresql.auto.conf`.
- `diagnose-mit-io.sh`, `docker-compose.commit-diagnose.yml`, `pg-zaehler.sql`, `pg-warten.sql`, `lauf-mit-statements.sh`, `dataset-protocol.sql`, `auswertung-commit.py`: unverändert aus `perf/diagnose/2026-12-13-commit-diagnose/skripte/` (die Kommentare im Kopf nennen deshalb noch Aufgabe 61). Ausgabe der Auswertung: `auswertung.txt`.
- `stau-und-drosselung.py` (neu): Stauphasen aus den Block-Zählern der NVMe (Sekunde mit mittlerer Flush-Zeit über 50 ms, Schwelle aus Option D der Vorlage in Aufgabe 61; zusätzlich über 10 ms), WAL-Sync je Sekunde über 10 ms, Drosselung im Messfenster. Ausgabe `stau-und-drosselung.txt`.

Die Skripte lagen neben dem Spiegel (`MeasureGuard`). `S-runtime-b-warm-1-io.tsv` liegt gepackt als `.gz` vor; vor einem erneuten Aufruf der Auswertung entpacken.

## Ablauf

1. **Sperre** nach E-G3-10: Slot ohne Wartezeit in der Queue (07:46:11 UTC), Sperre angefordert 07:46:35, gesetzt 07:47:05 (30 s Warten, keine Fremdlast), gelöst 07:57:36; gehalten 10,5 min. `testbox_still_locked` war nach allen drei Schritten wahr (`lock lost: 0`). Platzhalter danach beendet.
2. **`pg_test_fsync` vorher** (07:47:05–07:48:26 UTC), Image `postgres:18.7` (fehlte erneut auf testbox und wurde vor dem Lauf geladen), frisches Verzeichnis im Dateisystem von `/var/lib/docker`, danach gelöscht.
3. **Ein warmer Lauf S runtime-b** (Start 07:49:11 UTC, 419 s), genau wie in Aufgabe 61: `pg_stat_statements` alle 15 s, `auto_explain` ab 200 ms, Sperrprotokoll, `track_wal_io_timing`, `track_io_timing`, `log_checkpoints`, `log_lock_waits`, `log_min_duration_statement = 50ms` nur auf der Kommandozeile des Containers; Mitschnitte jede Sekunde (`/proc/pressure/*`, `/sys/block/nvme0n1/stat`, `/sys/block/dm-0/stat`, `Dirty`/`Writeback`, `io.pressure`/`io.stat` der Cgroup, `pg_stat_wal`, `pg_stat_io`, `pg_stat_checkpointer`), Wartereignisse alle 0,2 s, Server-Log.
4. **`pg_test_fsync` nachher** (07:56:15–07:57:36 UTC).
5. **Danach**, ohne Sperre, nur mit der Profildatei: `DROP EXTENSION pg_stat_statements` (danach nur `plpgsql`), `track_wal_io_timing`, `track_io_timing`, `log_lock_waits`, `log_min_duration_statement` und `shared_preload_libraries` auf `default`, `postgresql.auto.conf` ohne Einträge (`after-runtime-b-drop-extension.txt`). Im Volume ist keine Diagnose-Einstellung geblieben. Datensatzprotokoll in `dataset-runtime-b-after.txt`.

Messfenster wie in 59 bis 61: `[startedAt + 120 s, startedAt + durationSec]` = 07:51:11 bis 07:56:10 UTC, 300 s.

## 1. `pg_test_fsync`

Werte in µs je Vorgang (5 s je Test):

| Test | 61 vorher | 61 nachher | **62 vorher** | **62 nachher** |
|---|---|---|---|---|
| ein 8-kB-Schreibvorgang, `fdatasync` (Standard `wal_sync_method`) | 29 492 | 201 | **212** | **205** |
| ein 8-kB-Schreibvorgang, `open_datasync` | 110 | 23 | 77 | 19 |
| zwei 8-kB-Schreibvorgänge, `fdatasync` | 202 | 221 | 217 | 251 |
| `open_sync` 1 × 16 kB / 2 × 8 kB / 4 × 4 kB / 8 × 2 kB | 69 298 / 128 275 / 3 805 / 2 900 | 30 059 / 128 467 / 256 808 / 538 328 | 605 / 1 107 / 5 581 / 4 720 | 400 / 455 / 1 070 / 2 978 |
| `open_sync` 16 × 1 kB | 15 143 | 7 852 | **1 042 703** | 7 518 |
| write, fsync, close | 91 518 | 261 | 408 | 428 |

Der Standardweg von PostgreSQL (`fdatasync`) lag in beiden Tests bei 0,2 ms. Ausreißer: In einem einzigen 5-s-Abschnitt des Tests vorher (`open_sync` 16 × 1 kB, rund 07:48:15 UTC) dauerte jeder Vorgang rund 1 s. Das ist dasselbe Muster wie die Staus in 61, aber nur in einem von 15 Tests der beiden Läufe (in 61 rund zehn von 30, darunter `fdatasync`). Die Block-Zähler wurden während `pg_test_fsync` nicht mitgeschrieben.

## 2. Stauphasen und WAL-Sync im Lauf

Aus `auswertung.txt` und `stau-und-drosselung.txt`, Messfenster:

| Größe | 61 (S runtime-b) | **62 (S runtime-b)** |
|---|---|---|
| Stauphasen mit Flush > 50 ms je Sekunde: ganzer Lauf / im Fenster | 3 / 3 (rund 70 s des Fensters) | **0 / 0** |
| Phasen mit Flush > 10 ms je Sekunde | – | 1, vor dem Fenster (siehe unten) |
| Flushes der NVMe / mittlere Flush-Zeit | 23 427 / 2,65 ms | 25 856 / **0,18 ms** |
| mittlere Flush-Zeit je Sekunde: p50 / p95 / max | – / 212 / 251 ms | 0,18 / **0,24 / 0,93 ms** |
| WAL-Syncs der Client-Backends | 22 525 | 25 594 |
| WAL-Sync-Zeit gesamt / Mittel | 67,0 s / 2,98 ms | 7,8 s / **0,30 ms** |
| mittlere WAL-Sync-Zeit je Sekunde: p50 / p95 / max | 0,36 / 217 / 291 ms | 0,31 / **0,77 / 7,5 ms** |
| `COMMIT` ≥ 50 ms (Server-Log) | 919, p50 329 ms, max 926 ms | **25, p50 74 ms, max 133 ms** |
| Sperrwartefälle ≥ 50 ms (Lasttreiber) | 26 + 3 + 15 in den Stauabschnitten | **0** (4 Wartefälle, alle kürzer) |
| Wartende Backends `LWLock:WALWrite` / `IO:WALSync` (Proben) | 1 861 in den Stauabschnitten | 8 / 22 |
| WAL-Menge / Schreibmenge der NVMe | 144 MB / 430 MB | 164 MB / 539 MB |
| IO-Druck `some` des Hosts: Mittel / p95 / max | 8,7 / 43,6 / 136 % | 0,8 / 2,6 / 20,1 % |
| Drosselung PostgreSQL | 1,1 % | 2,7 % |
| `wal_buffers_full` | 0 | 0 |
| Checkpoint-Start nach Laufbeginn | +258 s | +258 s (`starting: time`, im Lauf nicht beendet) |

**Episode vor dem Fenster:** 07:50:09 bis 07:50:15 UTC (+58 s, 7 s lang, Aufwärmphase) lag die mittlere Flush-Zeit je Sekunde bei 27 ms (max 35 ms), die WAL-Sync-Zeit je Sekunde bei 21 bis 36 ms (bis 07:50:17); dort fallen 73 der 103 `COMMIT`-Zeilen ≥ 50 ms des ganzen Laufs (max 112 ms) und die drei Sperrwartefälle über 40 ms. Das ist eine Größenordnung schwächer und dreimal kürzer als die Staus in 61 (150–250 ms je Flush, 20–25 s).

**Im Fenster** blieb die Platte im 10-s-Mittel durchgehend bei 0,17 bis 0,20 ms je Flush (je Sekunde höchstens 0,93 ms), auch in den 160 s des Checkpoints. Die 25 `COMMIT`-Zeilen ≥ 50 ms im Fenster liegen verstreut (höchstens 6 je 10 s, max 133 ms bei 07:54:51) und fallen mit keiner Flush-Spitze zusammen; ihre Ursache ist nicht untersucht (PostgreSQL hat 1 CPU, 2,7 % gedrosselt; in derselben Zeit stehen 106 Leseanweisungen ≥ 50 ms im Log, vor allem `board.load` und `list`).

## 3. Latenzen gegen 80 % des Budgets

Budgets aus `docs/adr/0002-schwellen-und-lastbudgets.md`, Profil S; 80 % ist die Schwelle von Tor 3. Ergebnisdatei `results/2026-12-14/runtime-b-S-warm-1.json`, 0 Fehler. Je Zelle p95 / p99 in ms; fett = über 80 %.

| Operation | Budget | 80 % | **62 heute** | 61 | 60 Nachm. | 59 |
|---|---|---|---|---|---|---|
| `workitem.get` | 50 / 150 | 40 / 120 | 4,8 / 16,2 | 2,3 / 2,9 | 3,9 / 7,9 | 67 / 80 |
| `workitem.list` | 150 / 400 | 120 / 320 | 20,1 / 83,3 | 11,1 / 11,9 | 14,6 / 23,0 | 2 869 / 3 893 |
| `board.load` | 300 / 800 | 240 / 640 | 91,6 / 107,4 | 23,4 / 25,5 | 33,9 / 44,2 | 176 / 282 |
| `workitem.update_title` | 75 / 200 | 60 / 160 | 4,0 / 14,0 | **392,5 / 631,8** | 43,7 / **209,8** | 7,2 / 161,4 |
| `agile.rerank` | 75 / 200 | 60 / 160 | 3,7 / 8,4 | **419,4 / 614,4** | **124,3 / 236,7** | 4,2 / 104,6 |
| `workflow.transition` | 100 / 300 | 80 / 240 | 12,1 / 79,4 | **421,8 / 627,8** | **114,6** / 212,3 | 72,9 / 135,0 |
| `workflow.start` | 100 / 300 | 80 / 240 | 10,5 / 73,7 | **429,3 / 821,8** | **91,1 / 300,1** | 85,4 / 165,4 |
| `workflow.migrate_batch` | 5 000 / 10 000 | 4 000 / 8 000 | 1 089,8 / 1 128,6 | **22 539 / 23 556** | 970,7 / **20 852,7** | **6 637 / 12 403** |
| `db.lock_wait` | 50 / 250 | 40 / 200 | **58,6** / 58,6 | **510,8 / 617,7** | **232,6 / 317,6** | **108,7** / 108,7 |

Alle Schreibwege liegen mit großem Abstand unter 80 % des Budgets, `migrate_batch` erstmals auch im p99. Über der Schwelle liegt nur `db.lock_wait` im p95 (58,6 ms bei 18 Stichproben, p95 = Maximum). Dieser eine Wartefall (`work_item_number_seq`, 07:50:10 UTC) stammt aus der Episode vor dem Fenster: Der Sperr-Sampler (`LockWaitSampler`) zählt laut Code alle Wartefälle des Laufs, auch die der Aufwärmphase, während die Operationen des Lasttreibers erst ab +120 s zählen. Im Fenster gab es keinen Wartefall über 50 ms. Lesewege: `board.load` und `list` liegen höher als in 60 und 61, bleiben aber bei höchstens 31 % (`board.load` p95) bzw. 21 % (`list` p99) des Budgets.

## Bewertung

- **Kein Stau im Lauf** nach dem Kriterium aus Aufgabe 61 (Flush über 50 ms je Sekunde): weder im Fenster noch in der Aufwärmphase. WAL-Sync und Flush liegen im ganzen Messfenster im Normalbereich von 0,2 bis 0,3 ms; die Schreibwege sind gegenüber 61 um den Faktor 30 bis 100 schneller, bei gleicher Last (WAL-Menge, Syncs, Checkpoint an derselben Stelle).
- Das stützt die Vermutung aus Aufgabe 61 (Aufräumarbeit der SSD bei wenig freien Blöcken), belegt sie aber nicht: Zwischen 61 und 62 änderten sich Trim, freier Platz (14 → 39 GB) und Tageszeit zugleich.
- **Restrisiko für den Probelauf:** Die Platte ist nicht staufrei. Eine schwache Episode (27–35 ms je Flush, 7 s) in der Aufwärmphase und ein 5-s-Abschnitt mit rund 1 s je Vorgang in `pg_test_fsync` vorher zeigen, dass das Verhalten seltener und schwächer, aber nicht verschwunden ist. Fällt im Probelauf eine Episode wie heute in die Aufwärmphase, reißt `db.lock_wait` p95 wie heute, weil der Sampler die Aufwärmphase mitzählt. Das ist eine Eigenschaft des Messwerkzeugs, keine Aussage über den Code; ob das so gewollt ist, regelt ADR 0002 und bleibt hier unverändert.
- Nach E-G3-13 folgt damit der Probelauf (Aufgabe 48 Wdh.). Er wurde nicht gestartet. Die Vorlage „Platz schaffen“ ist nicht nötig; keine Liste, nichts gelöscht.

## Volumes und Ablage

- An `protrack-perf-runtime-b` wurde nichts geändert außer `pg_stat_statements` an und wieder aus und den Schreibspuren des Laufs. `protrack-perf-baseline` und `protrack-perf-runtime-a` wurden nicht berührt.
- `results/2026-12-14/` enthält die Messdatei des Laufs; sie ist keine Messreihe im Sinne von ADR 0002.
- Das Image `postgres:18.7` bleibt für den Probelauf auf testbox liegen.
