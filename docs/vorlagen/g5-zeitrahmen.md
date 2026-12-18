# Vorlage zu G5: Zeitrahmen und Teamgröße

Gate G5 (Roadmap, Abschnitt 5): Der Auftraggeber legt nach der ersten Kalibrierung einen Zeitrahmen fest. Vorbedingung ist, dass die Zuordnung der Konzeptteile ohne Stufe bestätigt und eingerechnet ist (B1). Die Felder „Bestätigt am", „Bestätigt von", die Felder unter „Zeitrahmen und Teamgröße" und unter „Stand" füllt der Auftraggeber; ein KI-Agent füllt sie nicht. Stufe 1 beginnt erst nach dem Commit mit diesen Einträgen.

## Kalibrierung

Grundlage ist `docs/nachweise/stufe-0-kalibrierung.md`. Sie ist vorläufig: G3 ist zurückgestellt, und der Ist-Aufwand enthält nur die Laufzeit des KI-Agenten, keinen menschlichen Prüfaufwand. Mit dieser Größe liegen beide Verhältnisse weit unter eins (Routine `r` = 0,02, Nicht-Routine `r` = 0,03); die unteren Grenzen fallen deshalb auf null, die oberen bleiben nach der Rechenregel unverändert.

Neue Spannen (PW):

| Stufe | Spanne alt (PW) | Spanne neu (PW) |
|---|---|---|
| Stufe 1 | 48–118 (mit S1-13, B8) | 0–118 |
| Stufe 2 | 28–64 | 0–64 |
| Stufe 3 | 45–105 | 0–105 |
| Stufe 4 | 36–84 | 0–84 |
| G1 Variante B (Mehraufwand, hälftig Stufe 1 und 4) | nicht enthalten | 2–5 |
| Summe Stufen 1 bis 4 | 157–371 | 2–376 |

Kalenderspannen in Wochen (neu mit dem halben Mehraufwand aus G1 in Stufe 1 und 4; die untere Grenze setzt überall die längste Kette):

| Stufe | 2 Personen alt | 2 Personen neu | 3 Personen alt | 3 Personen neu | 5 Personen alt | 5 Personen neu |
|---|---|---|---|---|---|---|
| Stufe 1 | 25–74 | 15–76 | 17–54 | 15–55 | 15–43 | 15–44 |
| Stufe 2 | 14–40 | 13–40 | 13–30 | 13–30 | 13–27 | 13–27 |
| Stufe 3 | 23–66 | 11–66 | 16–48 | 11–48 | 11–35 | 11–35 |
| Stufe 4 | 18–53 | 16–55 | 16–39 | 16–40 | 16–35 | 16–35 |
| Summe Stufen 1 bis 4 | 80–233 | 55–237 | 62–171 | 55–173 | 55–140 | 55–141 |

Ausgang der Gates:

- G1: `Ergebnis G1: Variante B` (ADR 0003); Mehraufwand 2 bis 5 PW auf S1-3, S4-1 und S4-3, oben eingerechnet.
- G2: `Ergebnis G2: günstig` (ADR 0004, Netzlimit 5 000 Aufgaben); keine Folge für die Spannen.
- G3: `Ergebnis G3: verletzt` (Messreihe 2026-12-07 und 2026-12-08); Stand: zurückgestellt (E-G3-16, 2026-12-14). Die Budgets aus ADR 0002 sind bis zur Nachholung auf einem größeren Messrechner kein Freigabekriterium; Mehrarbeit nach der Nachholung ist nicht beziffert und in keiner Spanne enthalten.

## Zu bestätigen vor G5

| Nr. | Punkt (Roadmap, Abschnitt 9) | Vorschlag der Roadmap | Bestätigt am | Bestätigt von |
|---|---|---|---|---|
| B1 | Zuordnung der Konzeptteile ohne Stufe (Vorbedingung von G5) | Zuordnung wie in Roadmap Abschnitt 9, „Konzeptteile ohne Stufe", eingerechnet | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |
| B2 | Teilung der drei Pakete in Stufe 1 (S1-1a und S1-1b, S1-2a und S1-2b, S1-6a und S1-6b) und die Spanne 47–115 PW (vor E-AG, siehe B8) | Teilung wie in der Roadmap; Spanne der Stufe 1 47–115 PW statt 40–96 PW | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |
| B3 | Vorabversionen 0.1 bis 0.4 für die Stufen 1, 2, 3a, 3b | 0.1 bis 0.4 für die Stufen 1, 2, 3a und 3b; Stufe 0 trägt keine Version | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |
| B4 | Reihenfolge von Budget und Messung | Basismessung S0-4 vor dem ADR S0-5, Budgets nach Bedienung (Messregel 4); schon mit E3 am 2026-12-07 bestätigt, hier mit Datum übernommen | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |
| B5 | Anteil für Korrekturen aus der Eigennutzung | null bis zur zweiten Kalibrierung, oder eine vom Auftraggeber vorgegebene Höhe | 2026-12-18 | MR (Auftraggeber): null bis zur zweiten Kalibrierung (Zusage im Chat, eingetragen durch Claude) |
| B6 | Untergrenze der Kalenderspannen | eine Person je Paket, oder G-Pakete zu zweit | 2026-12-18 | MR (Auftraggeber): eine Person je Paket (Zusage im Chat, eingetragen durch Claude) |
| B7 | Überprüfung des Rahmens nach der zweiten Kalibrierung | der Auftraggeber überprüft den Rahmen nach der zweiten Kalibrierung (nach Stufe 1) | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |
| B8 | Erweiterung Agenten-API (Entscheidungen E-AG-1 bis E-AG-4) | Pakete wie in Roadmap Stufe 1 ergänzt, neues Paket S1-13 (K), Spanne der Stufe 1 48–118 PW, eingerechnet | 2026-12-18 | MR (Auftraggeber): wie vorgeschlagen (Zusage im Chat, eingetragen durch Claude) |

## Zeitrahmen und Teamgröße

Der Umfang ist fest; ist der Rahmen zu eng, ändert sich die Teamgröße oder der Rahmen.

| Feld | Eintrag |
|---|---|
| Teamgröße ab Stufe 1 | Modell wie in Stufe 0: KI-Agenten bauen, MR (Auftraggeber) prüft allein, rund 5 Prüfstunden je Woche; Kapazitätsannahme in Roadmap Abschnitt 6 (Zusage im Chat, eingetragen durch Claude) |
| Zeitrahmen bis Version 1.0 | vorläufig ohne festen Termin; Festlegung nach der zweiten Kalibrierung aus den gemessenen Werten (B7) (Zusage im Chat, eingetragen durch Claude) |
| Stufe 3 parallel oder nacheinander | nacheinander: 3a, dann 3b (Zusage im Chat, eingetragen durch Claude) |
| Messgröße des Ist-Aufwands | Laufzeit des KI-Agenten plus Prüfzeit des Auftraggebers; Prüfzeit ab Stufe 1 je Aufgabe, für Stufe 0 rund 10 Stunden nachgeschätzt (Zusage im Chat, eingetragen durch Claude) |

Hinweis zur Teamgröße (Roadmap, Abschnitt 9, „Zeitrahmen und Teamgröße"): Stufe 0 lief nach E1 mit KI-Agenten, die bauen, und einer Person, die jede Änderung prüft. Dieses Modell bilden die Teamgrößen 2, 3 und 5 der Kalenderspannen nicht ab. Gilt es auch ab Stufe 1, braucht Roadmap Abschnitt 6 eine eigene Kapazitätsannahme, die der Auftraggeber vorgibt; das gehört dann in das Feld „Teamgröße ab Stufe 1".

## Stand

| Feld | Eintrag |
|---|---|
| Vorgelegt am | 2026-12-14 |
| Entschieden am | 2026-12-18 |
| Entschieden von | MR (Auftraggeber) (Zusage im Chat, eingetragen durch Claude) |
