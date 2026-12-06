## 1. Bewertung zu G1 bis G4

Basis: [g2-claude.md](file:///home/manuel/claude/protrack/docs/review-v3/g2-claude.md#L1-L34)

- **G1 (Freigaberegeln statt paralleler Gateways) – Zustimmung:** Das Streichen paralleler Gateways macht die Status-Invariante konstruktiv sicher und verhindert verwaiste Nebenaufgaben. Auf deinen Selbsteinwand: Funktional ist das tatsächlich ein erweiterter Zustandsautomat im BPMN-Format. Kommuniziere das offen („BPMN-Subset für Einzel-Token“), denn Service-Aktionen, Timer und `bpmn-js` liefern trotzdem echten Mehrwert.
- **G2 (Spike für K6) – Korrektur:** Zu **(a)**: Bedingungen, Rollenfilter und Board-Zug nutzen gemeinsam `TransitionCatalog`, AST-Prüfer und `StatusProjector`, sodass nur die Token-Ablage doppelt existiert. Zu **(b)**: Der Wechsel einfach → voll entspricht ohnehin einer Batch-Migration auf `status_{schlüssel}`. **Entscheidungsregel:** Always-Flowable gewinnt nur, wenn bei 1 Mio. offenen Tickets p95-Transitionen im Zielbudget bleiben und kein relevanter Migrations- oder Betriebsmehraufwand gegenüber dem Zustandsautomaten entsteht.
- **G3 (Ein Scheduling-Pfad mit Kurz-Warten) – Korrektur:** Erstens bindet synchrones Kurz-Warten auf den Outbox-Worker bei Lastspitzen Web-Threads und erzeugt bei schnellen Folge-Drags `202`/Revisions-Flimmern. Zweitens taugen Planrevisionen nicht direkt für **Rückgängig**, weil sie abgeleitete Gesamtzustände sind und ein Zurückrollen parallele Änderungen anderer Nutzer überschriebe. Undo muss stattdessen die einzelne Eingabe-Mutation auf dem aktuellen Stand invertieren.
- **G4 (Gerüste sofort, Features später) – Zustimmung:** Das frühe Einziehen von `security_level_id`-Spalte, SQL-Rechteprüfung, i18n-Keys und strukturiertem Abfragemodell ist günstig und verhindert teure Querschnitts-Umbauten. Entscheidend bleibt, dass weder ticketweise Sichtbarkeits-UI noch zweite Sprache oder PQL-Parser den Beweisstand verzögern.

## 2. Stufenplan für 1 bis 3 Personen

- **Stufe 0 – Spikes & Fundament:** Modul-Tabellen, K6-Spike (Flowable vs. Zustandsautomat), G3-Worker-Latenztest, SQL-Rechte- und i18n-Gerüst, Lastprofil.
  Beweist: Status-Invariante, 10k-Architekturgrenze und Scheduling-Latenz tragen vor der Feature-Arbeit.
- **Stufe 1 – Kern-Tracker:** Projekte, feste Typen, `StatusProjector`, einfache Workflows (Listen-Editor), Kanban-Board, Tabelle, Filter-Baukasten.
  Beweist: Alltagstauglicher Issue-Tracker auf physisch getrennten Modultabellen.
- **Stufe 2 – Gemeinsame Datenbasis:** `work_item_schedule`, Projektkalender, EA-Abhängigkeiten, CPM-Worker, GANTT, Rollup, Backlog, Sprints mit abgeleiteten Terminen.
  Beweist: Kernnutzen – Board/Sprint und GANTT arbeiten konsistent auf denselben Daten.
- **Stufe 3 – Planungs- und Team-Praxis:** Freigaberegeln (G1), Soll-Ist, eine Baseline, Zuweisung mit Abwesenheitswarnung, Burndown/Velocity, OIDC und lokale 2FA.
  Beweist: Produktiver Einsatz für Software-Teams mit verbindlicher Terminsteuerung.
- **Stufe 4 – BPMN-Subset & Erweiterbarkeit (Version 1.0):** `bpmn-js`-Editor im Profil ohne Parallel-Gateways, Timer-Boundarys, Migration, Webhooks/OAuth2 + CSP-Sandbox-UI-Plugins, Git-Webhooks, CSV-Import, DE+EN, Backup/Restore-Probe.
  Beweist: Vollständiges, erweiterbares 1.0-Produkt für 1–3 Entwickler ohne Großbetriebs-Ballast.
- **Stufe 5 – [Nach 1.0] Großbetrieb & PMO-Vollausbau:** PQL-Textsyntax, `field_value_*`-Suchtabellen, ticketweise Sichtbarkeits-UI, mehrere Baselines, Portfolio-Roadmap, MS-Project-/Jira-Importer, parallele BPMN-Gateways/Call Activities, Cluster/Valkey/Helm, WASM-Hooks.
  Beweist: Ausbau für PMO-Tiefe und Stufe-L-Cluster ohne 1.0 zu blockieren.

## 3. Meinungsänderung und Konstante

- **Meinung geändert:** Bei **G4** nehme ich meinen Vorschlag zurück, SQL-Sichtbarkeitsgerüst, i18n-Infrastruktur und Abfragemodell aus Stufe 1 zu streichen – solange nur die Gerüste ohne konfigurierbare UI-Features gebaut werden, wären spätere Querschnitts-Umbauten teurer als der Vorabaufwand.
- **Dabei bleibe ich:** Bei **K6/G2** halte ich an der Skepsis gegen Flowable-Instanzen für triviale Board-Tickets fest: Gerade ein 1–3-Personen-Team sollte sich die Engine-, Tabellen- und Migrationslast auf 80 % der Standardtickets sparen, solange der Stufe-0-Spike keine praktische Kostenneutralität beweist.
