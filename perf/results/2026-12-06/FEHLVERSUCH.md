# Basismessung 2026-12-06: Fehlversuch

Grund: Die Messung misst vor allem die Sättigung des Verbindungspools, nicht die Datenbank. Hikari lief mit dem Standard von 10 Verbindungen gegen 25 virtuelle Benutzer (S) und 100 (M); der `LockWaitSampler` hielt eine davon für die ganze Messung.

Entscheidung des Auftraggebers am 2026-12-07 im Chat: „Pool fixen, neu messen". Die zwölf Messdateien und die drei Protokolle in diesem Ordner bleiben unverändert im Repository (Messregel 3). `BaselineCompletenessTest` lässt diesen Ordner aus, weil diese Datei darin liegt.

Befund:

- Das 95. Perzentil liegt bei 10 bis 50 Sekunden. Auf M endet etwa jede elfte Operation mit einem Fehler, im Protokoll `baseline-measure-M.txt` als `Connection is not available` beziehungsweise `Failed to obtain JDBC Connection`.
- Das Minimum von `board.load` und `gantt.load` liegt auf S schon bei 6,7 bis 7,7 Sekunden. Einzeln, ohne Last, dauert `board.load` auf S 0,68 Sekunden und `gantt.load` 0,18 plus 0,13 Sekunden (`../2026-12-07/logs/explain-baseline.txt`). Die Statistik war aktuell; der Generator führt nach dem Laden `ANALYZE` aus. Das Minimum unter Last ergibt sich daraus, dass sich bis zu 10 Abfragen eine CPU teilen.
- Gemessen ist Commit `2f94288`, also vor `67a3cfa` (eigener Zufallsstrom je virtuellem Benutzer).

Behebung auf `spur/b3`: Poolgröße je Hardwareprofil (S 30, M 105) und `max_connections` (S 100, M 150) in `HardwareProfile`, in den Compose-Dateien und in `environment` jeder Messdatei; der Sampler öffnet seine Verbindung außerhalb des Pools; Teilindex `work_item_schedule_scheduled_idx` für `gantt.load`. Die neue Basismessung liegt in einem eigenen Ordner und stammt aus einem einzigen Commit.
