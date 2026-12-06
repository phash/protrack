# Protokoll der Experten-Runde zum ProTrack-Konzept

Datum: 2026-12-01 · Gegenstand: `docs/konzept.md` (Version 1) · Ergebnis: `docs/konzept-v2.md`

## Teilnehmer

| Rolle | Modell | Runde 1 | Runde 2 |
|---|---|---|---|
| Software-Architekt (Datenmodell, PostgreSQL, Skalierung) | `mammouth-ai/gpt-6.2-sol` | `r1-gpt.md` | **ausgefallen** |
| BPMN-Engine und Plugin-Sicherheit | `mammouth-ai/grok-4.7` | `r1-grok.md` | `r2-grok.md` |
| Projektleiter/PMO und Produktmanager | `mammouth-ai/deepseek-v4-pro` | `r1-deepseek.md` | `r2-deepseek.md` |
| Moderator mit eigener Stimme, Autor von Version 1 | Claude | – | `r2-moderator.md` |

**Ausfall:** Der Aufruf von `gpt-6.2-sol` in Runde 2 scheiterte mit
`Budget has been exceeded! ... Current cost: 4.296342, Max budget: 3.0` (Budgetgrenze des
Mammouth-Testkontos). Die Stimme des Architekten fehlt in Runde 2. Seine Positionen aus Runde 1 sind
berücksichtigt, aber er konnte nicht auf die Thesen und Gegenargumente antworten.

Ablauf: Runde 1 = drei unabhängige Gutachten ohne Kenntnis voneinander. Runde 2 = jeder liest alle
Gutachten plus Konsensliste und Thesen des Moderators und nimmt zu zehn strittigen Punkten Stellung.

## Konsens nach Runde 1 (ohne Widerspruch in Runde 2)

- Plugin-Stufe 3 (WASM im Kern) ist nicht Teil von 1.0.
- Eigener Expression-Manager mit AST-Positivliste; Flowable-REST, IDM, Modeler-UI nicht ausliefern.
- `StatusProjector` als einzige Schreibstelle für den Status; geschützte Felder für Aktionen und Plugins gesperrt.
- Plugin-UI auf eigener Origin, Sandbox ohne `allow-same-origin`, kurzlebiges gebundenes Token,
  Schnittmenge aus Plugin-Grant und Principal, erneute Freigabe bei Rechte-Erweiterung.
- `If-Match`/`412`, Idempotenzschlüssel, Webhooks mindestens einmal, SSE nur als Invalidierung.
- Versionierte SQL-Leseviews je Modul, Rechte in SQL vor Sortierung und Paginierung.
- Freie Felder: JSONB als Schreibmodell, typisierte Suchtabellen, PQL-Limits.
- SLA der einfachen Stufe als Scanner statt Timer je Ticket.
- Ist-Felder, Gliederungsnummer, definierter Baseline-Umfang.
- Lastprofil ab Stufe 0, Incident-Betrieb für Workflows ab Stufe 1.
- SAML, SCIM, OpenSearch nicht in 1.0.

## Strittige Punkte und Entscheidung

| Punkt | Positionen | Entscheidung für Version 2 |
|---|---|---|
| K1 Zeitpunkt der Terminrechnung | gpt: synchron mit Grenze, sonst asynchron. grok: Transition hält nie Planungssperre. Claude: nach Auslöser trennen. grok und deepseek in Runde 2: Claudes Trennung plus Größengrenze und Sperrtrennung. | Direkte Planungsänderung synchron, projektintern, Sperre vor dem Lesen, bis zu gemessener Grenze. Alles andere über Outbox. Planrevisionen. |
| K2 Projektübergreifende Abhängigkeiten | v1: sofort durchschreiben. gpt: zunächst gar nicht. deepseek: mit Protokoll und Benachrichtigung. Claude: lose Kopplung mit „ausstehender Auswirkung". | Lose Kopplung (grok und deepseek stimmen zu). Zusatz deepseek: Eintrag im Änderungsprotokoll, Markierung als Baseline-Abweichung, Standard ist manuelle Übernahme. |
| K3 Granularität | v1: Tage. deepseek: Stunden. Claude: intern Minuten, Anzeige Tage. | Intern Minuten, Kalender mit Arbeitszeitfenstern, eine Zeitzone je Projekt (einstimmig). Argument grok: späterer Wechsel wäre Umdeutung jeder gespeicherten Dauer. |
| K4 Ressourcenmodell | deepseek: voll inklusive effort-driven. Claude: Datenmodell voll, Rechnung nur feste Dauer. grok: Claudes These, alles Weitere wäre zweiter Scheduler. deepseek Runde 2: akzeptiert, verlangt aber, dass Abwesenheit Termine verschiebt. | Datenmodell vollständig. Rechnung „feste Dauer". **Kompromiss des Moderators:** Bei genau einer zugewiesenen Person gilt als Kalender die Schnittmenge aus Projekt- und Personenkalender. Bei mehreren Personen Warnung. Kein Leveling. Strittig geblieben zwischen grok und deepseek. |
| K5 Reihenfolge der Stufen | deepseek: PM-Tiefe früher. Claude: 0 bis 6, PM-Tiefe vor vollem BPMN-Editor. | Claudes Reihenfolge (grok und deepseek stimmen zu). Zusatz deepseek: Ist-Felder ab Stufe 1, Import früher. MS-Project-Austausch liegt nun in Stufe 3, CSV-Import in Stufe 1. |
| K6 Flowable je Ticket | Claude (zugespitzt): einfache Workflows ohne Engine-Instanz, eigener Zustandsautomat. grok und deepseek: ablehnen, zwei Semantiken machen die Status-Invariante unprüfbar. | **These des Moderators verworfen (0:2).** Ein Ausführungspfad. Hartes Zeilenbudget je offenem Ticket. Zustandsautomat nur als gemessene Ausnahme, falls der Lasttest mit 1 Mio. offenen Tickets scheitert. |
| K7 Workflow-Änderung bei offenen Tickets | v1: automatisches Mitwandern. grok: nur expliziter Auftrag. Claude: „auf N offene Tickets anwenden" mit Dry-Run. | Claudes Variante mit groks Einschränkung: Anwenden nur für Tickets ohne Blocker, Rest bleibt auf alter Version und steht in der Blocker-Liste. |
| K8 Mitgelieferte Erweiterungen | v1: im Prozess. grok: alle Parser in Kindprozess. Claude: nur Importer in Kindprozess. deepseek: Claudes Variante. | Importer als Kindprozess. Git-Webhooks (signiertes JSON) im Prozess. **Kompromiss:** MIME-Parsing des E-Mail-Eingangs im Kindprozess, stapelweise. Kein Dauerdienst. |
| K9 Sprint-Termine | v1: reine Anzeige. deepseek: müssen einfließen. Claude: abgeleitete Termine, fließen in Rollup. | Claudes Variante (einstimmig). |
| K10 Sichtbarkeit und Terminbeziehungen | gpt und grok: nur gleiche Leseregel. deepseek: zu restriktiv, anonyme externe Abhängigkeit reicht. | **Geteilt entschieden:** Eltern-Kind mit Rollup nur bei gleicher Leseregel, sonst zählt das Kind nicht im Rollup. Abhängigkeiten über Sichtbarkeitsgrenzen erlaubt, als anonyme externe Abhängigkeit mit loser Kopplung, eigenes Recht zum Anlegen. |
| BPMN-Profil 1.0 | grok: Call Activities, Signal, Message, Event-Subprozesse, nicht unterbrechende Boundarys streichen. deepseek: Call Activities nötig für gemeinsame Freigabe-Teilprozesse. | groks reduziertes Profil. **Beitrag des Moderators:** wiederverwendbare Workflow-Bausteine, die beim Deployment in das Modell eingesetzt werden. Erfüllt deepseeks Bedarf ohne Kindinstanzen. |

## Neue Punkte aus Runde 2

- grok: periodischer Abgleich `status_id` gegen aktive Execution; Abweichung wird gemeldet, nie still korrigiert.
- grok: Aufbewahrungsregeln für Engine-Tabellen (`ACT_RU_JOB`, `ACT_GE_BYTEARRAY`), History-Level `none`.
- deepseek: dokumentierter Parallellauf beim Wechsel von MS Project oder Jira.
- deepseek: Akzeptanzkriterium für Bedienbarkeit des GANTT und Rückgängig-Funktion.

Alle vier sind in Version 2 aufgenommen.

## Nicht übernommen

- deepseek: effort-driven Rechnung und Task-Typen als Rechenmodi in 1.0 (nur Datenmodell).
- deepseek: MS-Project-Import bereits in Stufe 2 (liegt in Stufe 3; Stufe 2 ist bereits die größte).
- grok: Git-Webhooks im Kindprozess (signiertes JSON mit Größengrenze gilt als gewöhnliche Eingabe).
- grok: Vier-Augen-Prinzip als Pflicht (ist konfigurierbar, Standard aus; Kleininstallationen haben einen Admin).
- gpt: projektübergreifende Abhängigkeiten ganz verschieben (lose Kopplung löst Sperr- und Rechteproblem).

## Kosten

Runde 1: etwa 0,30 $. Runde 2: etwa 0,15 $ (zwei von drei Aufrufen). Das Testkonto meldet danach
4,30 $ Verbrauch bei 3,00 $ Budget; weitere Aufrufe sind bis zur Erhöhung des Budgets nicht möglich.
