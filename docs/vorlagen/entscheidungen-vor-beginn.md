# Entscheidungen des Auftraggebers vor Beginn

Die Felder „Antwort", „Datum" und „Name" füllt der Auftraggeber; ein KI-Agent füllt sie nicht. Eine Aufgabe, die an einer offenen Zeile hängt, beginnt nicht.

| Nr. | Entscheidung | Vorschlag des Plans | Sperrt | Antwort | Datum | Name |
|---|---|---|---|---|---|---|
| E1 | Besetzung von Stufe 0 und wer prüft (Roadmap, Abschnitt 9) | höchstens drei Personen | Aufgabe 1 | KI-Agenten bauen, der Auftraggeber prüft jede Änderung und nimmt die ADR an (Zusage im Chat, eingetragen durch Claude) | 2026-12-06 | MR (Auftraggeber) |
| E2 | Zählweise von Bedingung (3) aus 5.5 und damit der voraussichtliche Ausgang von G1 (Vorlage unten) | Antwort (b) oder (c) | Annahme von ADR 0002 (Aufgabe 15) | (b) (Zusage im Chat, eingetragen durch Claude) | 2026-12-06 | MR (Auftraggeber) |
| E3 | Reihenfolge von Budget und Messung: Basismessung, dann ADR, Budgets nach Bedienung und nicht nach Messwert (Roadmap, Abschnitt 9; Messregel 4) | wie Roadmap | Aufgabe 15 | wie Roadmap (Zusage im Chat, eingetragen durch Claude) | 2026-12-07 | MR (Auftraggeber) |
| E4 | Budgetzahlen und Schwellen zu (1) und (2) in ADR 0002 | Zahlen aus Aufgabe 15 | Annahme von ADR 0002; Aufgaben 16 und 31 | Zahlen wie vorgeschlagen; engine.tables.rows bewusst 3 500 000 (Zusage im Chat, eingetragen durch Claude) | 2026-12-08 | MR (Auftraggeber) |
| E5 | Schwellen für „bedienbar" in ADR 0005 | Zahlen aus Aufgabe 35 | Aufgabe 37 | angenommen mit allen Empfehlungen (Zusage im Chat, eingetragen durch Claude) | 2026-12-08 | MR (Auftraggeber) |
| E6 | Abweichungen von der neuesten Version, darunter TypeScript 6.0.3 statt 7.0.2 und Kotlin 2.4.21 statt 2.5.0 | Tabelle „Bewusste Abweichungen" | Annahme von ADR 0001 (Aufgabe 3); Aufgabe 7 | wie Tabelle „Bewusste Abweichungen“; BOM-Versionen bleiben, Kotlin 2.4.21 (ADR 0001 angenommen) (Zusage im Chat, eingetragen durch Claude) | 2026-12-06 | MR (Auftraggeber) |
| E7 | SPDX-Kennung `AGPL-3.0-only`; `JdbcClient` statt jOOQ; i18next | wie Plan | Annahme von ADR 0001 | ja, wie Plan (Zusage im Chat, eingetragen durch Claude) | 2026-12-06 | MR (Auftraggeber) |
| E8 | Auftraggeber und prüfende Stelle der Lizenzprüfung bpmn-js | – | Aufgabe 39, Schritt „Beauftragen" |  |  |  |
| E9 | Dürfen Aufgaben beginnen, bevor das Vorgängerpaket der Roadmap abgeschlossen ist? Betroffen: 28 bis 30 vor ADR 0002 (S0-8 nach S0-5); 11 vor Aufgabe 10 (S0-4 nach S0-2); 18, 25 und 32 vor Aufgabe 6 (S0-6a, S0-7, S0-3 nach S0-1) | ja; jede dieser Aufgaben hängt technisch nur an den Aufgaben ihrer Zeile in der Aufgabenübersicht | nichts; ohne Zusage beginnen 28 bis 30 erst nach Aufgabe 15, 11 erst nach Aufgabe 10 und 18, 25, 32 erst nach Aufgabe 6 | ja (Zusage im Chat, eingetragen durch Claude) | 2026-12-06 | MR (Auftraggeber) |
| E10 | Braucht 1.0 Verknüpfungen (`and`, `or`, `not`) in Bedingungen? Die Positivliste in 5.2 nennt sie nicht. | Stufe 0 lehnt sie ab | nichts in Stufe 0; S1-3 |  |  |  |

ADR 0001, 0002, 0003 und 0005 nimmt der Auftraggeber an oder eine Person, die er in E1 dafür benennt; ihr Name steht in „Geprüft von".
