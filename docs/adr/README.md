# Architekturentscheidungen (ADR)

Dateiname: `docs/adr/NNNN-titel-in-kleinbuchstaben.md`, vierstellige Nummer. Kopf jeder Datei:

```markdown
# ADR NNNN: Titel

- Status: vorgeschlagen | angenommen | ersetzt durch NNNN
- Datum: JJJJ-MM-TT
- Aufgabe: S0-x
- Geprüft von: (Name des menschlichen Prüfers; bei ADR 0001, 0002, 0003 und 0005 der Auftraggeber oder die von ihm benannte Person)

## Kontext
## Entscheidung
## Belege
## Folgen
```

Feste Zuordnung:

| Nummer | Datei | Aufgabe | Inhalt | Geschrieben in |
|---|---|---|---|---|
| 0001 | `0001-versionskombination.md` | S0-1 | Getragene Kombination aus Flowable, Spring Boot, JDK, PostgreSQL; Ergebnis des Rauchtests; Tabelle „Bewusste Abweichungen von der neuesten Version" mit den Ergebnissen der Gegenproben; Entscheidungen JdbcClient, i18next, SPDX-Kennung; Abbruchregel | Aufgabe 3 |
| 0002 | `0002-schwellen-und-lastbudgets.md` | S0-5 | Schwellen zu Bedingung (1) und (2) aus 5.5; Zählregel zu Bedingung (3) mit der Antwort des Auftraggebers zu E2 in der festen Zeile `Antwort des Auftraggebers zu E2: (a)` oder `(b)`; Budgets je Kernoperation (95. und 99. Perzentil), Sperrwartezeit, Rückstand der Outbox; datiert vor der Vergleichsmessung | Aufgabe 15 |
| 0003 | `0003-workflow-laufzeit.md` | S0-6b | Entscheidung A oder B mit den drei Bedingungen aus 5.5 und den Messdateien als Beleg (Gate G1) | Aufgabe 17 |
| 0004 | `0004-netzlimit.md` | S0-8 | Netzlimit je Projekt für die synchrone Rechnung (Gate G2) | Aufgabe 31 |
| 0005 | `0005-gantt-schwelle-bedienbar.md` | S0-9 | Schwelle für „bedienbar" bei 5 000 Arbeitspaketen (Scrollen, Ziehen, erste Darstellung); datiert vor dem Spike | Aufgabe 35 |
| 0006 | `0006-gantt-bibliothek.md` | S0-9 | Ergebnis des Spikes gegen ADR 0005; SVAR-MIT-Kern bleibt oder wird ersetzt | Aufgabe 38 |
| 0008 | `0008-status-key-kopie-im-board.md` | S0-4 | Umbau E-1a nach Tor 3: `project_id` in `work_item_agile` und `work_item_workflow` (zusammengesetzter Fremdschlüssel), `status_key` als synchron gepflegte Kopie in `work_item_agile` (einzige Ausnahme vom Tabellenbesitz, Ablauf mit S1-6b), Indizes, `_v2`-Views, Parallel-Worker aus, `board.load` ohne vorbereitete Anweisung | Aufgabe 53 (Plan `2026-12-12-g3-umbau-e1a.md`) |
