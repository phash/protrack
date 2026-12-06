## 1. Widersprüche und Lücken in V2

Grundlage: [konzept-v2.md](file:///home/manuel/claude/protrack/docs/konzept-v2.md#L1-L824)

1. **Schreibhoheit gegen gemeinsame Tabelle `work_item` (3.1, 3.2, 4.1, 6.2, 6.5)**
   - **Problem:** Vier Module (`workitem`, `workflow`, `planning`, `agile`) beanspruchen laut 3.2 Schreibhoheit über Spalten derselben Tabelle `work_item` (`status_id`, `start_at`, `rank`, `title`). Das verletzt Modulgrenzen (ArchUnit/Spring Modulith). Zudem sperrt PostgreSQL zeilenweise: Massenupdates durch `planning` blockieren parallele Status- oder Titel-Edits, obwohl 3.3/6.2 genau diese Sperrkopplung ausschließen wollen. Außerdem schreibt 6.5 beim Statuswechsel auf `actual_*` (`planning`), obwohl Transitionen keine Planungssperre nehmen dürfen.
   - **Vorschlag:** `work_item` physisch je Modul aufteilen (`work_item`, `work_item_schedule`, `work_item_workflow`, `work_item_agile`), Leseviews erst in `query` joinen und `actual_*` per Outbox-Event mit Überschreib-Flag aktualisieren.

2. **Eine `revision` gegen asynchrone Hintergrundschreiber (3.3, 4.1, 6.2, 7)**
   - **Problem:** `work_item` hat eine einzige `revision` für `If-Match`/`412`. Asynchrone Planungsaufträge (6.2), LexoRank-Rebalancing (7) oder Workflow-Aktionen erzeugen beim Hochzählen massenhaft `412`-Konflikte bei gleichzeitig editierenden Nutzern – oder umgehen die Revision und brechen die optimistische Sperre. Unklar bleibt in 7 auch, wie LexoRank-Rebalancing „unter derselben Revision" konkurrierende Sortierungen abfängt.
   - **Vorschlag:** Getrennte Revisionen je Änderungsdomäne (Inhalt/Felder, Plan/Termine, Listen-Rang) oder Teilressourcen-ETags.

3. **Status-Invariante gegen Nebenaufgaben und Service Tasks (5.2, 5.4, 5.6, 5.7, 5.9)**
   - **Problem:** 5.2 verlangt synchronen Hauptpfad und exakte `status_id`/Token-Gleichheit. Bei parallelen Gateways mit Nebenaufgaben (5.4) blockiert ein Join nach einem Boundary-Event oder einer Transition jedoch den Haupt-Token *zwischen* zwei Status-Tasks (Invariante gebrochen) oder lässt verwaiste Aufgaben offen (sprengt das 1-Execution-Budget in 5.6). Bei Outbox-Service-Tasks (5.7) steht die Engine zudem schon im Ziel-Status, bevor Fehler auftreten – die Engine-Konsole (5.9) sieht sie nicht.
   - **Vorschlag:** Nebenaufgaben in 1.0 als eigene Ticket-Checkliste außerhalb der BPMN-Execution führen; 5.9 auf Outbox + Engine-Jobs vereinheitlichen.

4. **Sichtbarkeit zerstört Rollup und projektinternes CPM (6.1, 6.3, 6.4)**
   - **Problem:** Kinder mit anderer Leseregel fallen aus dem Rollup und werden als „nicht im Rollup" markiert – das leakt ihre Existenz und verfälscht Container-Daten selbst für Berechtigte. Abhängigkeiten über Sichtbarkeitsgrenzen im selben Projekt „lose wie in 6.3" zu behandeln, bricht zudem automatisches CPM (6.1).
   - **Vorschlag:** In 1.0 Sichtbarkeit nur je Projekt oder mit strikter Vererbung (Kind nie restriktiver als Container).

5. **Eigentum und Backfill der Suchtabellen (3.2, 4.3)**
   - **Problem:** 3.2 ordnet Suchtabellen `query` („liest nur") zu, 4.3 schreibt aber synchron mit `work_item.custom` in `field_value_*`. Zudem fehlt ein Backfill-Auftrag, wenn ein bestehendes Feld nachträglich filterbar wird.
   - **Vorschlag:** `workitem` als Eigentümer der `field_value_*`-Tabellen festlegen (Leseview für `query`) plus asynchronen Reindex-Auftrag bei Freigabe.

6. **Zwei Zuweisungsmodelle (4.1, 6.6, 6.8, 8)**
   - **Problem:** `work_item.assignee_id` (1:1) steht unverbunden neben `assignment` (m:n mit Einheiten, Teams, Sachmitteln). PQL (`assignee = currentUser()`), Board und Personenkalender widersprechen sich bei Mehrfachzuweisungen.
   - **Vorschlag:** `assignee_id` streichen und über `assignment` (mit abgeleiteter View-Spalte) vereinheitlichen oder strikt als nicht-planungsrelevanten „Verantwortlichen" trennen.

7. **Plugin-UI mit „eigener Origin" gegen Kleininstallation (1.3, 10.2, 11.1)**
   - **Problem:** `sandbox="allow-scripts"` ohne `allow-same-origin` erzwingt bereits eine opake Origin. Eine echte zweite Origin erfordert bei Docker Compose (1.3) zusätzliche Subdomains, Reverse-Proxy- und TLS-Konfiguration.
   - **Vorschlag:** Integrierte UI-Plugins über opake Sandbox-Origin von einem cookielosen Endpunkt ausliefern; eigene Origin nur für extern gehostete Plugins fordern.

8. **Wiedereröffnen & Kindprozesse im App-Pod (5.6, 10.3, 11.1, 11.3)**
   - **Problem:** 5.6 löscht ungenutzte Deployments bei History `none`; beim Wiedereröffnen ist offen, welche Version startet, falls der alte End-Status in der aktuellen Version fehlt. Zudem riskieren MPXJ-JVM-Kindprozesse im 8-GB-App-Pod (Stufe L) OOMKills für alle Pod-Nutzer.
   - **Vorschlag:** Wiedereröffnen an aktive Projektversion mit Pflicht-Mapping binden; Importer ab Stufe M/L als getrennten Worker-Job betreiben.

## 2. Wo die Experten-Runde falsch entschieden hat

Grundlage: [protokoll.md](file:///home/manuel/claude/protrack/docs/review/protokoll.md#L1-L73)

1. **K6 (Flowable für jedes Ticket, 0:2 gegen Claude):** Trivial-Workflows (80–90 % aller Entwickler-Tickets) zahlen volle Engine-, Migrations- und Lastkosten ohne BPMN-Nutzen. Zwei Semantiken entstehen nicht, wenn einfache Statuswechsel denselben `StatusProjector` und AST-Prüfer nutzen und Flowable erst bei echten BPMN-Elementen (Timer, Gateways) startet.
2. **K4 (Personenkalender nur bei einer Zuweisung):** Wird eine zweite Person zugewiesen, ignoriert die Rechnung plötzlich den Urlaub der ersten und zieht das Enddatum *vor*. In 1.0 besser komplett auf Personenkalender in der Terminrechnung verzichten und Abwesenheiten einheitlich als Warnung anzeigen.
3. **K1 (Dualer Modus synchron/asynchron nach Größengrenze):** Eine Größengrenze spaltet identische Planungsaktionen in zwei UX-, Undo- und Testpfade. In-Memory-CPM für ein Projekt (auch 5 000 Vorgänge) dürfte in Kotlin im Millisekundenbereich liegen (nicht gemessen, in Stufe 0 zu verifizieren); ein einheitlicher Modus (synchron mit hartem Netzlimit oder konsequent asynchron) ist robuster.
4. **BPMN-Profil 1.0 (Bausteine per Deployment-Einsetzung):** Makro-Expansion löst Wartung nicht: Ändert sich ein Baustein, müssen alle einbettenden Workflows neu deployt und migriert werden. Besser in 1.0 weglassen und erst echte Call Activities nachrüsten.

## 3. Machbarkeit

Ohne ein mehrjährig finanziertes 6–10-köpfiges Kernteam ist der 1.0-Umfang für ein Open-Source-Projekt **nicht realistisch**. ProTrack baut vor 1.0 gleichzeitig einen Jira-Klon (PQL, freie Suchtabellen, Scrum, Sichtbarkeitsstufen), einen MS-Project-Klon (Minuten-Kalender, 4 Abhängigkeitsarten, Baselines, Auslastung, MPXJ) und eine BPMN-Plattform (Flowable-Profile, Migration, Incident-UI, Plugins) samt 10 000-Nutzer-Betrieb.

**Kleinster Beweisstand für den Kernnutzen:**
Ein gemeinsamer `WorkItem`-Baum (Phase/Epic → Story/Task/Bug + Meilenstein), bearbeitbar auf **einem** Board/Backlog und **einem** GANTT mit synchroner CPM-Rechnung (nur Ende-Anfang, ein Projektkalender, Rollup, abgeleitete Sprint-Termine). Status- oder Sprintwechsel aktualisieren sofort Container-Fortschritt und Meilenstein-Warnung im GANTT.

**Dafür aus Stufe 1 und 2 streichen:**
- **Stufe 1:** Flowable-Editor, Migration und Incident-UI (konfigurierbare Status-Graphen genügen vorerst), PQL-Compiler (einfacher Filter-Baukasten), ticketweise `security_level_id`, indizierte freie Felder (`field_value_*`), CSV-Rundlauf.
- **Stufe 2:** Agile Berichte (Burnup/CFD/Cycle-Time), Releases, Kalenderansicht, AA/EE/AE-Abhängigkeiten und Constraints, asynchrones CPM, Screenreader-Tabellenspiegelung des GANTT, Zweisprachigkeit ab Tag 1.

## 4. Drei Fragen an Claude

1. **Team und Zeithorizont (19.1):** Wie viele Vollzeit-Entwickler arbeiten wie lange bis 1.0? *(Bei einem 1–3-Personen-Team erzwingt das die Streichung von PQL, Migration und Großbetrieb vor 1.0.)*
2. **Erster Produktivnutzer:** Soll 0.2 zuerst ein Software-Team (Jira-Ablösung) oder ein PMO (MS-Project-Ablösung) überzeugen? *(Entscheidet, ob zuerst Board/Filter oder GANTT/Baselines tief ausgebaut werden.)*
3. **Treiber für Stufe L:** Gibt es für 1.0 einen realen Piloten mit 10 000 Nutzern und 1 Mio. offenen Tickets, oder ist das Vorsorge? *(Ohne Piloten entfallen die teuersten Architekturtreiber – Zeilenbudget, duales Scheduling, Cluster/Valkey – bis nach 1.0.)*
