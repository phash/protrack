# ProTrack – Roadmap bis Version 1.0 und Ausblick

Stand: 2026-12-02 · Stand der Umsetzung von Stufe 0 nachgetragen am 2026-12-06 (Abschnitt 3, Stufe 0, und Abschnitt 4) · Bezug: `docs/konzept-v3.md` (abgeschlossenes technisches Konzept, Version 3) · Ausführungsplan Stufe 0: `docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md`

**Hinweis:** Alle Aufwands- und Zeitangaben in diesem Dokument sind Schätzungen. Keine Schätzzahl ist gemessen. Erste Ist-Werte aus Stufe 0 stehen in `docs/nachweise/stufe-0-ist-aufwand.md`. Sie ändern die Spannen erst mit der Kalibrierung nach Stufe 0 (Abschnitt 2 und 6). Stufe 0 hat am 2026-12-06 begonnen. Einen Zeitrahmen gibt es nicht. Zeit steht nur relativ in Wochen und als Spanne. Abschnittsnummern in Klammern verweisen auf das Konzept.

## 1. Überblick

| Stufe | Liefert | Beweist |
|---|---|---|
| 0 Nachweise und Fundament | Nachweisbericht und Gerüst, keine Vorabversion | Status-Invariante, Rechenlatenz und Architekturgrenze tragen, bevor Funktionen entstehen |
| 1 Kern-Tracker | Vorabversion 0.1 | Alltagstauglicher Tracker auf getrennten Modultabellen. Die Eigennutzung beginnt. |
| 2 Gemeinsame Datenbasis | Vorabversion 0.2 | Kernnutzen: Board, Sprint und GANTT arbeiten auf denselben Daten |
| 3a Planung | Vorabversion 0.3 | Verbindliche Terminsteuerung |
| 3b Import und Release | Vorabversion 0.4 | Eigener Umstieg von Jira |
| 4 BPMN-Editor und Erweiterbarkeit | Version 1.0 | Erweiterbarkeit und Lastnachweis bis Größenstufe M |

Der Inhalt je Stufe entspricht Abschnitt 15 des Konzepts. Die Vorabversionen 0.1 bis 0.4 und ihre Zuordnung sind ein Vorschlag dieser Roadmap und nicht Teil des Konzepts (siehe Abschnitt 9). Das Konzept nennt für Stufe 3 nur die Teilbarkeit in zwei Lieferungen (16). Einige Teile des Konzepts haben dort keine Stufe; ihre Zuordnung in dieser Roadmap ist ebenfalls ein Vorschlag (Abschnitt 9).

```mermaid
flowchart LR
  S0[Stufe 0<br/>Nachweise und Fundament]
  G1{G1 Laufzeit<br/>A oder B}
  G2{G2 Netzlimit}
  G3{G3 Lastbudgets}
  G4{G4 Lizenz<br/>bpmn-js}
  G5{G5 Zeitrahmen<br/>Auftraggeber}
  S1[Stufe 1<br/>Kern-Tracker · 0.1]
  S2[Stufe 2<br/>Gemeinsame Datenbasis · 0.2]
  S3a[Stufe 3a<br/>Planung · 0.3]
  S3b[Stufe 3b<br/>Import und Release · 0.4]
  S4[Stufe 4<br/>Editor und Erweiterbarkeit]
  V[Version 1.0]
  S0 --> G1 --> S1
  S0 --> G3 --> S1
  S0 --> G5 --> S1
  S0 --> G2 --> S2
  S0 -. beauftragt .-> G4
  S1 --> S2
  S2 --> S3a
  S2 --> S3b
  S3a -. Velocity für Prognose .-> S3b
  S3a --> S4
  S3b --> S4
  G4 --> S4
  S4 --> V
```

## 2. Annahmen und Grenzen der Schätzung

- Eine Personenwoche (PW) ist eine Person, die eine volle Woche am Projekt arbeitet und Kotlin, Spring, React und PostgreSQL kennt. Abwesenheiten, Einarbeitung und die externe juristische Prüfung sind nicht enthalten.
- Arbeitspakete tragen Größenklassen: K = 1 bis 2 PW, M = 2 bis 5 PW, G = 5 bis 10 PW, SG = 8 bis 16 PW. Die Klassen enthalten Tests, aber keine Querschnittsarbeit.
- **Annahme zum Zuschlag:** Für Prüfung, Integration, Lasttest, Dokumentation und Korrekturen aus der Eigennutzung kommen 15 bis 25 Prozent hinzu. Der Satz ist in allen Stufen gleich, obwohl die Eigennutzung erst in Stufe 1 beginnt. Der Zuschlag kann zu klein sein.
- **Annahme zur Eigennutzung:** Ein Anteil für Korrekturen, der mit der Eigennutzung wächst, ist nicht gerechnet. Er ist mit null angesetzt, seine Höhe ist unbekannt. Das Konzept stellt diese Korrekturen vor neue Funktionen (15.1). Die Höhe wird bei der zweiten Kalibrierung aus Ist-Werten bestimmt (Abschnitt 6 und 9).
- **Herkunft der Spannen:** Die Spanne einer Stufe ist die Summe der Größenklassen ihrer Pakete. Die untere Grenze trägt 15 Prozent Zuschlag, die obere 25 Prozent. Beide sind auf ganze PW gerundet. S0-10 (unter 1 PW) ist in der Summe nicht gerechnet. Eine andere Quelle haben die Spannen nicht.
- **Annahme zur KI-Unterstützung:** Die Größenklassen unterstellen an ihrer unteren Grenze, dass KI Routinearbeit deutlich beschleunigt (Datenzugriff, Oberflächen, Tests), und an ihrer oberen Grenze dort kaum Wirkung. Messungen, Entscheidungen, Bedienbarkeitstests, sicherheitskritische Teile und die menschliche Prüfung jeder Änderung (15.1) sind in beiden Fällen ohne Beschleunigung gedacht. Ein fester Faktor ist nicht angesetzt. Die Spannen weisen die Wirkung der KI nicht getrennt von der übrigen Unsicherheit aus. Die Annahme ist nicht belegt.
- **Kalibrierung:** Nach Stufe 0 wird der Ist-Aufwand mit der Schätzung verglichen, und die Spannen der Stufen 1 bis 4 werden neu gerechnet. Diese erste Kalibrierung ist Grundlage für den Zeitrahmen (Gate G5). Sie sagt wenig über die Wirkung der KI, weil Stufe 0 überwiegend aus Messungen, Spikes und Entscheidungen besteht; Routinearbeit sind dort nur S0-2 und S0-3. Die Wirkung der KI auf Routinearbeit wird deshalb an S1-1a, S1-1b und S1-5 gemessen. Die zweite Kalibrierung nach Stufe 1 legt den Rahmen nicht fest, sondern löst seine Überprüfung durch den Auftraggeber aus (Abschnitt 9).
- **Ist-Aufwand aus Stufe 0:** `docs/nachweise/stufe-0-ist-aufwand.md` erfasst bisher je Aufgabe die Laufzeit des KI-Agenten (Stunden ÷ 8). Die Prüfzeit des Menschen fehlt dort und soll laut Datei getrennt nachgetragen werden. Die Größenklassen enthalten die menschliche Prüfung jeder Änderung ohne Beschleunigung (Annahme zur KI-Unterstützung). Ein Vergleich nur mit der KI-Laufzeit würde den Aufwand deshalb unterschätzen; die unteren Grenzen der Stufen 1 bis 4 fielen fast auf null. **Vorschlag, Entscheidung des Auftraggebers:** Beide Größen werden getrennt erfasst. Die erste Kalibrierung (Aufgabe 40 des Ausführungsplans) weist KI-Laufzeit und Prüfzeit getrennt aus und rechnet mit der Summe, sofern der Auftraggeber vorher nichts anderes festlegt.
- Die Gates aus Stufe 0 können die Spannen der Stufen 1, 2 und 4 verschieben (Abschnitt 5).

## 3. Stufen

### Stufe 0 – Nachweise und Fundament

**Ziel:** Die offenen Architekturfragen sind durch Messung entschieden, bevor Funktionen entstehen.

| Kürzel | Inhalt | Modul | Vorbedingung | Größe |
|---|---|---|---|---|
| S0-1 | Versionskombination Flowable, Spring Boot, JDK verifizieren; Build mit Prüfung der Modulgrenzen; Testgerüst für Unit-Tests und Modul-Integration mit echter PostgreSQL (14) | alle | – | K |
| S0-2 | Modultabellen, Leseviews, Rechteprüfung in SQL mit Sichtbarkeitsspalte | alle | S0-1 | M |
| S0-3 | Übersetzungsgerüst | Oberfläche | S0-1 | K |
| S0-4 | Lastprofil: Datengenerator, 1 Mio. offene Tickets, heißes Projekt, Basismessung ohne Engine | query, Betrieb | S0-2 | M |
| S0-5 | Schwellenwerte zu 5.5 und Lastbudgets als ADR festschreiben | – | S0-4 | K |
| S0-6a | Spike Laufzeit A und B hinter `WorkflowRuntime`, mit Migrationsauftrag für einfache Workflows und dem Wechsel „Workflow erhält Timer" | workflow | S0-1 | M |
| S0-6b | Vergleichsmessung A gegen B bei 1 Mio. offenen Tickets und Auswertung nach der Regel aus 5.5 | workflow, Betrieb | S0-4, S0-5, S0-6a | M |
| S0-7 | Eigener Ausdrucksprüfer mit Positivliste und Angriffstests | workflow | S0-1 | K |
| S0-8 | Rechenkern als reine Funktion, Netzlimit messen | planning | S0-5 | M |
| S0-9 | GANTT-Darstellung mit 5 000 Arbeitspaketen hinter eigenem Adapter; die Schwelle für „bedienbar" wird vor dem Spike schriftlich festgelegt | Oberfläche | S0-3 | K |
| S0-10 | Lizenzprüfung bpmn-js beauftragen | – | – | unter 1 PW |

Der Ausführungsplan verfeinert die Vorbedingungen auf einzelne Aufgaben. Dort hängen zusätzlich: S0-6a ab Aufgabe 19 an den Tabellen aus S0-2 (Aufgabe 8) und ab Aufgabe 20 an der Auswertung aus S0-7 (Aufgabe 26). Die Auswertung von S0-6b (Aufgabe 17) hängt an der Messung des Netzlimits aus S0-8 (Aufgabe 31), weil der Nachweisbericht auch G2 enthält. Die Kette für die Untergrenze in Abschnitt 6 rechnet S0-8 nicht mit. Nach Welle 1 bleibt von S0-8 nur Aufgabe 31. Ob sie die Kette verlängert, hängt an ihrer Dauer, denn Messungen laufen nacheinander auf einer Messumgebung (Abschnitt 6, Grund 4).

**Stand am 2026-12-25:** Alle Aufgaben der Stufe 0 sind gebaut und in `main`, bis auf die zurückgestellte Messung zu G3 (Aufgaben 49 bis 51 des Plans `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`). G5 ist entschieden (Aufgabe 40, Schritt 9). Die ADR 0001 bis 0006 und 0008 sind angenommen; die Entscheidungen E1 bis E9 und die Reihe E-G3 stehen schriftlich in `docs/vorlagen/entscheidungen-vor-beginn.md`. Die Prüfungen sicherheitskritischer Teile stehen in `docs/nachweise/sicherheitspruefungen.md`. Ausführliche Zwischenstände stehen in den Plänen unter `docs/superpowers/plans/`.

| Paket | Aufgaben im Plan | Stand |
|---|---|---|
| S0-1 | 1 bis 6 | fertig; ADR 0001 angenommen (BOM-Versionen, Kotlin 2.4.21) |
| S0-2 | 7 bis 10, 45, 46, 54 | fertig; Rechteprüfung in SQL mit Wortlaut A und Vererbung der Sichtbarkeit geprüft |
| S0-3 | 32 bis 34 | fertig |
| S0-4 | 11 bis 14, 42 bis 44, 47, 56 bis 62 | fertig; Basismessung 2026-12-07 angenommen; G3-Nacharbeit mit Umbau E-1a (ADR 0008) abgeschlossen, Messung zurückgestellt (E-G3-16) |
| S0-5 | 15 | fertig; ADR 0002 angenommen, mit Nachträgen bis E-G3-17 |
| S0-6a | 18 bis 24, 55 | fertig; Laufzeiten A und B, Migration mit Fehlerfällen, Timer |
| S0-6b | 16, 17, 53 | fertig; ADR 0003 angenommen: Variante B (G1) |
| S0-7 | 25 bis 27 | fertig; Prüfstunde am 2026-12-06, keine offene Umgehung |
| S0-8 | 28 bis 31 | fertig; ADR 0004 angenommen: Netzlimit 5 000 Aufgaben (G2 günstig) |
| S0-9 | 35 bis 38 | fertig; ADR 0005 und ADR 0006 angenommen: DHTMLX Gantt 10.1.1 hinter dem Adapter |
| S0-10 | 39 | erledigt ohne Beauftragung (E8, 2026-12-25); Ergebnis und Bedingungen in `docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md` |

**Gates:** G1 Variante B (ADR 0003). G2 günstig (ADR 0004). G3 zurückgestellt bis zu einem größeren Messrechner (E-G3-16); Messrechner ist manuelcachyPC (E-G3-17), ein Kontrolllauf dort steht aus. G4 vereinbar unter Bedingungen, vom Auftraggeber nach der Antwort von Camunda ohne juristische Prüfung entschieden (E8, 2026-12-25); die Bedingungen werden vor Stufe 4 als ADR festgehalten. G5 am 2026-12-18 entschieden (`docs/vorlagen/g5-zeitrahmen.md`): B1 bis B8 bestätigt, KI-Agenten bauen und der Auftraggeber prüft allein mit rund 5 Stunden je Woche, Rahmen bis 1.0 vorläufig bis zur zweiten Kalibrierung, Stufe 3 nacheinander. Damit kann Stufe 1 beginnen.

**Wartepunkte beim Auftraggeber:** die nachgelagerte Prüfung der Pakete (E-S1-1) und die Prüfzeit je Aufgabe ab Stufe 1. E10 ist am 2026-12-25 entschieden: keine Verknüpfungen in Bedingungen für 1.0.

**Messregeln:**

1. Erst die Basismessung (S0-4), dann Schwellen und Budgets als ADR (S0-5), danach die Vergleichsmessung (S0-6b). Der Bau des Spikes (S0-6a) darf vorher beginnen. Kein Schwellenwert wird nach der Vergleichsmessung geändert.
2. Gemessen wird auf Hardware der Größenstufen S und M, jeweils mehrfach, kalt und warm.
3. Datengenerator, Skripte und Rohergebnisse liegen versioniert im Repository.
4. Die Budgets in S0-5 richten sich danach, was für die Bedienung annehmbar ist. Die Basismessung zeigt, ob das erreichbar ist; die Budgets werden nicht aus den Messwerten abgeschrieben. G3 prüft die Messwerte aus S0-4 (Kernoperationen ohne Engine), S0-6b (Transitionen) und S0-8 (Rechenkern) gegen diese Budgets.

**Abnahmekriterien:**

- Der Build bricht bei einer Verletzung von Modulgrenze oder Tabellenbesitz.
- Das ADR zu S0-5 (ADR 0002) ist vor der Vergleichsmessung datiert.
- Je ein ADR hält fest: Entscheidung A oder B mit den drei Bedingungen aus 5.5 (ADR 0003), Netzlimit (ADR 0004), Lastbudgets (ADR 0002; 95. und 99. Perzentil je Kernoperation, Sperrwartezeit, Rückstand der Outbox).
- Der Ausdrucksprüfer lehnt jede Form außerhalb der Positivliste im Test ab.
- Die GANTT-Darstellung zeigt 5 000 Arbeitspakete an und hält dabei die vorab festgelegte Schwelle für Scrollen und Ziehen ein (Schwelle: ADR 0005, Ergebnis: ADR 0006). ADR 0005 schlägt zusätzlich eine Schwelle für die erste Darstellung vor.

**Entscheidungspunkte:** Gates G1 bis G5 (Abschnitt 5). Dazu drei Abbruchregeln:

- S0-1 scheitert: Stopp. Der Stack ist eine Entscheidung des Auftraggebers.
- S0-7 findet eine Umgehung, die sich nicht schließen lässt: Stopp und Vorlage beim Auftraggeber.
- S0-9 scheitert: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche.

**Risiken:** Die Messung auf Testhardware ist nicht übertragbar; G3 wird deshalb auf einem eigenen Messrechner nachgeholt (E-G3-16, E-G3-17). Schwellen werden unter Zeitdruck nachträglich aufgeweicht. Die Versionskombination Flowable 8.0.0, Spring Boot 4.2.0, Spring Modulith 2.2.0, JDK 25 und PostgreSQL 18.7 trägt (ADR 0001); die Engine muss nach Flyway starten (`EngineAfterFlywayPostProcessor`). Die Prüfung durch eine einzige Person kann mit der KI nicht Schritt halten (Abschnitt 9).

### Stufe 1 – Kern-Tracker (0.1)

**Ziel:** Das Team führt die ProTrack-Entwicklung in ProTrack.

| Kürzel | Inhalt | Modul | Vorbedingung | Größe |
|---|---|---|---|---|
| S1-1a | Lokale Konten mit Anmeldung und Sitzung, Gruppen, mit Verwaltungsoberfläche (9) | identity, Oberfläche | S0-2 | M |
| S1-1b | Projekte, Rollen und Rechteschemata, Sichtbarkeitsschema, Sichtbarkeitsstufen je Projekt (Schema, Vorgabestufe), Agentengrenze je Projekt mit Vorgabewert im Rechteschema, mit Verwaltungsoberfläche (9) | project, Oberfläche | S0-2, S1-1a | M |
| S1-2a | Feste und freie Typen, Fähigkeiten, Hierarchie, Sichtbarkeitsstufe je Container setzen, Kommentare, Historie mit Handelndem, Auftraggeber und Token-ID (4.1, 4.2, 4.4, 9); Verwaltung der Typen in der Oberfläche; serverseitige Bereinigung von Rich Text in Beschreibung und Kommentar (12) | workitem, Oberfläche | S0-2 | G |
| S1-2b | Freie Felder: Definition, Bindung an Typen, Validierung, Wechsel des Feldtyps als Migration mit Probelauf; Verwaltung der Felder in der Oberfläche (4.3) | workitem, Oberfläche | S1-2a | M |
| S1-3 | `WorkflowRuntime` nach G1, `TransitionCatalog`, `StatusProjector` mit geschützten Feldern (5.2), einfache Workflows mit Vorlagen und Listen-Editor, Wiedereröffnen (5.5) | workflow, Oberfläche | G1, S0-7, S1-2a | G |
| S1-4 | Migrationsauftrag mit Probelauf, Vorfallsliste | workflow | S1-3, S1-7 | M |
| S1-5 | Abfragemodell, SQL-Übersetzer, Filter-Baukasten mit Filter „durch Agenten“, Volltextsuche (3.4, 9) | query, Oberfläche | S1-2a, S1-2b | M |
| S1-6a | Tabelle mit Bearbeiten in der Zeile (6.6), Ticketseite, Editor mit Vorschau für Beschreibung und Kommentar | Oberfläche | S1-3, S1-5, S1-7 | G |
| S1-6b | Kanban-Board mit Rang, Swimlanes und WIP-Limits (7), Rückfrage bei mehreren Transitionen (5.1); Ablauf der Ausnahme nach ADR 0008: Die Kopie von `status_key` in `work_item_agile` wird durch einen eigenen Entwurf des Boards ersetzt oder per neuem ADR bestätigt, dazu erledigte Tickets im geordneten Scan klären | agile, Oberfläche | S1-3, S1-5, S1-7 | M |
| S1-7 | REST-API mit OpenAPI, `If-Match`, Idempotenz; Tokens im Auftrag mit Zuschnitt, Ablauf und Widerruf statt persönlicher Tokens, harte Sperre, Ablehnung mit Ursache, `GET /api/v1/me` (9, 10.1); Outbox mit Worker, SSE-Invalidierung; strenge Content Security Policy (12); Ende-zu-Ende-Testgerüst mit Playwright (14) | übergreifend | S1-1a, S1-1b, S1-2a | G |
| S1-8 | Benachrichtigungen in der Anwendung und per E-Mail, mit signiertem Antwort-Schlüssel und `Message-ID`/`References`-Kopfzeilen (10.4) | notification, Oberfläche | S1-7 | M |
| S1-9 | Image, Compose-Datei, eigene Instanz mit täglicher Sicherung; Prüfung der Abhängigkeiten auf Schwachstellen und SBOM je Release (12) | Betrieb | S1-1a | K |
| S1-10 | Anhänge: Modul `attachment`, Dateiablage lokal oder S3-kompatibel (3.2, 3.4), Sicherung auf gemeinsamen Wiederherstellungspunkt mit der Datenbank (11.3) | attachment | S1-2a, S1-7 | M |
| S1-11 | Abgleich-Job, Admin-Aktionen (Auftrag wiederholen, Ticket auf Status setzen, Instanz neu starten), Admin-Seite mit Systemzustand und Auftragsrückstand (5.7, 11.3) | workflow, Betrieb, Oberfläche | S1-4 | M |
| S1-12 | Audit-Log für administrative Aktionen und für Tokens im Auftrag, Ratenbegrenzung auch je Token, Geheimnisse verschlüsselt und rotierbar, Einrichtungsassistent (11.3, 12) | übergreifend, Oberfläche | S1-1a, S1-7 | M |
| S1-13 | MCP-Server für lokale Agenten, ohne eigene Logik und Rechteprüfung, Werkzeuge gegen die OpenAPI-Beschreibung getestet (10.1) | übergreifend | S1-7, S1-10 | K |

Jedes Paket enthält seine Oberfläche; S1-6a und S1-6b enthalten nur Tabelle, Ticketseite und Board. Die Eigennutzung beginnt, sobald Board und Tabelle stehen (S1-6a, S1-6b) und die eigene Instanz läuft (S1-9). S1-4, S1-8 und S1-10 bis S1-13 folgen im laufenden Betrieb. Das eigene ProTrack-Projekt erhält einen Schlüssel, der in Jira nicht vorkommt, weil Jira-Schlüssel beim späteren Import erhalten bleiben (10.5).

**Stand am 2026-12-20:** S1-1a und S1-1b sind gebaut und in `main` (Pull Request 1 und 2; Entwürfe `docs/superpowers/specs/2026-12-18-s1-1a-konten-anmeldung-design.md` und `docs/superpowers/specs/2026-12-19-s1-1b-projekte-rechte-design.md`, Pläne unter `docs/superpowers/plans/`): lokale Konten mit Einladungs- und Rücksetzlink, Anmeldung mit Sitzung in PostgreSQL, Gruppen, erster Administrator per Link im Log; Projekte, globale Rollen, Rechteschemata, Sichtbarkeitsschemata mit Stufen, Projektmitglieder, Agentengrenze; Verwaltungs- und Projektoberfläche. `./ci.sh` ist für beide Pakete grün, der Rauchtest auf der testbox ist bestanden (bei S1-1b über die REST-Schnittstelle, ohne Browser). Offen sind die Sicherheitsprüfung beider Pakete durch den Auftraggeber und ihre Prüfzeit in `docs/nachweise/stufe-1-ist-aufwand.md`.

**Stand am 2026-12-25:** S1-2a ist gebaut und in `main` (Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`, Plan `docs/superpowers/plans/2026-12-25-s1-2a-arbeitspakete.md`): feste und freie Typen mit Verwaltungsoberfläche, Tickets mit Hierarchie bis 50 Ebenen, eine Sichtbarkeitsstufe je Baum, Umhängen, Kommentare, Historie, Markdown mit bereinigtem HTML, REST-Schnittstelle. Eine Oberfläche für Tickets gibt es noch nicht (S1-6a). Der Rauchtest auf der testbox ist bestanden (REST und Typverwaltung im Browser). Offen sind die Prüfung der sicherheitskritischen Teile durch den Auftraggeber nach dem Merge (E-S1-1, `docs/nachweise/sicherheitspruefungen.md`), seine Prüfzeit und die Punkte in Abschnitt 10 des Entwurfs.

S1-2b ist gebaut und in `main` (Entwurf `docs/superpowers/specs/2026-12-25-s1-2b-freie-felder-design.md`, Plan `docs/superpowers/plans/2026-12-25-s1-2b-freie-felder.md`): Felder in sieben Datentypen, global oder je Projekt, Bindung an Typen mit Pflichtangabe und Standardwert, geprüfte Werte am Ticket mit Historie, Wechsel des Datentyps mit Probelauf, Verwaltung in der Oberfläche. Werte am Ticket lassen sich bisher nur über REST eingeben (S1-6a). Gesamtlauf und Rauchtest auf der testbox sind bestanden (REST und Verwaltung im Browser). Offen sind die Prüfung der sicherheitskritischen Teile durch den Auftraggeber, seine Prüfzeit und die Punkte in Abschnitt 9 des Entwurfs.

**Stand am 2026-12-26:** S1-3, S1-5 und der erste Teil von S1-7 sind gebaut und in `main`. S1-3 (Entwurf `docs/superpowers/specs/2026-12-25-s1-3-workflows-design.md`): Workflows mit Versionen, Vorlagen, Bedingungen und Listen-Editor; Status und Übergänge am Ticket gibt es bisher nur über REST (S1-6a, S1-6b), laufende Tickets bleiben auf ihrer Version (S1-4). S1-5 (Entwurf `docs/superpowers/specs/2026-12-26-s1-5-abfragen-design.md`, Plan `docs/superpowers/plans/2026-12-26-s1-5-abfragen.md`): Abfragemodell als Baum, Übersetzer in SQL mit den Rechten in derselben Anweisung, Filter nach festen und freien Feldern, Status und Änderungen, Volltext über Titel, Beschreibung und Kommentare, Suchseite mit Filter-Baukasten. Treffer sind nur zu lesen, die Ticketseite folgt mit S1-6a. Gesamtlauf und Rauchtest auf der testbox sind bestanden. Offen sind die Prüfung der sicherheitskritischen Teile durch den Auftraggeber, seine Prüfzeit und die Punkte in Abschnitt 9 (S1-3) und Abschnitt 8 (S1-5) der Entwürfe. S1-7 Teil 1 (Entwurf `docs/superpowers/specs/2026-12-26-s1-7-api-tokens-ereignisse-design.md`, Plan `docs/superpowers/plans/2026-12-26-s1-7-teil-1-tokens.md`): Tokens im Auftrag mit Zuschnitt, Ablauf und Widerruf, Agentengrenze und Projektsperre, `GET /api/v1/me`, Idempotenzschlüssel, Grenzen für Anfragen und Listen, OpenAPI-Beschreibung, Oberfläche für Tokens. Als Nächstes folgt S1-7 Teil 2 (Content Security Policy, Ende-zu-Ende-Gerüst, Outbox mit Worker, SSE), Voraussetzung für Ticketseite und Board.

**Abnahmekriterien:**

- Das Team verwaltet die eigene Entwicklung zwei Wochen lang nur in ProTrack; die zwei Wochen zählen, sobald Benachrichtigungen (S1-8) und Anhänge (S1-10) im Einsatz sind.
- Die Tests der Status-Invariante unter Nebenläufigkeit sind grün.
- Angriffstests gegen die Rechteprüfung finden kein Leck.
- Angriffstests weisen nach, dass ein Token nie mehr kann als die Schnittmenge aus Rechten des Entwicklers, Zuschnitt des Tokens und Agentengrenze des Projekts, nie eine gesperrte Aktion ausführt und dass es keinen Token-Typ ohne Zuschnitt gibt.
- Ein Workflow lässt sich mit Probelauf auf offene Tickets migrieren.
- Der Abgleich meldet eine im Test erzeugte Abweichung in der Vorfallsliste und korrigiert sie nicht still (5.7).
- Ein Anhang ist nach der Wiederherstellung von Datenbank und Dateiablage lesbar.
- Kein Text steht fest im Code.
- Die Lastbudgets aus Stufe 0 sind eingehalten.

**Entscheidungspunkt:** Reicht der Listen-Editor für die eigenen Workflows? Wenn nicht, wird er nachgebessert; der BPMN-Editor bleibt in Stufe 4.

**Risiken:** Freie Felder und Rechte in SQL verlangsamen Abfragen. Der Migrationsauftrag wird unterschätzt. Die Eigennutzung startet mit leerem Bestand, und Jira läuft bis Stufe 3 parallel.

### Stufe 2 – Gemeinsame Datenbasis (0.2)

**Ziel:** Board, Sprint und GANTT zeigen dieselbe Planrevision.

| Kürzel | Inhalt | Modul | Vorbedingung | Größe |
|---|---|---|---|---|
| S2-1 | Projektkalender, Abhängigkeit Ende-Anfang, Rechenkern synchron und im Worker, Projektsperre, Planrevision | planning | S0-8, G2, S1-7, S2-8 | G |
| S2-2 | Meilensteine, Container-Rollup, Gliederungsnummer | planning, workitem | S2-1 | M |
| S2-3 | GANTT hinter Adapter: Bedienung, Tabelle mit Tastatur, Rückgängig; Abhängigkeitslinien markieren (bleibt dick bis Klick in den Hintergrund), beschriften und farblich markieren (Wunsch des Auftraggebers 2026-12-11); Meilensteine einfärben, optional Vorgänger-Knoten und -Linien eines Meilensteins in seiner Farbe abgeschwächt zeichnen (Wunsch 2026-12-12); Machbarkeit in ADR 0006 | planning, Oberfläche | S0-9, S2-1 | G |
| S2-4 | Backlog mit Rang, Sprint und Schätzung, Sprints, Sprint-Ziel, Abschluss mit Übertrag | agile | S1-6b, S2-8 | G |
| S2-5 | Abgeleitete Termine aus dem Sprint | planning, agile | S2-1, S2-2, S2-4 | K |
| S2-6 | Release und Version als Objekte mit Nummerierungsschema und Vorschlag der nächsten Nummer, Zuordnung am Ticket, Planungsansicht, Release-Meilenstein und Versionsmarkierungen im GANTT (7.1) | agile, planning | S2-2, S2-3, S2-4 | M |
| S2-7 | Akzeptanztest Bedienbarkeit, einschließlich eines zweiten Durchgangs nach Nachbesserung | – | S2-2, S2-3 | M |
| S2-8 | Planeintrag mit Plan-, Ist- und Aufwandsfeldern in `work_item_schedule` samt Leseview, ohne Rechenkern (3.2, 4.1) | planning | S1-2a | K |
| S2-9 | Projektprofile Software, Klassisches Projekt, Hybrid, Einfach (9) | project | S2-3, S2-4 | K |

Reihenfolge nach eigenem Nutzen: zuerst der Planeintrag mit Aufwandsfeldern (S2-8) und darauf die Sprints (S2-4), dann die eigene Roadmap im GANTT (S2-1 bis S2-3), dann Sprints und Releases auf der Zeitachse (S2-5, S2-6). S2-8 steht am Anfang, weil die Schätzfelder des Backlogs dem Modul `planning` gehören (3.2, 6.6).

**Abnahmekriterien:**

- Eine Projektleitung ohne Vorerfahrung mit ProTrack plant 20 Arbeitspakete mit Abhängigkeiten und zwei Meilensteinen in unter 15 Minuten (6.5).
- Board, Liste und GANTT zeigen dieselbe Planrevision.
- Ein Statuswechsel schreibt nachweislich keine Planzeile.
- Rückgängig kehrt nur die einzelne Eingabe um.
- Die Property-Tests des Rechenkerns sind grün. Die Lastbudgets sind eingehalten.

**Entscheidungspunkt:** Scheitert der Akzeptanztest, wird die Bedienung nachgebessert, bevor Stufe 3 beginnt. Ein zweiter Durchgang ist in S2-7 eingerechnet, weitere nicht.

**Risiken:** Die GANTT-Bedienung braucht mehrere Durchgänge. Die Bibliothek reicht nicht; der Adapter begrenzt den Schaden, nicht den Aufwand. Rückgängig unter gleichzeitigen Änderungen ist fehleranfällig. Bedienbarkeit lässt sich nur mit Probanden prüfen; Anzahl der Probanden und Regel für das Bestehen sind offen (Abschnitt 9).

### Stufe 3 – Planung und Team-Praxis (0.3 und 0.4)

**Ziel:** Verbindliche Terminsteuerung und der eigene Umstieg von Jira.

| Kürzel | Inhalt | Modul | Vorbedingung | Größe | Teil |
|---|---|---|---|---|---|
| S3-1 | Übrige Abhängigkeitsarten, Versatz, Einschränkungen, kritischer Pfad; Referenzpläne aus MS Project erstellen (14) | planning | S2-1 | G | a |
| S3-2 | Ist-Daten, Soll-Ist, eine Baseline | planning | S2-1, S1-3 | M | a |
| S3-3 | Zuweisungen, Auslastung, Abwesenheitswarnung | planning | S2-1 | G | a |
| S3-4 | Freigaberegeln mit Auswahl im Listen-Editor | workflow | S1-3 | M | a |
| S3-5 | Burndown, Velocity | agile | S2-4 | K | a |
| S3-6 | OIDC, Zwei-Faktor | identity | S1-1a | M | a |
| S3-7 | E-Mail-Einstellungen, Sammelmail, Beobachten und Abbestellen je Ticket (10.4) | notification | S1-8 | K | a |
| S3-8 | Versions-API für Pipelines mit Stand je Umgebung, Vorschlag des Releases nach Haupt- und Nebennummer, Version abschließen, Änderungsprotokoll, Veröffentlichen, Zurückziehen, Release-Notizen, Webhook-Events „Version veröffentlicht" und „Release veröffentlicht" (7.1) | agile | S1-7, S2-6, S3-13 | G | b |
| S3-9 | Release-Übersicht mit Vollständigkeitsprüfung, Terminwarnung, Burnup, Prognose | agile, planning | S3-8, S3-5 | M | b |
| S3-10 | CSV-Import, Rahmen für Kindprozesse | Kindprozess | S1-7 | K | b |
| S3-11 | Jira-Import: Assistent, Zuordnung, einfacher Workflow je Typ aus den vorgefundenen Status, Probelauf, wiederholbarer Lauf, Weiterleitungstabelle (10.5) | Kindprozess, API | S1-3, S1-7, S1-10, S2-4, S2-6, S3-10, S3-14 | SG | b |
| S3-12 | Eigener Umstieg: Probelauf, Import in eine Testinstanz, Parallelbetrieb, Stichtag | – | S3-5, S3-11 | M | b |
| S3-13 | Webhook-Zustellung: Signatur, Zustell-ID, Wiederholung, Protokoll (3.3, 10.1) | übergreifend | S1-7 | M | b |
| S3-14 | Erhebung der eigenen Jira-Instanz: lesender Zugriff über die Jira-REST-API, Bestandsbericht (Anzahl je Typ, Status, Felder, Anpassungen), kein Import | – | – | K | b |

**Abnahmekriterien 3a:**

- Der Rechenkern stimmt mit Referenzplänen aus MS Project überein (14). Anzahl der Pläne, abgedeckte Fälle und Toleranz werden zu Beginn von S3-1 festgelegt, bevor die Rechnung erweitert wird.
- Eine gesetzte Baseline zeigt im Test die Soll-Ist-Abweichung. Der Wechsel in „in Arbeit" setzt den Ist-Start, ohne dass die Transition eine Planzeile schreibt (6.3).
- Die Auslastung markiert Überlast je Ressource und Woche.
- Eine Transition mit Freigaberegel ist erst ausführbar, wenn die Regel erfüllt ist (5.3).
- Burndown und Velocity liegen für einen abgeschlossenen Sprint vor.
- Die Anmeldung über einen OIDC-Testanbieter und der zweite Faktor laufen im Ende-zu-Ende-Test.
- Ein Benutzer mit der Einstellung Sammelmail erhält eine Mail statt vieler. Abbestellen je Ticket wirkt.
- Die Lastbudgets sind eingehalten.

**Abnahmekriterien 3b:**

- Die Pipeline des Teams meldet Versionen idempotent über die API.
- Ein Webhook-Event trägt Signatur und Zustell-ID und wird nach einem Fehlschlag wiederholt.
- Ein Release zeigt „gefährdet", wenn das geplante Ende eines zugeordneten Arbeitspakets nach dem Release-Termin liegt (7.1).
- Der CSV-Import läuft im Kindprozess mit Speicher- und Zeitlimit (10.3).
- Der eigene Jira-Bestand ist importiert, die Schlüssel sind erhalten, alte Links werden aufgelöst.
- Ein zweiter Importlauf erzeugt keine Dubletten.
- Die Lastbudgets sind eingehalten.

**Entscheidungspunkt:** Stichtag für das Abschalten der eigenen Jira-Instanz (Kriterien in Abschnitt 7). Zeigt der Bestandsbericht aus S3-14 Anpassungen, die die Zuordnung nach 10.5 nicht abdeckt, wird S3-11 neu geschätzt und dem Auftraggeber vorgelegt, bevor der Import-Code über Zuordnung und Probelauf hinausgeht. Der Umfang des Imports nach 10.5 bleibt fest; nicht Zuordenbares wird im Probelaufbericht ausgewiesen und einzeln entschieden.

**Risiken:** Die Stufe ist die größte (16). Die eigene Jira-Instanz enthält unerwartete Anpassungen und ist als einziger Testfall schmal. Jira-Workflows werden nicht übernommen; der Import erzeugt je Typ einen einfachen Workflow aus den Status, den der Admin anpasst (10.5).

### Stufe 4 – BPMN-Editor und Erweiterbarkeit (1.0)

**Ziel:** Version 1.0 mit Nachweis bis Größenstufe M.

| Kürzel | Inhalt | Modul | Vorbedingung | Größe |
|---|---|---|---|---|
| S4-1 | Timer- und Fehler-Boundarys, Aktionskatalog, Fristen-Scanner für einfache Workflows (5.4, 5.5) | workflow | S1-3, S3-13 | M |
| S4-2 | bpmn-js-Editor im Profil mit Eigenschaftenpanel | workflow, Oberfläche | G4, S3-4, S4-1 | G |
| S4-3 | Plugin-Stufe 1: Manifest, Rechte, Signatur, Webhook-Abos, OAuth2, Workflow-Aktion | plugin-host | S1-7, S3-13, S4-1 | G |
| S4-4 | Plugin-Stufe 2: Sandbox, gebundenes Token, Nachrichtenbrücke, Erweiterungspunkte, Referenz-Plugin | plugin-host | S4-3 | G |
| S4-5 | Git-Anbindung, Versionen aus Tags, „behoben in" aus Commits | agile | S3-8 | M |
| S4-6 | E-Mail-Eingang mit Schutzmaßnahmen | notification, Kindprozess | S1-8, S1-10, S3-10 | G |
| S4-7 | Englisch | Oberfläche | S0-3, S4-1 bis S4-6, S4-8 | K |
| S4-8 | DSGVO: Benutzer löschen mit Pseudonymisierung, Export der eigenen Daten | identity, workitem | S1-1a, S1-2a | M |
| S4-9 | Wiederherstellungsprobe, Lastfreigabe Größenstufe M | Betrieb | S1-10, S4-1 bis S4-8, S4-10 | M |
| S4-10 | WCAG 2.1 AA: Prüfung und Nachbesserung der Oberfläche, gleichwertige Tabellenansicht des GANTT für Screenreader (14) | Oberfläche | Abschluss nach S4-1 bis S4-6, S4-8 | M |

Plugin-Sandbox und E-Mail-Eingang sind die größten Angriffsflächen. S4-3, S4-4 und S4-6 beginnen deshalb am Anfang der Stufe, damit die Prüfzeit nicht am Ende fehlt. S4-7 beginnt nach dem Funktionsstopp, also nach S4-1 bis S4-6 und S4-8. Von S4-10 beginnen die Tabellenansicht des GANTT und die Prüfung der Masken aus den Stufen 1 bis 3 am Anfang der Stufe; nach dem Funktionsstopp folgen die Prüfung der neuen Oberflächen und die Abschlussprüfung.

**Abnahmekriterien:**

- Das Deployment lehnt ein Modell aus dem bpmn-js-Editor ab, das das Profil verlässt (5.4).
- Das Referenz-Plugin läuft in der CI.
- Der direkte Aufruf einer Plugin-Datei läuft nicht in der Origin der Anwendung.
- Ein Git-Tag nach dem Nummernschema legt eine Version an (7.1).
- Die Angriffstests für den E-Mail-Eingang sind bestanden.
- Die Oberfläche ist vollständig auf Englisch umschaltbar.
- Das Löschen eines Benutzers pseudonymisiert seine Einträge in der Historie. Der Export der eigenen Daten ist vollständig.
- Die Prüfung nach WCAG 2.1 AA ist durchgeführt, ihre Befunde sind behoben oder benannt.
- Die Wiederherstellung von Datenbank und Dateiablage ist geprobt.
- Die Budgets für Größenstufe M sind eingehalten.

**Entscheidungspunkt:** Das Ergebnis zu G4 liegt vor, bevor die Stufe beginnt (13). Bei ungünstigem Ausgang gilt der Ausweichweg aus Abschnitt 5.

**Risiken:** Lizenzkonflikt bei bpmn-js. Die Sandbox braucht mehr Prüfzeit als geschätzt. Bei Variante B wachsen S4-1 und S4-3.

## 4. Abhängigkeiten und kritischer Pfad

Ohne gemessene Dauern steht der kritische Pfad nicht fest. Drei Ketten sind voraussichtlich die längsten:

- **Workflow und Umstieg:** S0-1 → S0-2 → S0-4 → S0-5 → S0-6b → G1 → S1-3 → S1-6b → S2-4 → S2-6 → S3-11 → S3-12. Seitenast: S1-2a → S1-7 → S1-10 → S3-11.
- **Planung:** S0-8 → G2 → S2-1 → S2-3 → S2-6 und S2-1 → S3-1.
- **Stufe 4:** S4-1 → S4-3 → S4-4 → S4-10 → S4-9. Fällt G4 ungünstig aus, kann S4-1 → S4-2 → S4-10 → S4-9 länger sein.

Engstellen:

- S1-2a sperrt zu Beginn von Stufe 1 fast alles. Bis das Schema von `workitem` steht, lassen sich nur S1-1a, S1-1b, danach S1-9 und das Gerüst von S1-7 (OpenAPI-Rahmen, Outbox mit Worker, SSE-Invalidierung) bearbeiten; die Endpunkte für Arbeitspakete folgen nach S1-2a.
- Innerhalb von S1-3 sind Katalog und Projector in A und B gleich (5.5). Ein ungünstiger Ausgang von G1 trifft nur die Zustandsablage.
- S2-3 kann gegen den Spike S0-9 und Testdaten beginnen, bevor S2-1 fertig ist.
- S3-11 braucht nichts aus Teil 3a und kann mit dem Ende von Stufe 2 beginnen. S3-14 hat keine Vorbedingung und kann früher laufen.
- S3-13 liegt vor S3-8, S4-1 und S4-3.

Parallel möglich:

| Team | Stufe 0 | Stufe 1 | Stufe 2 | Stufe 3 | Stufe 4 |
|---|---|---|---|---|---|
| 2 | Fundament / Spikes | Server / Oberfläche | planning / agile | 3a und 3b nacheinander, Erhebung der Jira-Instanz (S3-14) vorgezogen | Workflow / Plugins, Rest danach |
| 3 | dazu S0-7, S0-9 | dazu workflow getrennt | dazu GANTT-Oberfläche | Jira-Import läuft neben 3a | dazu E-Mail-Eingang und Git |
| 5 | zwei Personen ohne volle Auslastung | fünf Stränge erst nach S1-2a | fünf Stränge möglich | volle Auslastung | volle Auslastung bis zum Funktionsstopp, danach Stau bei S4-9; S4-10 beginnt mit den Bestandsmasken am Anfang |

Nicht teilbar sind die Messkette in Stufe 0 (S0-4 → S0-5 → S0-6b) und die Kette vom Rechenkern zur GANTT-Bedienung. Die daraus folgenden Untergrenzen je Stufe stehen in Abschnitt 6.

**Stand der Stufe 0 (2026-12-06):** Den Stand je Paket nennt Abschnitt 3, Stufe 0. Die längste Kette ist jetzt: Annahme von ADR 0001 → S0-2 → S0-4 → S0-5 → S0-6b. Daneben muss der Rest von S0-6a nach S0-2 fertig sein, bevor S0-6b beginnt. Die übrigen Wartepunkte liegen beim Menschen: Annahme von ADR 0001, 0002 und 0005, Prüfvermerke zu Ausdrucksprüfer, `StatusProjector` und Rechteprüfung, schriftliche Entscheidungen zu Bedingung (3) und zu den Budgets. Die Lizenzprüfung (S0-10) ist noch nicht beauftragt; die Gegenmaßnahme „Beauftragung in der ersten Woche" (Abschnitt 9) ist damit offen. Die Aufteilung der offenen Aufgaben in Wellen steht im Ausführungsplan zu Stufe 0, Abschnitt „Ausführung in Wellen".

## 5. Entscheidungspunkte (Gates)

| Gate | Frage | Günstiger Ausgang | Ungünstiger Ausgang |
|---|---|---|---|
| G1 Laufzeit (5.5) | Erfüllt Variante A alle drei vorab festgelegten Bedingungen? | Variante A. S1-3 baut einen Speicherort. S4-1 bleibt in seiner Klasse. | Variante B. S1-3 führt den Zustand in der Tabelle, Instanzen entstehen nur bei Timern oder asynchronen Aktionen. S4-1 und S4-3 erhalten zusätzlich das Erzeugen von Instanzen für offene Tickets. Geschätzter Mehraufwand der Klasse M, verteilt auf S1-3, S4-1 und S4-3. |
| G2 Netzlimit (6.2) | Wie groß darf ein Netz für die synchrone Rechnung sein? | Das Limit liegt über dem heißen Projekt des Lastprofils. Der asynchrone Projektmodus ist ein Randfall. | Das Limit liegt darunter. Der asynchrone Modus wird Alltag. S2-3 wird zuerst dafür entworfen; S2-1 und S2-3 liegen am oberen Rand oder darüber. |
| G3 Lastbudgets (11.2) | Sind die Kernoperationen auf Hardware der Größenstufe S haltbar? Maßstab sind die Messwerte aus S0-4, S0-6b und S0-8 gegen die Budgets aus S0-5. | Die Budgets sind ab sofort Freigabekriterium jeder Stufe. | Der Auftraggeber entscheidet vor Stufe 1 zwischen Nacharbeit an Schema und Leseviews und geänderten Hardware-Richtwerten. Stufe 0 verlängert sich. |
| G4 Lizenz bpmn-js (13) | Ist die Wasserzeichen-Auflage mit AGPL-3.0 vereinbar? | S4-2 wie geplant. | Editor auf diagram-js selbst bauen. S4-2 wächst grob auf das Doppelte; das ist nicht belastbar geschätzt. Der Listen-Editor bleibt unberührt. |
| G5 Zeitrahmen (20) | Legt der Auftraggeber nach der ersten Kalibrierung einen Rahmen fest? Vorbedingung: Die Zuordnung der Konzeptteile ohne Stufe (Abschnitt 9) ist bestätigt und eingerechnet. | Stufe 1 beginnt. | Der Rahmen ist zu eng. Der Umfang ist fest, also ändert sich die Teamgröße oder der Rahmen. |

G1 bis G3 und G5 fallen am Ende von Stufe 0. G4 wird in Stufe 0 beauftragt und muss vor Beginn von Stufe 4 abgeschlossen sein (13). Das Ergebnis soll schon zum Ende von 3a vorliegen, damit der Ausweichweg planbar bleibt. Fehlt es, beginnt Stufe 4 nicht, und Version 1.0 verschiebt sich um die Wartezeit. **Entschieden am 2026-12-25 (E8):** G4 ist vereinbar unter Bedingungen, ohne juristische Prüfung; S4-2 bleibt wie geplant. Vor Stufe 4 hält ein ADR die Bedingungen fest, darunter die Zusatzerlaubnis in der Lizenz des Kerns (`docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md`).

## 6. Aufwand und Kalenderspanne (Schätzung)

Die Tabelle nennt je Stufe die Summe der Größenklassen mit Querschnittszuschlag (Abschnitt 2). Die Breite ist Absicht.

Erste Ist-Werte aus Welle 1 der Stufe 0 liegen vor (`docs/nachweise/stufe-0-ist-aufwand.md`). Sie messen nur die Laufzeit des KI-Agenten, nicht die Prüfzeit des Menschen (Abschnitt 2, Ist-Aufwand aus Stufe 0). Die Tabelle bleibt deshalb unverändert, bis auf die Erweiterung des Umfangs in Stufe 1 (Agenten-API, siehe unten). Neu gerechnet wird erst mit der Kalibrierung in Aufgabe 40 des Ausführungsplans, wenn alle Aufgaben der Stufe 0 eingetragen sind.

| Stufe | Aufwand in PW | 2 Personen | 3 Personen | 5 Personen |
|---|---|---|---|---|
| 0 | 17–44 | 8–28 Wochen | 8–20 | 8–19 |
| 1 | 48–118 | 25–74 | 17–54 | 15–43 |
| 2 | 28–64 | 14–40 | 13–30 | 13–27 |
| 3 | 45–105 | 23–66 | 16–48 | 11–35 |
| 4 | 36–84 | 18–53 | 16–39 | 16–35 |
| Summe | 174–415 | 88–261 | 70–191 | 63–159 |

Stufe 1 enthält seit dem 2026-12-15 das Paket S1-13 (Agenten-API, Entscheidungen E-AG-1 bis E-AG-4): Rohsumme bisher 10 M + 4 G + 1 K = 41–92 PW, ergab 47–115; mit S1-13 (K) 42–94 PW, × 1,15 = 48,3, gerundet 48, × 1,25 = 117,5, gerundet 118. Kalender: 48 ÷ 1,9 = 25,3, abgerundet 25; 118 ÷ 1,6 = 73,75, aufgerundet 74; 48 ÷ 2,7 = 17,8, abgerundet 17; 118 ÷ 2,2 = 53,6, aufgerundet 54; 48 ÷ 3,6 = 13,3, angehoben auf die Untergrenze der Kette 15; 118 ÷ 2,8 = 42,1, aufgerundet 43. Die übrigen ergänzten Pakete (S1-1b, S1-2a, S1-5, S1-7, S1-12) behalten ihre Größenklasse.

**Kapazitätsannahme im Modell „KI baut, Auftraggeber prüft“ (G5, 2026-12-18):** Ab Stufe 1 bauen KI-Agenten, und der Auftraggeber prüft jede Änderung allein mit rund 5 Stunden je Woche. Die Spalten für 2, 3 und 5 Personen gelten für dieses Modell nicht; das Tempo bestimmt die Prüfzeit. Hochrechnung, kein Rahmen: In Stufe 0 kamen auf 17–44 PW geschätzten Umfang rund 10 Prüfstunden, also 0,23 bis 0,59 Stunden je PW. Für Stufe 1 (48–118 PW) ergibt das 11 bis 70 Prüfstunden, bei 5 Stunden je Woche 3 bis 14 Wochen; für die Stufen 1 bis 4 zusammen (157–371 PW) 36 bis 219 Stunden, also 8 bis 44 Wochen. Nicht enthalten sind Wartezeiten auf Messläufe und Gates, Entscheidungen außerhalb der Prüfung und die Eigennutzung. Belastbar wird die Rechnung erst mit den Prüfzeiten aus Stufe 1 (zweite Kalibrierung, B7).

Die Summenzeile ist die Summe der eingeplanten Pakete, nicht der Termin von Version 1.0. Nicht enthalten sind:

- Wartezeiten an den Gates und auf die juristische Prüfung, Abwesenheiten und Einarbeitung.
- Der Mehraufwand ungünstiger Gates: G1 rund 2 bis 5 PW, G4 rund 5 bis 10 PW (nicht belastbar), G2 unbeziffert.
- Die Kalenderzeit des Parallelbetriebs mit Jira in S3-12 (Abschnitt 7).
- Weitere Durchgänge des Bedienbarkeitstests über den zweiten hinaus.
- Ein eigener Anteil für Korrekturen aus der Eigennutzung in den Stufen 2 bis 4. Zuschlag und Kapazität sind in allen Stufen gleich angesetzt. Das Konzept stellt diese Korrekturen vor neue Funktionen (15.1). Die Höhe des Anteils wird bei der zweiten Kalibrierung nach Stufe 1 aus Ist-Werten bestimmt und dann in die Spannen der Stufen 2 bis 4 eingerechnet. Zur Einordnung ein Rechenbeispiel, keine Schätzung: Bindet die Eigennutzung 10 bis 20 Prozent der Kapazität, verlängern sich die Kalenderspannen der Stufen 2 bis 4 um rund 11 bis 25 Prozent, soweit dort nicht die Untergrenze der Kette gilt.

Die Kalenderspanne je Stufe und Teamgröße ist der größere von zwei Werten: Aufwand geteilt durch wirksame Kapazität und die Untergrenze aus der längsten Kette der Stufe (siehe unten). Für den ersten Wert gilt: untere Aufwandsgrenze durch obere Kapazität, obere durch untere, nach außen auf ganze Wochen gerundet. Die Wochenzahlen sind Rechenergebnisse und nicht genauer als ihre Eingaben. Die Kapazitäten sind selbst Annahmen:

| Team | Stufe 0 | Stufe 1 | Stufe 2 | Stufe 3 | Stufe 4 |
|---|---|---|---|---|---|
| 2 Personen | 1,6–1,9 | 1,6–1,9 | 1,6–1,9 | 1,6–1,9 | 1,6–1,9 |
| 3 Personen | 2,2–2,7 | 2,2–2,7 | 2,2–2,7 | 2,2–2,7 | 2,2–2,7 |
| 5 Personen | 2,5–3,0 | 2,8–3,6 | 3,0–4,0 | 3,0–4,0 | 2,8–3,6 |

Für fünf Personen ist die Kapazität in Stufe 1 und Stufe 4 niedriger angesetzt, weil dort S1-2a anfangs fast alles sperrt und sich die Arbeit am Ende bei S4-9 staut (Abschnitt 4).

Für jede Stufe gilt zusätzlich eine Untergrenze aus ihrer längsten Kette von Vorbedingungen innerhalb der Stufe. Sie ist ohne Zuschlag und mit einer Person je Paket gerechnet und deshalb für jede Teamgröße gleich:

| Stufe | Längste Kette | Klassen | Untergrenze in Wochen |
|---|---|---|---|
| 0 | S0-1 → S0-2 → S0-4 → S0-5 → S0-6b | K, M, M, K, M | 8–19 |
| 1 | S1-2a → S1-3 → S1-6a (gleich lang über S1-7) | G, G, G | 15–30 |
| 2 | S2-8 → S2-1 → S2-3 → S2-7 (gleich lang mit S2-6 am Ende) | K, G, G, M | 13–27 |
| 3 | S3-10 → S3-11 → S3-12 (gleich lang ab S3-14) | K, SG, M | 11–23 |
| 4 | S4-1 → S4-3 → S4-4 → S4-10 → S4-9 | M, G, G, M, M | 16–35 |

Die Tabelle der Kalenderspannen nennt je Zelle den größeren Wert. Die Untergrenze bindet in Stufe 1 bei fünf Personen, in den Stufen 0, 2 und 4 bei drei und fünf Personen, in Stufe 3 nicht. Dass je Paket eine Person arbeitet, ist für die Stufen 1 bis 4 eine Annahme: Teilen sich zwei Personen ein G-Paket, liegt die Untergrenze tiefer. S1-3 und der Rechenkern (S2-1) sind nicht teilbar. In Stufe 4 ist S4-10 in der Kette voll gezählt, obwohl ein Teil davon am Anfang der Stufe beginnt; ohne S4-10 ist die Kette über S4-7 die längste, mit 15 bis 32 Wochen.

Mehr Personen beschleunigen aus fünf Gründen nicht linear:

1. Die längsten Ketten lassen sich nicht teilen. Stufe 0 ist eine Messkette; mehr als drei Personen finden dort keine unabhängige Arbeit.
2. S1-3 und der Rechenkern sind jeweils die Arbeit eines Kopfes mit einem Prüfer.
3. Jede Änderung braucht eine menschliche Prüfung (15.1). Mit KI-Unterstützung wird die Prüfung zum Engpass, nicht das Schreiben.
4. Messungen, Bedienbarkeitstest und Stufenabschlüsse (S2-7, S4-9) laufen nacheinander auf einer Messumgebung.
5. Der Abstimmungsaufwand wächst mit der Teamgröße.

## 7. Teilbarkeit von Stufe 3 und der Umstieg von Jira

Stufe 3 wird in zwei Lieferungen geschnitten, wie im Konzept vorgesehen (16):

- **3a Planung (0.3):** S3-1 bis S3-7. Geschätzt 21 bis 49 PW.
- **3b Import und Release (0.4):** S3-8 bis S3-14. Geschätzt 24 bis 56 PW.

Die einzige Kante über den Schnitt ist S3-5 → S3-9 und S3-12, weil Prognose und Umstieg die Velocity brauchen.

Der Jira-Import liegt auf einer der längsten Ketten und hängt an keinem Paket aus 3a. Ab drei Personen läuft S3-11 deshalb vom ersten Tag der Stufe an als eigener Strang. Dann bestimmt der Import das Ende der Stufe, nicht die Planung. Zu zweit laufen 3a und 3b nacheinander. Auch dann beginnt die Stufe mit der Erhebung der eigenen Jira-Instanz (S3-14) in einer Zeitbox von zwei Wochen. Die Erhebung liest nur und braucht keinen Import-Code. Ihr Bericht zeigt früh, wie stark die Instanz angepasst ist.

Ablauf des eigenen Umstiegs (S3-12):

1. Ab Stufe 1 liegt nur die ProTrack-Entwicklung in ProTrack. Alles Übrige bleibt in Jira.
2. Zu Beginn von Stufe 3 läuft die Erhebung (S3-14). Sobald S3-11 Zuordnung und Probelauf beherrscht, folgt der Probelauf. Sein Bericht steuert die Arbeit an der Zuordnung.
3. Es folgt ein vollständiger Import in eine Testinstanz mit Stichprobenprüfung durch das Team. In dieser Testinstanz, die nicht nachgezogen wird, spielt das Team Sprint-Planung und Sprint-Abschluss mit den importierten Daten durch.
4. Im Parallelbetrieb führt Jira. ProTrack wird durch wiederholte Läufe nachgezogen. Importierte Projekte werden in dieser Zeit in ProTrack nicht bearbeitet.
5. Am Stichtag läuft der letzte Import. Danach ist Jira nur noch lesbar, und der erste Sprint der importierten Projekte läuft in ProTrack.

Kriterien für den Stichtag: Die Anzahl je Typ stimmt mit Jira überein. Jeder nicht zuordenbare Wert ist bewusst entschieden. Die Schlüssel sind erhalten, alte Links werden aufgelöst. Burndown und Velocity sind vorhanden. Das Team hat Sprint-Planung und Sprint-Abschluss in der Testinstanz aus Schritt 3 durchgespielt.

Die Größe von S3-12 beschreibt nur den Arbeitsaufwand. Die Dauer des Parallelbetriebs ist Kalenderzeit und in keiner Spanne enthalten.

Einen Rückweg nach Jira sieht das Konzept nicht vor. Nach dem Stichtag ist der Umstieg endgültig.

## 8. Ausbau nach 1.0

Vier unabhängige Stränge (15). Empfohlene Reihenfolge, solange das eigene Team der einzige Nutzer ist:

| Rang | Strang | Begründung |
|---|---|---|
| 1 | Abfrage und Oberfläche | Täglicher Nutzen. Das Team kennt JQL und vermisst nach dem Umstieg PQL, Dashboards und Sortieren auf freien Feldern. |
| 2 | PMO | Begegnet dem Risiko „Jira mit GANTT" (16). Zuerst Personenkalender in der Rechnung und mehrere Baselines; beides hilft auch einem kleinen Team. |
| 3 | Workflow | Parallele Gateways lohnen erst, wenn ein eigener Ablauf sie verlangt. Das enge Profil ist für 1.0 bestätigt. |
| 4 | Großbetrieb | Es gibt keinen Piloten mit 10 000 Benutzern (11.1). |

Ab drei Personen können zwei Stränge gleichzeitig laufen. Kommt ein externer Nutzer hinzu, richtet sich die Reihenfolge nach ihm. Meldet sich eine Installation der Größenstufe L, rückt der Strang Großbetrieb nach vorn. Aufwände für die Stränge sind nicht geschätzt.

## 9. Risiken der Roadmap und offene Punkte

| Risiko | Folge | Gegenmaßnahme |
|---|---|---|
| Die Wirkung der KI-Unterstützung ist unbelegt | Alle Spannen verschieben sich | Kalibrierung nach Stufe 0 und nach Stufe 1; Messung an S1-1a, S1-1b und S1-5 |
| Schätzung ohne Erfahrungswerte des Teams | Breite Spannen (Faktor über 2) | Spannen nicht verengen, bevor Ist-Werte vorliegen |
| Eigennutzung erzeugt laufend Korrekturarbeit | Stufen 2 bis 4 dauern länger | Fester, sichtbarer Anteil im eigenen Board; Höhe aus der zweiten Kalibrierung, bis dahin nicht in den Spannen (Abschnitt 6) |
| Eigennutzung ersetzt keinen fremden Nutzer | Planungsfunktionen werden zu wenig geprüft | Akzeptanztest S2-7 mit Personen ohne Vorerfahrung |
| Doppelte Werkzeugführung bis zum Stichtag | Reibung im Team | Klare Trennung nach Projekt, Erhebung und Probelauf früh |
| Sicherheitskritisches liegt spät (Stufe 4) | Späte Überraschung | Reihenfolge innerhalb der Stufe; kein Vorziehen, weil der Stufeninhalt fest ist |
| Ein Gate fällt ungünstig aus | S1-3, S2-1, S2-3, S4-1, S4-2 oder S4-3 wachsen | Folgen in Abschnitt 5 benannt |
| Vereinbarkeit von bpmn-js mit AGPL-3.0 ist nicht juristisch geprüft (E8, 2026-12-25) | Ein Rechteinhaber oder Empfänger könnte die Verbindung beanstanden; dann Editor auf diagram-js, S4-2 grob doppelt | Zusatzerlaubnis nach Abschnitt 7 der AGPL-3.0 vor Aufnahme von bpmn-js; vor fremden Beiträgen zum Kern klären, dass sie die Erlaubnis mittragen; ADR vor Stufe 4 |
| Eine einzige Person prüft alle Änderungen und nimmt die ADR an (E1) | Die KI baut schneller, als geprüft wird. Welle 1 lief in rund einer Stunde (Commits `26cfe81` bis `98f0107`); danach warteten Folgeaufgaben auf die Annahme von ADR 0001 und ADR 0005. Annahmen und Prüfstunden laufen seither meist im Chat und werden durch Claude eingetragen | Prüfzeit erfassen (Abschnitt 2); ab S1-2a merged Claude nach grünem Gesamtlauf, grünem `tb-ci` und Agentenprüfung selbst, der Auftraggeber prüft nach (E-S1-1, 2026-12-25); sicherheitskritische Teile stehen bis dahin als „Prüfung offen“ in `docs/nachweise/sicherheitspruefungen.md`; Zweitprüfung durch einen Claude-Agenten liefert nur Kandidaten |
| Fremdprüfung hängt an externen Diensten mit Grenzen (Mammouth: 1 USD je 3 Stunden; agy darf ohne Rückfrage keine Befehle ausführen) | In Runde 1 von Welle 1 lieferten beide Prüfer kein Ergebnis. Befunde kommen spät oder gar nicht | Fremdprüfung liefert nur Kandidaten und ersetzt keine menschliche Prüfung; Ausfälle im Nachweis festhalten; Dateien direkt mitgeben statt Werkzeugzugriff (Runde 2) |
| Das Repository ist öffentlich (AGPL-3.0-only) | Jeder Commit ist sofort sichtbar und praktisch nicht rückholbar, auch Vorlagen, Prüfnachweise und interne Rechnernamen. Lizenzhinweise veralten mit jeder neuen Abhängigkeit | Keine Geheimnisse ins Repository; `THIRD-PARTY-NOTICES.md` vor jedem Release neu erheben (dort vermerkt); Lizenzregel des Plans klären (offener Punkt „Kleinfragen") |
| Schwere Lesevorgänge mit Rechteprüfung sind CPU-gebunden (Basismessung 2026-12-07) | `board.load`, `workitem.count` und `gantt.load` haben im 95. Perzentil auf S 27 bis 65 s, auf M 57 bis 141 s. Die Rechtebedingung wird je Zeile über rund 21 000 Tickets des heißen Projekts geprüft; `board.load` braucht ohne Last 0,68 s (davon JIT 0,25 s). Geschätzter Bedarf 2,7 CPU auf S und 11 CPU auf M bei 1 und 2 vorhandenen | Befund geht in ADR 0002 (Budgets, Aufgabe 15) und G3 ein; die Budgets richten sich nach der Bedienung, nicht nach den Messwerten (Messregel 4). Optimierung der Rechteprüfung (berührt sicherheitsgeprüfte Dateien, neue Prüfstunde) ist ein Kandidat für S1-1b oder ein Ergebnis von G3 |
| Entscheidungen fallen im Chat (Zusage im Chat, eingetragen durch Claude) | Der Eintrag kann vom Gemeinten abweichen | Jede Entscheidung steht mit Datum und Wortlaut in `docs/vorlagen/entscheidungen-vor-beginn.md`; der Auftraggeber prüft die Einträge mit |

Offene Punkte (einen Teil davon führt der Ausführungsplan als Entscheidungen E1 bis E10 vor Beginn und als Bestätigungen B1 bis B7 vor G5 in Aufgabe 40; die Reihenfolge von Budget und Messung ist dort E3 und B4; Stand 2026-12-25: E1 bis E10 und B1 bis B8 beantwortet):

- **G3 zurückgestellt (Entscheidung E-G3-16, 2026-12-14):** Die Messung der Lastbudgets ist auf einen größeren Messrechner verschoben, weil die testbox dafür zu wenig Kapazität hat. Bis zur Nachholung sind die Budgets aus ADR 0002 kein Freigabekriterium, und Stufe 0 und die folgenden Stufen gehen ohne Performance-Gates weiter. Die Nachholung von G3 bleibt offen.
- **Zeitrahmen und Teamgröße** legt der Auftraggeber vor Stufe 1 fest (G5). Von der Teamgröße hängt ab, ob Stufe 3 parallel oder nacheinander läuft. Die Besetzung von Stufe 0 ist davon getrennt und vor ihrem Beginn zu benennen; mehr als drei Personen finden dort keine unabhängige Arbeit (Abschnitt 6). Stand 2026-12-16: In Stufe 0 bauen KI-Agenten, und der Auftraggeber prüft jede Änderung (E1, schriftlich eingetragen). Dieses Modell bilden die Teamgrößen 2, 3 und 5 in Abschnitt 6 nicht ab. **Vorschlag, Entscheidung des Auftraggebers:** Die Vorlage zu G5 (Aufgabe 40) fragt ausdrücklich, ob ab Stufe 1 dasselbe Modell gilt. Dann braucht Abschnitt 6 eine eigene Kapazitätsannahme, die der Auftraggeber vorgibt. **Entschieden mit G5 am 2026-12-18:** Ab Stufe 1 gilt dasselbe Modell wie in Stufe 0: KI-Agenten bauen, der Auftraggeber prüft allein, mit rund 5 Prüfstunden je Woche (Kapazitätsannahme in Abschnitt 6). Stufe 3 läuft nacheinander (3a, dann 3b). (Zusage im Chat, eingetragen durch Claude)
- **Überprüfung des Rahmens nach Stufe 1:** G5 beruht auf der ersten Kalibrierung, die die Wirkung der KI kaum misst (Abschnitt 2). Diese Roadmap schlägt vor, dass der Auftraggeber den Rahmen nach der zweiten Kalibrierung überprüft. Das Konzept sieht nur die Festlegung vor Stufe 1 vor (20). **Entschieden mit G5 am 2026-12-18:** Der Rahmen bis 1.0 ist vorläufig ohne festen Termin; der Auftraggeber legt ihn nach der zweiten Kalibrierung fest (B7). (Zusage im Chat, eingetragen durch Claude)
- **Vorabversionen:** Die Zuordnung 0.1 bis 0.4 zu den Stufen 1, 2, 3a und 3b ist ein Vorschlag. Das Konzept sagt, jede Stufe liefere ein benutzbares Produkt (15). Stufe 0 liefert nach dieser Roadmap Nachweise und Gerüst, aber kein benutzbares Produkt; das weicht davon ab. Die Alternative ist 0.1 bis 0.4 für die Stufen 0 bis 3; dann trägt Stufe 0 eine Version ohne benutzbares Produkt. Die Wahl zwischen beiden Lesarten braucht die Bestätigung des Auftraggebers.
- **Reihenfolge von Budget und Messung:** Das Konzept setzt Budgets „nach der ersten Messung" (11.2), verlangt die Schwellen zu 5.5 aber vor der Messung. Diese Roadmap löst das über die Basismessung S0-4 vor dem ADR S0-5 und über Messregel 4. Das braucht eine Bestätigung.
- **Konzeptteile ohne Stufe:** Abschnitt 15 des Konzepts ordnet mehrere Teile keiner Stufe zu. Diese Roadmap schlägt folgende Zuordnung vor und hat sie eingerechnet: Anhänge (S1-10), Abgleich-Job, Admin-Aktionen und Admin-Seite (S1-11), Audit-Log, Ratenbegrenzung und Einrichtungsassistent (S1-12), Wiedereröffnen (S1-3), Volltextsuche (S1-5), Swimlanes und WIP-Limits (S1-6b), Schwachstellenprüfung und SBOM (S1-9), Testgerüst (S0-1, S1-7), Gruppen (S1-1a), Sichtbarkeitsstufen je Projekt (S1-1b), je Container (S1-2a), Rich-Text-Bereinigung (S1-2a), Wechsel des Feldtyps als Migration (S1-2b), geschützte Felder (S1-3), Content Security Policy (S1-7), Geheimnisse (S1-12), Projektprofile (S2-9), Beobachten und Abbestellen je Ticket (S3-7), Webhook-Zustellung (S3-13), Fehler-Boundarys und Fristen-Scanner (S4-1), WCAG 2.1 AA (S4-10). Die Zuordnung braucht die Bestätigung des Auftraggebers vor G5. **Entschieden mit G5 am 2026-12-18:** Zuordnung bestätigt (B1). (Zusage im Chat, eingetragen durch Claude)
- **Erweiterung Agenten-API (Entscheidungen E-AG-1 bis E-AG-4, 2026-12-15):** Lokale KI-Agenten lesen und dokumentieren im Auftrag eines Entwicklers über `/api/v1` (Konzept 9 und 10.1, Entwurf `docs/superpowers/specs/2026-12-15-agenten-api-design.md`). Geändert sind S1-1b, S1-2a, S1-5, S1-7 und S1-12; neu ist S1-13 (MCP-Server, K). Die Spanne der Stufe 1 steigt von 47–115 auf 48–118 PW (Abschnitt 6). Die Erweiterung braucht die Bestätigung des Auftraggebers vor G5 (B8 der Vorlage zu G5). Angekündigt, aber noch nicht eingeplant ist eine Anforderungsanalyse als weitere Erweiterung; der Wissensspeicher für Agenten wird mit ihr entworfen. **Entschieden mit G5 am 2026-12-18:** bestätigt (B8). (Zusage im Chat, eingetragen durch Claude)
- **Bedienbarkeitstest:** Das Konzept nennt eine Projektleitung und 15 Minuten (6.5), aber weder die Anzahl der Probanden noch eine Regel für das Bestehen. Beides ist vor S2-7 festzulegen.
- **Kleinfragen aus der Fremdprüfung von Welle 1:** überflüssiges Kotlin-Flag, Suche nach „peer" in `web/scripts/check-peers.sh`, Lizenzregel nur für direkte Abhängigkeiten, Patch-Updates von `@svar-ui/react-gantt` und `i18next`. Jede ändert Plan, Regel oder Version und braucht die Entscheidung des Auftraggebers. Der Plan nahm außerdem an, TypeScript 6 prüfe ohne Einstellung nicht strikt (Aufgabe 32, Schritt 9). Das war falsch; die Berichtigung im Plan ändert keine Regel.
- **Eigene Jira-Instanz:** Umfang und Besonderheiten sind nicht erhoben. Das leistet S3-14. Deckt die Zuordnung nach 10.5 die vorgefundenen Anpassungen nicht ab, wird S3-11 neu geschätzt und dem Auftraggeber vorgelegt (Stufe 3, Entscheidungspunkt).
- **Anteil für Korrekturen aus der Eigennutzung:** Die Spannen der Stufen 2 bis 4 enthalten keinen eigenen Anteil dafür (Abschnitt 2 und 6). Diese Roadmap schlägt vor, die Höhe bei der zweiten Kalibrierung nach Stufe 1 aus Ist-Werten zu bestimmen. Will der Auftraggeber schon für G5 einen Anteil einrechnen, muss er dessen Höhe vorgeben; das Konzept nennt keine. **Entschieden mit G5 am 2026-12-18:** null bis zur zweiten Kalibrierung (B5). (Zusage im Chat, eingetragen durch Claude)
- **Größere Spanne für Stufe 1:** Nach dem Gegenlesen sind drei Pakete der Stufe 1 geteilt (S1-1a und S1-1b, S1-2a und S1-2b, S1-6a und S1-6b). Der Inhalt ist unverändert, der geschätzte Aufwand der Stufe steigt von 40–96 auf 47–115 PW (seit der Erweiterung Agenten-API 48–118 PW, siehe oben). Die Teilung braucht die Bestätigung des Auftraggebers vor G5. **Entschieden mit G5 am 2026-12-18:** Teilung bestätigt (B2). (Zusage im Chat, eingetragen durch Claude)
- **Untergrenze der Kalenderspannen:** Die Untergrenzen in Abschnitt 6 beruhen auf der Annahme, dass je Paket eine Person arbeitet. Ob das Team G-Pakete zu zweit bearbeitet, ist mit der Besetzung festzulegen. **Entschieden mit G5 am 2026-12-18:** eine Person je Paket (B6). (Zusage im Chat, eingetragen durch Claude)
- **Schutz der Sichtbarkeitsstufen selbst (Folgepunkt aus Welle 2, Entscheidung des Auftraggebers vom 2026-12-06: in Stufe 1, S1-1b):** Der Trigger `work_item_security_inheritance` (Aufgabe 8) prüft nur Änderungen an `work_item`. Ändert jemand `security_level.rank` direkt, kann ein Kind danach restriktiver sein als sein Elternteil; ändert jemand `security_level.project_id`, kann ein Ticket auf eine Stufe eines fremden Projekts zeigen. In Stufe 0 gibt es keinen Weg, der das tut. S1-1b (Sichtbarkeitsstufen je Projekt) braucht dafür einen Schutz; er liest von `project` aus Daten von `workitem` und braucht deshalb eine benannte Ausnahme beim Tabellenbesitz.
- **Messgröße des Ist-Aufwands:** Bisher ist nur die Laufzeit des KI-Agenten erfasst, die Prüfzeit des Menschen fehlt (Abschnitt 2, Ist-Aufwand aus Stufe 0). Welche Größe die Spannen neu rechnet, legt der Auftraggeber vor der ersten Kalibrierung fest; der Vorschlag steht in Abschnitt 2. **Entschieden mit G5 am 2026-12-18:** Laufzeit des KI-Agenten plus Prüfzeit des Auftraggebers. Ab Stufe 1 trägt der Auftraggeber die Prüfzeit je Aufgabe ein; für Stufe 0 ist sie mit rund 10 Stunden insgesamt nachgeschätzt. (Zusage im Chat, eingetragen durch Claude)

## 10. Prüfhistorie

Drei interne Prüfer haben die Roadmap gegen das Konzept gelesen: einer auf Abdeckung, einer auf Abhängigkeiten, einer auf Aufwand. Danach hat ein externer Leser gegengelesen (Gemini über agy); sein Gutachten liegt in `docs/review-roadmap/a1-agy.md`. Jeder seiner Befunde wurde nachgeprüft; eingearbeitet sind nur die bestätigten Teile.

Dadurch geändert: Jede Stufe hat jetzt eine Untergrenze aus ihrer längsten Kette, und die Kalenderspannen für drei und fünf Personen sind entsprechend angehoben. Drei Pakete der Stufe 1 sind geteilt (jetzt S1-1a und S1-1b, S1-2a und S1-2b, S1-6a und S1-6b), ihre Oberflächen sind ausdrücklich benannt, und die Spanne der Stufe 1 ist größer. Testgerüst, Rich-Text-Bereinigung, Content Security Policy, Geheimnisse und geschützte Felder aus den Abschnitten 5.2, 12 und 14 des Konzepts sind Paketen zugeordnet. Der fehlende Anteil für Korrekturen aus der Eigennutzung, die Besetzung von Stufe 0 und die Folge eines ungünstigen Jira-Bestandsberichts stehen jetzt als offene Punkte im Text.

**Nachtrag 2026-12-06 (Welle 1 der Stufe 0):** Die Roadmap selbst wurde nicht erneut geprüft. Geprüft wurden Code und ADR aus Welle 1: Gemini über agy hat ADR 0001, ADR 0005 und den Ausdrucksprüfer gelesen; DeepSeek über Mammouth scheiterte zunächst am Ausgabenlimit und prüfte in Runde 3 den Ausdrucksprüfer (keine Umgehung) und ADR 0005 (bestätigt die Befunde von Gemini, dazu zwei neue); die Läufe zu ADR 0001 und den Kleinfragen brachen ab (`docs/nachweise/fremdpruefung-welle-1.md`). Jeder Befund wurde am Plan und am Code nachgeprüft. Die Fremdprüfung ersetzt keine menschliche Prüfung und keine Annahme eines ADR. Ergänzt sind daraufhin: der Stand der Umsetzung in Stufe 0 (Abschnitt 3 und 4), ein Hinweis auf die verfeinerten Vorbedingungen im Ausführungsplan, die Vorbedingung S0-3 für S0-9 (wie im Plan), die Zuordnung der ADR zu den Abnahmekriterien, der Hinweis auf Ist-Werte ohne Prüfzeit (Abschnitt 2 und 6), neue Risiken (Prüfengpass, Fremdprüfung mit Kontingent, öffentliches Repository, mündliche Zusagen) und Nachträge zu den offenen Punkten. Grundlage: `docs/nachweise/stufe-0-ist-aufwand.md`, `docs/nachweise/fremdpruefung-welle-1.md`, `docs/nachweise/sicherheitspruefungen.md`. Größenklassen, Spannen, Stufeninhalte und die Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-15 (Agenten-API):** Der Entwurf `docs/superpowers/specs/2026-12-15-agenten-api-design.md` wurde von einem Claude-Agenten aus Sicht des Umsetzers gelesen; seine vier offenen Fragen sind im Entwurf beantwortet (drei als Festlegung durch Claude, eine durch den Auftraggeber, E-AG-4). Geändert sind die Pakete S1-1b, S1-2a, S1-5, S1-7 und S1-12, neu ist S1-13, dazu ein Abnahmekriterium der Stufe 1, die Spanne der Stufe 1 und die Summenzeile in Abschnitt 6 sowie ein offener Punkt in Abschnitt 9.

**Nachtrag 2026-12-16 (Stand und Aufräumen):** Der Stand der Stufe 0 in Abschnitt 3 ist auf den 2026-12-16 gebracht und ersetzt den Stand vom 2026-12-06 samt seinen Nachträgen und Wartepunkten. In Abschnitt 9 sind die Risiken zur Prüfung durch eine Person und zu mündlichen Zusagen an den heutigen Stand angepasst; die erledigten offenen Punkte „Schwellenwerte zu G1 bis G3“ (ADR 0002, 0005 und 0006 angenommen) und „ADR 0001“ (angenommen) sind entfernt. Inhalte, Größen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-18 (G5):** Die Entscheidungen zu G5 stehen in `docs/vorlagen/g5-zeitrahmen.md`. Eingetragen sind sie im Stand der Stufe 0 (Abschnitt 3), als Kapazitätsannahme mit Hochrechnung in Prüfstunden (Abschnitt 6) und bei den betroffenen offenen Punkten (Abschnitt 9). Die Kalibrierung ist mit der Prüfzeit nachgerechnet (Nachtrag in `docs/nachweise/stufe-0-kalibrierung.md`). Inhalte, Größen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-18 (S1-1a):** Der Stand der Stufe 1 in Abschnitt 3 nennt S1-1a als gebaut, mit Gesamtlauf und Rauchtest; die Prüfung durch den Auftraggeber steht aus. Der Ist-Aufwand der Stufe 1 steht in `docs/nachweise/stufe-1-ist-aufwand.md`, mit eigener Zeile für die Prüfzeit. Inhalte, Größen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-19 (S1-1b):** Der Stand der Stufe 1 in Abschnitt 3 nennt S1-1a als in `main` und S1-1b als entworfen und geplant. In der Paket-Tabelle nennt S1-1b jetzt das Sichtbarkeitsschema und Sichtbarkeitsstufen je Projekt (Schema, Vorgabestufe); die Stufe je Container zu setzen gehört zu S1-2a. Inhalte, Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-19 (S1-1b gebaut):** Der Stand der Stufe 1 in Abschnitt 3 nennt S1-1b als gebaut auf dem Zweig `s1-1b`, mit Gesamtlauf und Rauchtest; Prüfung durch den Auftraggeber und Merge stehen aus. Der Ist-Aufwand steht in `docs/nachweise/stufe-1-ist-aufwand.md`, die Prüfzeit ist offen. Inhalte, Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-20 (S1-1b in `main`):** Der Stand der Stufe 1 in Abschnitt 3 nennt S1-1a und S1-1b als in `main` (Pull Request 2) und S1-2a als nächstes Paket. Inhalte, Größen und Spannen der Stufen sind unverändert.

**Nachtrag 2026-12-25 (E8 und G4):** Camunda hat am 2026-12-23 geantwortet; der Auftraggeber verzichtet auf die juristische Prüfung (E8). Angepasst sind der Stand der Stufe 0 (Abschnitt 3), G4 (Abschnitt 5), das Lizenzrisiko und der Stand der offenen Punkte (Abschnitt 9). Inhalte, Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-25 (E10 und E-S1-1):** E10 ist verneint. Ab S1-2a merged Claude die Pakete selbst, die Prüfung durch den Auftraggeber folgt nach dem Merge (E-S1-1); das Risiko der Prüfung durch eine Person (Abschnitt 9) nennt die neue Regel. Inhalte, Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-25 (S1-2a geplant):** Der Plan steht in `docs/superpowers/plans/2026-12-25-s1-2a-arbeitspakete.md`. S1-6a nennt den Editor mit Vorschau. Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-25 (Funde aus S1-2a):** Bäume haben höchstens 50 Ebenen (Konzept 4.1, Entwurf S1-2a Abschnitt 10). Vor S1-7 sind vier Punkte zu klären: Seiten und Textlänge in Kindtickets, Kommentaren und Historie; Kennzeichnung eines vom Agenten bearbeiteten menschlichen Kommentars; Ablehnung eines unpassenden `Accept` vor dem Schreiben in `identity` und `project`; Verantwortliche, die durch geänderte Rechte die Sicht verlieren. Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-25 (S1-2a abgeschlossen):** Der Stand der Stufe 1 (Abschnitt 3) nennt S1-2a als gebaut. Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-25 (S1-2b abgeschlossen):** Der Stand der Stufe 1 (Abschnitt 3) nennt S1-2b als gebaut. Vor S1-7 ist zusätzlich zu klären: Größe eines Anfragekörpers, Agentensperre auf den Verwaltungspfaden der Felder, Zeitlimit der Feldtyp-Migration. Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-26 (S1-3 abgeschlossen):** Der Stand der Stufe 1 (Abschnitt 3) nennt S1-3 als gebaut. S1-4 erbt drei Punkte: Das Umstellen braucht Historie und Handelnden, soll auch auf eine andere Definition führen und sperrt das Ticket vor der Ablaufzeile. Vor S1-7 ist zusätzlich zu klären, dass `canDeployWorkflows` die Sperre für Agenten beachtet. Vor der ersten Auslieferung ist festzuhalten, dass ein alter Server vor dem Aktualisieren gestoppt wird (V0026). Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-26 (S1-5 abgeschlossen):** Der Stand der Stufe 1 (Abschnitt 3) nennt S1-5 als gebaut. S1-6a erbt Revisionen je Zeile, Sortieren nach freien Feldern und gespeicherte Filter; S1-7 erbt Abfragen durch Tokens. Mit den Performance-Gates ist die erste Suche nach Relevanz über einen großen Bestand zu messen; sie kann bei kaltem Speicher die Grenze von 5 Sekunden erreichen. Beim Aktualisieren warten Schreibzugriffe während V0027 (gemessen 3,5 bis 8,8 Sekunden bei 100 000 Tickets), und nach einem Wechsel der Hauptversion von PostgreSQL ist der Volltext neu zu füllen. Größen, Spannen und Reihenfolge der Stufen sind unverändert.

**Nachtrag 2026-12-26 (S1-7 Teil 1 abgeschlossen):** Der Stand der Stufe 1 (Abschnitt 3) nennt den ersten Teil von S1-7 als gebaut; das Paket bleibt bis zum zweiten Teil offen. S1-9 erbt: Zeitgrenze für ganze Anfragen im Proxy, Hinweis, dass Basic-Anmeldung im Proxy die Oberfläche aussperrt, und Protokollstufe von Tomcat. S1-12 erbt: Ratenbegrenzung je Token (ein einzelner Token kann den Server mit vielen großen Tickets rund 30 Sekunden aufhalten), Suchplätze und Größe des Verbindungspools, Dauer der Token-Auswahl bei langer Historie, Aufräumen lange beendeter Tokens und ihrer Nutzung, erneute Messung der Suche für eng zugeschnittene Tokens. Vor einer Oberfläche für die Historie braucht es einen Abruf einzelner Einträge, denn Werte über 1 000 Zeichen kommen gekürzt. S1-6a erbt die Projekteinstellungen, die auf schmalen Bildschirmen breiter als das Fenster sind. Größen, Spannen und Reihenfolge der Stufen sind unverändert.
