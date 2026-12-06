## 1. Befunde

1. **§§ 6.1, 11.2 – Terminrechnung verlängert Schreibtransaktionen unkontrolliert.** Die Rechenzeit im Speicher sagt nichts über Sperrwartezeit und das Schreiben Tausender Zeilen aus. Zudem können zwei gleichzeitig eingefügte Kanten einzeln gültig sein und zusammen einen Zyklus bilden. **Änderung:** Zunächst nur projektinterne Planung. Abhängigkeiten, Hierarchie und Kalender unter derselben projektbezogenen Transaktionssperre ändern; Sperre vor dem Lesen des Graphen nehmen, dann validieren und rechnen. Die synchrone Netzgröße anhand gemessener Transaktionsdauer begrenzen. Größere Netze später außerhalb der Schreibtransaktion rechnen und Ergebnisse nur bei unveränderter Eingaberevision atomar veröffentlichen; Board und GANTT zeigen dieselbe berechnete Revision samt Hinweis auf ausstehende Neuberechnung.

2. **§§ 6.1, 9 – Sichtbarkeit endet nicht an der Ticketgrenze.** Termine an anonymen Kanten und Rollups mit verborgenen Kindern verraten geschützte Informationen; projektübergreifende Folgeänderungen umgehen das Planungsrecht. **Änderung:** Abhängigkeiten und terminwirksame Eltern-Kind-Beziehungen zunächst nur zwischen Tickets mit derselben wirksamen Leseregel erlauben. Änderungen der Leseregel müssen betroffene Beziehungen mitvalidieren. Projektübergreifende Terminwirkung erst mit expliziter Freigabe beider Projekte und definiertem Widerruf zulassen.

3. **§§ 3.1, 5.1–5.5, 15 – BPMN-Status und Migration haben keinen eindeutigen Vertrag.** Ein End-Event betritt keinen Status-Task; ein identischer Statusschlüssel belegt keine kompatiblen aktiven Tasks, Timer oder Variablen. **Änderung:** End-Events explizit einem Endstatus zuordnen; letzten erreichten Status während modellierter Wartephasen beibehalten. Instanzen standardmäßig an ihre Definition binden. Migration nur explizit nach Prüfung der aktiven Ausführungszustände, mit Ergebnis je Ticket. Spike 0 muss den gemeinsamen Rollback von Engine, Ticket und Outbox sowie Rennen zwischen Timer, Transition und Migration mit zwei Knoten nachweisen. Die konkret gewählte Flowable-/Spring-/JDK-Kombination dabei verifizieren; ihre Kompatibilität ist hier nicht geprüft.

4. **§§ 3.2, 4.1, 8 – Tabellenverbot und modulübergreifendes PQL kollidieren.** REST-Aufrufe je Treffer oder nachträgliche Rechtefilterung machen Listen teuer und Pagination unzuverlässig. **Änderung:** Schreibhoheit explizit festlegen: `workitem` besitzt Identität und Hierarchie, `workflow` die Statusprojektion, `planning` Planungsdaten und Kanten, `agile` Sprint und Rang. Module veröffentlichen versionierte SQL-Leseviews; `query` darf nur diese verbinden. Berechtigungen vor Sortierung, Pagination und Aggregation in SQL anwenden. Operative Ansichten lesen vom Primärsystem.

5. **§§ 4.3, 8 – Freie Felder machen die Abfragelast unberechenbar.** Volltextsuche ist keine Teilstringsuche; ein Ausdrucksindex je administrativ markiertem Feld erzeugt unbeschränkten DDL- und Schreibaufwand. **Änderung:** JSONB mit unveränderlichen Feld-IDs als Schreibmodell behalten. Selektiv freigegebene Zahlen-, Datums- und Auswahlfelder transaktional in typisierte Suchtabellen mit gemeinsamen Indizes projizieren. Feldtypwechsel als Migration behandeln. PQL erhält Limits für Ergebnismenge, Ausdruckskomplexität und Laufzeit; nicht unterstützte Filter werden explizit abgelehnt.

6. **§§ 3.2, 6.4, 10.1, 11.3 – Zustellung und Schreibkonflikte sind undefiniert.** Pub/Sub kann Nachrichten verlieren; Webhook-Wiederholungen können Aktionen doppelt auslösen. **Änderung:** Schreibkommandos prüfen `If-Match` bzw. eine passende Aggregatrevision und liefern bei Konflikt `412`. Wiederholbare Kommandos erhalten Idempotenzschlüssel. Webhooks liefern mindestens einmal mit stabiler Zustell-ID, befristeter Worker-Reservierung und ohne globale Reihenfolgegarantie. SSE sendet nur Invalidierungen; bei Wiederverbindung oder erkanntem Ausfall laden Clients autorisierte Ansichten neu.

7. **§§ 3.1, 4.4, 11, 14–15 – Die Großbetriebsfreigabe kommt zu spät.** Nutzerzahl und Hardware allein belegen keine Tragfähigkeit; gerade Hotspots, offene BPMN-Instanzen und Historienwachstum fehlen im Lastprofil. **Änderung:** Ab Stufe 0 ein reproduzierbares Lastprofil mit Datenbestand, heißem Projekt, Timer-Spitzen und parallelen SSE-Verbindungen festlegen. Vor Stufe 2 Budgets für p95/p99, Sperrwartezeit und Job-Rückstand messen. Die Historienstrategie für L samt Aufbewahrung und Löschkosten am Zielvolumen entscheiden, statt Partitionierung gleichzeitig auszuschließen und vorauszusetzen.

## 2. Fehlt

- **Datenbank-Invarianten:** Eindeutigkeit von `(project_id, number)`, projektkonsistente Eltern- und Sprint-Fremdschlüssel, atomare Nummernvergabe und genau eine globale Workflow-Bindung je Typ trotz nullable `project_id`.
- **Planungssemantik:** Kalender für projektübergreifenden Versatz, Start-/Endgrenzen, widersprüchliche Fixtermine und Bezugspunkt der Rückwärtsrechnung bei mehreren Endknoten.
- **Rangfolge:** Geltungsbereich des Rangs definieren; konkurrierende Verschiebungen und Rebalancing über dieselbe Listenrevision koordinieren.
- **Wiederanlauf:** RPO/RTO festlegen, PostgreSQL und Anhänge auf einen gemeinsamen Wiederherstellungspunkt bringen und Restore samt Engine-Jobs regelmäßig proben.
- **Engine-Upgrades:** Engine-Schemamigration einem einzigen Prozess zuweisen; Mischbetrieb nur nach Kompatibilitätstest, andernfalls dokumentiertes Wartungsfenster.

## 3. Streichen oder verschieben

- Projektübergreifende Terminfortschreibung und Portfolio erst nach stabiler projektinterner Planung.
- OpenSearch nicht als 1.0-Pflicht; erst bei nachgewiesenem PostgreSQL-Engpass.
- Synchrone WASM-Hooks und Plugin-PQL-Funktionen aus 1.0 nehmen; externe Integrationen zuerst im Betrieb erproben.

## 4. Größtes Risiko

Dass eine einzelne Terminänderung über große, gekoppelte Netze so viele Schreibsperren hält, dass auch alltägliche Ticket- und Workflow-Operationen ins Stocken geraten.
