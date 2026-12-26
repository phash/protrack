# Stufe 1: Ist-Aufwand

| Aufgabe | Paket | Personentage | Abgeschlossen am |
|---|---|---|---|
| 0 bis 9 (Entwurf, Plan, Konzept-Nachtrag, Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-18-s1-1a-konten-anmeldung.md`) | S1-1a | 0.98 | 2026-12-18 |
| Prüfzeit des Auftraggebers für S1-1a | Prüfung | offen | offen |
| 0 bis 8 (Entwurf, Plan, Bau, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-19-s1-1b-projekte-rechte.md`) | S1-1b | 0.30 | 2026-12-19 |
| Prüfzeit des Auftraggebers für S1-1b | Prüfung | offen | offen |
| 1 bis 9 (Plan, Konzept-Nachtrag, Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-25-s1-2a-arbeitspakete.md`) | S1-2a | 0.49 | 2026-12-25 |
| Prüfzeit des Auftraggebers für S1-2a | Prüfung | offen | offen |
| 1 bis 7 (Plan, Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-25-s1-2b-freie-felder.md`) | S1-2b | 0.49 | 2026-12-25 |
| Prüfzeit des Auftraggebers für S1-2b | Prüfung | offen | offen |
| 1 bis 6 (Plan, Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-25-s1-3-workflows.md`) | S1-3 | 0.44 | 2026-12-26 |
| Prüfzeit des Auftraggebers für S1-3 | Prüfung | offen | offen |
| 1 bis 6 (Entwurf, Plan, Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-26-s1-5-abfragen.md`) | S1-5 | 0.75 | 2026-12-26 |
| Prüfzeit des Auftraggebers für S1-5 | Prüfung | offen | offen |
| Teil 1, 1 bis 10 (Bau, Prüfungen, Gesamtlauf, Rauchtest und Nachweise; Plan `docs/superpowers/plans/2026-12-26-s1-7-teil-1-tokens.md`) | S1-7 | 1.77 | 2026-12-26 |
| Prüfzeit des Auftraggebers für S1-7 Teil 1 | Prüfung | offen | offen |

Personentage sind die Laufzeit des KI-Agenten in Stunden geteilt durch 8; die Prüfzeit des Auftraggebers steht nach G5 in einer eigenen Zeile mit dem Paket „Prüfung“ und wird nach seiner Prüfung eingetragen, nicht geschätzt.

Die KI-Laufzeit von S1-1a ist aus den Zeitstempeln der Commits gerechnet: vom Entwurf (`d3786fa`, 2026-12-18 16:07) bis zum Commit „docs: S1-1a abgeschlossen“ (2026-12-18 23:57), also 7 Stunden 50 Minuten (7,83 ÷ 8 ≈ 0,98). Das ist die Spanne von Anfang bis Ende ohne Abzug: Sie enthält Wartezeit in der Warteschlange der testbox, die Läufe selbst und die Lücke zwischen Plan und Konzept-Nachtrag (19:05 bis 21:05), in der kein Commit entstand. Der Wert ist deshalb eine obere Grenze und nicht unmittelbar mit den Werten der Stufe 0 vergleichbar, die nur die aktive Arbeitszeit zählen.

Die KI-Laufzeit von S1-1b ist ebenso aus den Zeitstempeln der Commits gerechnet: vom Entwurf (`e52f380`, 2026-12-19 18:10) bis zum Commit „docs: S1-1b abgeschlossen“ (2026-12-19 20:32), also 2 Stunden 22 Minuten (2,37 ÷ 8 ≈ 0,30). Auch das ist die Spanne von Anfang bis Ende ohne Abzug, mit Wartezeit in der Warteschlange der testbox; die Berechnung ist wie bei S1-1a und deshalb mit ihr vergleichbar, nicht mit den Werten der Stufe 0.

Die KI-Laufzeit von S1-2a ist aus Zeitstempeln am 2026-12-25 gerechnet: von 01:59 (Commit des Plans) bis 02:53 und von 13:04 bis zum Abschluss der Nachweise um 16:04, zusammen 3 Stunden 54 Minuten (3,9 ÷ 8 ≈ 0,49). Die Pause dazwischen zählt nicht mit; in ihr wartete die Arbeit nach einem Bedienfehler auf der testbox auf eine Entscheidung. Der Entwurf vom 2026-12-20 und die letzten Prüfläufe vor dem Merge sind nicht enthalten. Mehrere Agenten arbeiteten gleichzeitig, gezählt ist die Uhrzeit, nicht die Summe der Agenten; Wartezeit in der Warteschlange der testbox ist enthalten.

Die KI-Laufzeit von S1-2b ist ebenso gerechnet: vom Commit des Plans (`64efe21`, 2026-12-25 17:10) bis zum Abschluss der Nachweise um 21:05, also 3 Stunden 55 Minuten (3,92 ÷ 8 ≈ 0,49). Der Entwurf und die letzten Prüfläufe vor dem Merge sind nicht enthalten. Auch hier arbeiteten mehrere Agenten gleichzeitig; gezählt ist die Uhrzeit, einschließlich Wartezeit auf der testbox.

Die KI-Laufzeit von S1-3 ist ebenso gerechnet: vom Commit des Plans (`d0f6a6d`, 2026-12-25 21:18) bis zum Abschluss der Nachweise am 2026-12-26 um 00:50, also 3 Stunden 32 Minuten (3,53 ÷ 8 ≈ 0,44). Der Entwurf und die letzten Prüfläufe vor dem Merge sind nicht enthalten. Auch hier arbeiteten mehrere Agenten gleichzeitig; gezählt ist die Uhrzeit, einschließlich Wartezeit auf der testbox.

Die KI-Laufzeit von S1-5 ist ebenso gerechnet: vom Commit des Plans (`a00e6eb`, 2026-12-26 00:59) bis zum Abschluss der Nachweise um 06:58, also 5 Stunden 59 Minuten (5,98 ÷ 8 ≈ 0,75). Der Entwurf und die letzten Prüfläufe vor dem Merge sind nicht enthalten. Auch hier arbeiteten mehrere Agenten gleichzeitig; gezählt ist die Uhrzeit, einschließlich Wartezeit auf der testbox. S1-5 ist nach S1-1a und S1-1b das dritte Paket, an dem die Wirkung der KI auf Routinearbeit gemessen wird (Roadmap Abschnitt 2); die Auswertung folgt mit der zweiten Kalibrierung nach Stufe 1 und braucht die Prüfzeit.

Die KI-Laufzeit von S1-7 Teil 1 ist ebenso gerechnet: vom Commit des Plans (`6068e75`, 2026-12-26 07:21) bis zum Abschluss der Nachweise um 21:29, also 14 Stunden 8 Minuten (14,13 ÷ 8 ≈ 1,77). Der Entwurf und die letzten Prüfläufe vor dem Merge sind nicht enthalten. Auch hier arbeiteten mehrere Agenten gleichzeitig; gezählt ist die Uhrzeit, einschließlich Wartezeit auf der testbox. Teil 2 bekommt eine eigene Zeile.
