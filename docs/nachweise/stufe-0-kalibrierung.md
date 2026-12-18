# Kalibrierung nach Stufe 0

Erste Kalibrierung nach Roadmap, Abschnitt 2: Vergleich des Ist-Aufwands der Stufe 0 mit der Schätzung und neu gerechnete Spannen der Stufen 1 bis 4. Grundlage für den Zeitrahmen (Gate G5, Vorlage `docs/vorlagen/g5-zeitrahmen.md`). Stand der Eingänge: `docs/nachweise/stufe-0-ist-aufwand.md` mit allen Zeilen bis zum 2026-12-14 (ohne die Zeile dieser Aufgabe), `docs/nachweise/stufe-0-nachweisbericht.md` unverändert, Entscheidung E-G3-16 vom 2026-12-14, Entscheidungen E-AG-1 bis E-AG-4 vom 2026-12-15 (nur Spanne der Stufe 1).

Das Dokument ist vorläufig: G3 ist zurückgestellt (Abschnitt „Ausgang der Gates G1 bis G3"), und der menschliche Prüfaufwand ist in der Ist-Aufwand-Datei nicht erfasst (Abschnitt „Rechenregel", Anwendung).

## Ist-Aufwand je Paket

Ist ist die Summe der Personentage aller Zeilen der Ist-Aufwand-Datei mit diesem Paket, geteilt durch 5. Zwei Zeilen tragen zwei Pakete; ihr Wert ist hälftig verteilt (Abschnitt „Rechenregel", Anwendung). Die Schätzung ist die Größenklasse mit Zuschlag, auf eine Nachkommastelle gerundet; Lage vergleicht den ungerundeten Ist-Wert mit den ungerundeten Grenzen.

| Paket | Klasse | Ist (PW) | Schätzung (PW) | Lage |
|---|---|---|---|---|
| S0-1 | K | 0,0 | 1,2–2,5 | unter |
| S0-2 | M | 0,1 | 2,3–6,3 | unter |
| S0-3 | K | 0,0 | 1,2–2,5 | unter |
| S0-4 | M | 0,4 | 2,3–6,3 | unter |
| S0-5 | K | 0,0 | 1,2–2,5 | unter |
| S0-6a | M | 0,0 | 2,3–6,3 | unter |
| S0-6b | M | 0,1 | 2,3–6,3 | unter |
| S0-7 | K | 0,0 | 1,2–2,5 | unter |
| S0-8 | M | 0,0 | 2,3–6,3 | unter |
| S0-9 | K | 0,1 | 1,2–2,5 | unter |

Herkunft der Werte je Paket, in Personentagen (PT). „Davon G3-Nacharbeit" sind die Zeilen der Aufgaben ab 41 und die Zeilen zu Entscheidungen E-G3-* (Pläne `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md` und `docs/superpowers/plans/2026-12-12-g3-umbau-e1a.md`). Die Spalte Prüfzeit ist leer, weil die Ist-Aufwand-Datei keine Prüfzeit enthält.

| Paket | Zeilen der Ist-Aufwand-Datei | Agentenlaufzeit (PT) | davon G3-Nacharbeit (PT) | Prüfzeit (PT) | Ist (PW) ungerundet |
|---|---|---|---|---|---|
| S0-1 | 1 bis 6 | 0,08 | 0 | nicht erfasst | 0,016 |
| S0-2 | 7 bis 10; 45, 46, 54 bis 57, 60 | 0,62 | 0,57 | nicht erfasst | 0,124 |
| S0-3 | 32 bis 34 | 0,03 | 0 | nicht erfasst | 0,006 |
| S0-4 | 11 bis 14 (zwei Zeilen zu 14); 41 (hälftig), 42 bis 44, 47 (zwei Zeilen), 48, 48 Wdh., E-1a-Analyse mit 52, Gegenprüfung spur/k1, 58 bis 62 (zwei Zeilen zu 60), E-G3-9, E-G3-14 bis E-G3-16 | 2,185 | 1,925 | nicht erfasst | 0,437 |
| S0-5 | 15 (zwei Zeilen) | 0,08 | 0 | nicht erfasst | 0,016 |
| S0-6a | 18 bis 24, Nachtrag 23 | 0,18 | 0 | nicht erfasst | 0,036 |
| S0-6b | 16 (zwei Zeilen), 17, Prüfzeile 31/16/17 (hälftig); 41 (hälftig), 53 | 0,275 | 0,025 | nicht erfasst | 0,055 |
| S0-7 | 25 bis 27 | 0,05 | 0 | nicht erfasst | 0,010 |
| S0-8 | 28 bis 31 (drei Zeilen zu 31), Prüfzeile 31/16/17 (hälftig) | 0,17 | 0 | nicht erfasst | 0,034 |
| S0-9 | 35 bis 38 (mehrere Zeilen zu 35, 37 und 38) | 0,29 | 0 | nicht erfasst | 0,058 |
| Summe S0-1 bis S0-9 | | 3,96 | 2,52 | nicht erfasst | 0,792 |

S0-10 (Aufgabe 39, Lizenzprüfung bpmn-js) trägt 0,01 PT (0,002 PW) und ist wie in der Roadmap nicht in der Summe gerechnet. Aufgabe 40, diese Kalibrierung, trägt eine eigene Zeile in der Ist-Aufwand-Datei und ist ebenfalls nicht eingerechnet.

Summe S0-1 bis S0-9: 3,96 PT = 0,792 PW, gerundet 0,8 PW, gegen die Schätzung der Stufe 0 von 17–44 PW. Davon entfallen 2,52 PT = 0,504 PW (64 %) auf die G3-Nacharbeit; ohne sie sind es 1,44 PT = 0,288 PW. Die G3-Nacharbeit trägt 1,925 der 2,185 PT von S0-4 (88 %) und 0,57 der 0,62 PT von S0-2 (92 %). Alle Zahlen sind Laufzeit des KI-Agenten; der menschliche Prüfaufwand fehlt.

## Vergleich mit der Schätzung

| Gruppe | Pakete | Summe Ist (PW) | Summe der Mitten (PW) | r | davon G3-Nacharbeit (PW) | r ohne G3-Nacharbeit |
|---|---|---|---|---|---|---|
| Routine | S0-2, S0-3 | 0,1 (0,130) | 6,1 (4,275 + 1,825) | 0,02 (0,130 ÷ 6,1 = 0,0213) | 0,1 (0,114) | 0,00 (0,016 ÷ 6,1 = 0,0026) |
| Nicht-Routine | S0-1, S0-4, S0-5, S0-6a, S0-6b, S0-7, S0-8, S0-9 | 0,7 (0,662) | 24,4 (4 × 1,825 + 4 × 4,275) | 0,03 (0,662 ÷ 24,4 = 0,0271) | 0,4 (0,390) | 0,01 (0,272 ÷ 24,4 = 0,0111) |

Gerechnet ist `r` mit den ungerundeten Summen (in Klammern); die Spalten „ohne G3-Nacharbeit" dienen nur der Einordnung und gehen in keine Spanne ein.

Beide Gruppen liegen bei 2 bis 3 % der Mitte; jedes Paket liegt unter der unteren Grenze seiner Klasse. In der Gruppe Routine trägt S0-2 fast den ganzen Ist-Aufwand, und davon stammen 92 % aus dem Umbau der Lesewege und des Schemas in der G3-Nacharbeit. In der Gruppe Nicht-Routine trägt S0-4 rund zwei Drittel (0,437 von 0,662 PW), davon 88 % G3-Nacharbeit; ohne sie sind S0-6b, S0-9 und S0-4 mit je 0,05 bis 0,06 PW die größten Pakete.

## Rechenregel

Festlegungen des Ausführungsplans (`docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md`, Aufgabe 40), wörtlich:

- **Einheit:** 5 Personentage sind 1 PW. Zahlen mit einer Nachkommastelle.
- **Herkunft der Personentage (Vorschlag, Entscheidung des Auftraggebers):** Welle 1 hat nur die Laufzeit des KI-Agenten erfasst (Globale Vorgaben, Ist-Aufwand). Vorschlag: Die Kalibrierung weist Agentenlaufzeit und menschlichen Prüfaufwand je Paket getrennt aus und rechnet `r` mit ihrer Summe. Grund: Die Roadmap setzt die menschliche Prüfung ohne Beschleunigung an (Abschnitt 2) und erwartet dort den Engpass (Abschnitt 6, Grund 3); ohne den Prüfaufwand wäre der Ist-Aufwand zu klein.
- **Schätzung je Paket:** Größenklasse der Roadmap mit Zuschlag, untere Grenze × 1,15, obere × 1,25. K: 1,15–2,5 PW, Mitte 1,825. M: 2,3–6,25 PW, Mitte 4,275. Gerechnet wird mit diesen Werten; die Tabelle zeigt sie auf eine Nachkommastelle gerundet (K 1,2–2,5; M 2,3–6,3). Pakete und Klassen: S0-1 K, S0-2 M, S0-3 K, S0-4 M, S0-5 K, S0-6a M, S0-6b M, S0-7 K, S0-8 M, S0-9 K. S0-10 und Aufgabe 40 werden genannt, aber nicht in die Summe gerechnet (die Roadmap rechnet S0-10 nicht ein). Stufe 0 gesamt: 17–44 PW.
- **Zwei Gruppen:** Routine (S0-2, S0-3) und Nicht-Routine (alle anderen). Je Gruppe das Verhältnis `r` = Summe Ist ÷ Summe der Mitten, auf zwei Nachkommastellen. Die Trennung folgt dem Satz der Roadmap, dass Stufe 0 wenig über die Wirkung der KI auf Routinearbeit sagt.
- **Neue Spanne je Stufe 1 bis 4:** untere Grenze = alte untere Grenze × kleineres `r`, auf ganze PW abgerundet; obere Grenze = alte obere Grenze × max(größeres `r`, 1), auf ganze PW aufgerundet. Die obere Grenze sinkt also nicht (Roadmap, Abschnitt 9: Spannen nicht verengen, bevor Ist-Werte vorliegen). Alte Spannen: Stufe 1 47–115, Stufe 2 28–64, Stufe 3 45–105, Stufe 4 36–84 PW.
- **Gates:** G1 mit Ausgang Variante B: 2 bis 5 PW Mehraufwand, verteilt auf S1-3, S4-1 und S4-3; im Dokument als eigene Zeile, hälftig auf Stufe 1 und Stufe 4 gerechnet. G2 ungünstig: unbeziffert, als Hinweis zu S2-1 und S2-3 („am oberen Rand oder darüber"). G3 verletzt: Stufe 0 ist nicht abgeschlossen; die Kalibrierung nennt den Stand als vorläufig, und der Auftraggeber entscheidet zuerst nach Roadmap Abschnitt 5.
- **Kalenderspannen:** je Stufe und Teamgröße (2, 3, 5 Personen) nach Roadmap Abschnitt 6: untere Aufwandsgrenze ÷ obere Kapazität, obere ÷ untere, nach außen auf ganze Wochen gerundet, mindestens die Untergrenze der längsten Kette. Kapazitäten und Untergrenzen werden unverändert aus der Roadmap übernommen.
- Die Kalibrierung ändert weder Roadmap noch Konzept. Sie ist eine Vorlage.

Anwendung in diesem Dokument:

- **Herkunft der Personentage:** Der Auftraggeber hat vor der Kalibrierung keine andere Messgröße festgelegt (Roadmap, Abschnitt 9, „Messgröße des Ist-Aufwands"). Die Ist-Aufwand-Datei enthält nur die Laufzeit des KI-Agenten; ein Prüfaufwand ist für keine Zeile nachgetragen. Die Tabelle „Herkunft der Werte je Paket" weist beide Größen getrennt aus, die Prüfzeit als „nicht erfasst". `r` ist deshalb mit der Agentenlaufzeit allein gerechnet, nicht mit der vorgeschlagenen Summe; ein Prüfaufwand von null ist damit nicht behauptet. Trägt der Auftraggeber die Prüfzeit nach, sind Ist, `r`, Spannen und Kalenderspannen mit der Summe neu zu rechnen.
- **Zeilen mit zwei Paketen:** Zeile 41 (`S0-4/S0-6b`, 0,03 PT) und die Prüfzeile zu 31, 16 und 17 (`S0-8, S0-6b`, 0,1 PT) sind hälftig auf ihre beiden Pakete verteilt. Die Ist-Aufwand-Datei nennt keine andere Aufteilung.
- **G3-Nacharbeit:** Ihre Zeilen tragen das Paket, an dem gearbeitet wurde (S0-4, S0-2, S0-6b), und zählen dort voll mit. Sie sind Ist-Aufwand der Stufe 0; ausgewiesen ist ihr Anteil, abgezogen wird er nicht.
- **G3:** Statt „verletzt" mit Entscheidung nach Roadmap Abschnitt 5 gilt seit dem 2026-12-14 Entscheidung E-G3-16 (Abschnitt „Ausgang der Gates G1 bis G3").
- **Agenten-API:** Seit den Entscheidungen E-AG-1 bis E-AG-4 (2026-12-15) ist die alte Spanne der Stufe 1 48–118 statt 47–115 PW (Roadmap Abschnitt 6, neues Paket S1-13). Neue Spanne, Summen und Kalenderspannen der Stufe 1 sind nach denselben Regeln neu gerechnet; die Kalenderspannen „alt“ sind die der Roadmap mit S1-13.
- **Rundung von `r`:** Die neuen Spannen rechnen mit `r` auf zwei Nachkommastellen (0,02 und 0,03).

## Neue Spannen der Stufen 1 bis 4

Kleineres `r` = 0,02 (Routine), größeres `r` = 0,03 (Nicht-Routine); max(0,03; 1) = 1.

| Stufe | Spanne alt (PW) | Spanne neu (PW) | Rechnung |
|---|---|---|---|
| Stufe 1 | 48–118 | 0–118 | 48 × 0,02 = 0,96, abgerundet 0; 118 × 1 = 118, aufgerundet 118 |
| Stufe 2 | 28–64 | 0–64 | 28 × 0,02 = 0,56, abgerundet 0; 64 × 1 = 64, aufgerundet 64 |
| Stufe 3 | 45–105 | 0–105 | 45 × 0,02 = 0,90, abgerundet 0; 105 × 1 = 105, aufgerundet 105 |
| Stufe 4 | 36–84 | 0–84 | 36 × 0,02 = 0,72, abgerundet 0; 84 × 1 = 84, aufgerundet 84 |
| G1 Variante B (Mehraufwand) | nicht enthalten | 2–5 | Roadmap Abschnitt 5 und 6; hälftig: Stufe 1 und Stufe 4 je 1–2,5 |
| Summe Stufen 1 bis 4 | 157–371 | 2–376 | alt: 48 + 28 + 45 + 36 = 157, 118 + 64 + 105 + 84 = 371; neu: 0 + 2 = 2, 371 + 5 = 376 |

Die oberen Grenzen bleiben nach der Rechenregel unverändert. Die unteren Grenzen fallen auf null, weil `r` weit unter eins liegt; die Roadmap hat das für einen Vergleich nur mit der Laufzeit des KI-Agenten vorausgesagt (Abschnitt 2, „Ist-Aufwand aus Stufe 0").

## Ausgang der Gates G1 bis G3

**G1 Laufzeit.** Nachweisbericht: `Ergebnis G1: Variante B`. Beleg: ADR 0003 (`docs/adr/0003-workflow-laufzeit.md`, angenommen). Folge nach den Festlegungen: Mehraufwand 2 bis 5 PW, verteilt auf S1-3, S4-1 und S4-3; als eigene Zeile in den neuen Spannen und hälftig auf Stufe 1 und Stufe 4 gerechnet (je 1–2,5 PW). In den Kalenderspannen ist dieser Anteil den Stufen 1 und 4 zugeschlagen.

**G2 Netzlimit.** Nachweisbericht: `Ergebnis G2: günstig` (Netzlimit 5 000 Aufgaben). Beleg: ADR 0004 (`docs/adr/0004-netzlimit.md`, angenommen). Folge: keine. Der Hinweis zu S2-1 und S2-3 („am oberen Rand oder darüber") gilt nur bei ungünstigem Ausgang und entfällt.

**G3 Lastbudgets.** Nachweisbericht: `Ergebnis G3: verletzt` (Messreihe 2026-12-07 und 2026-12-08). Beleg: ADR 0002 (`docs/adr/0002-schwellen-und-lastbudgets.md`) mit den Nachträgen bis zum 2026-12-14, dazu ADR 0008 aus der Nacharbeit. Stand: zurückgestellt (E-G3-16). Der Auftraggeber hat am 2026-12-14 nach Roadmap Abschnitt 5 entschieden: Probelauf, die Aufgaben 49 bis 51 des Plans `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md` und Tor 3 sind auf einen größeren Messrechner verschoben; bis zur Nachholung sind die Budgets aus ADR 0002 kein Freigabekriterium der Stufen, und die Roadmap geht ohne Performance-Gates weiter. G3 gilt als zurückgestellt, nicht als gehalten (`docs/vorlagen/entscheidungen-vor-beginn.md`, Zeile E-G3-16; Nachtrag am Ende von ADR 0002; Roadmap Abschnitt 9). Folge für die Spannen: Die Kalibrierung ist in Bezug auf G3 vorläufig. Fällt G3 bei der Nachholung ungünstig aus, kann weitere Nacharbeit an Schema und Leseviews folgen; dieser Mehraufwand ist nicht beziffert und in keiner Spanne enthalten.

## Kalenderspannen

Rechnung nach Roadmap Abschnitt 6: untere Aufwandsgrenze ÷ obere Kapazität, obere Aufwandsgrenze ÷ untere Kapazität, nach außen auf ganze Wochen gerundet, je Grenze mindestens die Untergrenze der längsten Kette. Kapazitäten (PW je Woche): 2 Personen 1,6–1,9; 3 Personen 2,2–2,7; 5 Personen in Stufe 1 und 4 2,8–3,6, in Stufe 2 und 3 3,0–4,0. Untergrenzen der Ketten in Wochen: Stufe 1 15–30, Stufe 2 13–27, Stufe 3 11–23, Stufe 4 16–35. Alt sind die Werte der Roadmap. Neu rechnet mit den neuen Spannen; in Stufe 1 und 4 ist die Hälfte des Mehraufwands aus G1 zugeschlagen (Stufe 1 1–120,5 PW, Stufe 4 1–86,5 PW, Stufe 2 0–64 PW, Stufe 3 0–105 PW).

| Stufe | 2 Personen alt | 2 Personen neu | 3 Personen alt | 3 Personen neu | 5 Personen alt | 5 Personen neu |
|---|---|---|---|---|---|---|
| Stufe 1 | 25–74 | 15–76 | 17–54 | 15–55 | 15–43 | 15–44 |
| Stufe 2 | 14–40 | 13–40 | 13–30 | 13–30 | 13–27 | 13–27 |
| Stufe 3 | 23–66 | 11–66 | 16–48 | 11–48 | 11–35 | 11–35 |
| Stufe 4 | 18–53 | 16–55 | 16–39 | 16–40 | 16–35 | 16–35 |
| Summe Stufen 1 bis 4 | 80–233 | 55–237 | 62–171 | 55–173 | 55–140 | 55–141 |

Rechnung der neuen oberen Grenzen: 120,5 ÷ 1,6 = 75,3 → 76; 64 ÷ 1,6 = 40,0 → 40; 105 ÷ 1,6 = 65,6 → 66; 86,5 ÷ 1,6 = 54,1 → 55; 120,5 ÷ 2,2 = 54,8 → 55; 64 ÷ 2,2 = 29,1 → 30; 105 ÷ 2,2 = 47,7 → 48; 86,5 ÷ 2,2 = 39,3 → 40; 120,5 ÷ 2,8 = 43,04 → 44; 64 ÷ 3,0 = 21,3 → 27 (Kette); 105 ÷ 3,0 = 35,0 → 35; 86,5 ÷ 2,8 = 30,9 → 35 (Kette). Die neuen unteren Grenzen ergeben aus dem Aufwand höchstens 0,5 Wochen (1 ÷ 1,9); überall bindet die Untergrenze der Kette. Wartezeiten an Gates, auf die juristische Prüfung und auf die Nachholung von G3 sind wie in der Roadmap nicht enthalten.

## Grenzen der Messung

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-07; das Docker-Volume der Messdatenbank liegt unter `/var/lib/docker` auf diesem Datenträger). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.

## Grenzen der Kalibrierung

Stufe 0 besteht überwiegend aus Messungen, Spikes und Entscheidungen; Routinearbeit sind nur S0-2 und S0-3. Die Wirkung der KI auf Routinearbeit wird an S1-1a, S1-1b und S1-5 gemessen; die zweite Kalibrierung nach Stufe 1 löst die Überprüfung des Rahmens aus (Roadmap, Abschnitte 2 und 9). Ein Anteil für Korrekturen aus der Eigennutzung ist nicht eingerechnet.

Der Ist-Aufwand enthält nur die Laufzeit des KI-Agenten. Die Größenklassen enthalten die menschliche Prüfung jeder Änderung ohne Beschleunigung (Roadmap, Abschnitt 2); `r` misst deshalb nicht dasselbe wie die Schätzung, und die unteren Grenzen von null sind keine belastbare Aussage über den möglichen Aufwand. Wartezeiten auf Messläufe und Prüfer zählen im Ist-Aufwand nicht mit. Knapp zwei Drittel des Ist-Aufwands stammen aus der G3-Nacharbeit; G3 selbst ist offen, und die Nachholung auf einem größeren Messrechner ist weder geschätzt noch eingerechnet.

## Nachtrag 2026-12-18: Messgröße nach G5

Der Auftraggeber hat mit G5 festgelegt: Gemessen wird die Laufzeit des KI-Agenten plus seine Prüfzeit (`docs/vorlagen/g5-zeitrahmen.md`). Für Stufe 0 ist die Prüfzeit mit rund 10 Stunden = 1,25 PT insgesamt nachgeschätzt, ohne Aufteilung auf Pakete (`docs/nachweise/stufe-0-ist-aufwand.md`).

- **Aufteilung (Festlegung durch Claude):** Die 1,25 PT sind im Verhältnis der Agentenlaufzeit auf die Pakete verteilt. Faktor: (3,96 + 1,25) ÷ 3,96 = 1,316.
- **Ist Stufe 0:** 5,21 PT = 1,04 PW gegen 17–44 PW.
- **`r` neu:** Routine 0,130 × 1,316 = 0,171 PW ÷ 6,1 = 0,028, gerundet 0,03; Nicht-Routine 0,662 × 1,316 = 0,871 PW ÷ 24,4 = 0,036, gerundet 0,04.
- **Neue Spannen** nach derselben Rechenregel (untere Grenze × kleineres `r`, abgerundet; obere Grenze × max(größeres `r`, 1)): Stufe 1 48 × 0,03 = 1,44 → 1–118; Stufe 2 28 × 0,03 = 0,84 → 0–64; Stufe 3 45 × 0,03 = 1,35 → 1–105; Stufe 4 36 × 0,03 = 1,08 → 1–84; mit G1 (2–5) zusammen 5–376 PW.
- **Kalenderspannen:** unverändert; die unteren Grenzen setzt weiter die längste Kette.
- **Einordnung:** Die Prüfzeit hebt die unteren Grenzen kaum. Im Modell „KI baut, Auftraggeber prüft“ bestimmt die Prüfzeit das Tempo; die Hochrechnung in Prüfstunden steht in Roadmap Abschnitt 6 (Kapazitätsannahme). Belastbar wird sie mit den Prüfzeiten je Aufgabe aus Stufe 1 (zweite Kalibrierung).
