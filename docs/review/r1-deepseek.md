## 1. Befunde

**1. Abschnitt 6.1 / Annahme 11 / Spalte `duration` in 4.1 — Planungsgranularität „1 Tag" blockiert echte Terminplanung.** Aufwand zählt in Stunden, Dauer aber nur in ganzen Arbeitstagen. MS Project und Primavera rechnen in Minuten/Stunden; Kurzläufer (Ops, Wartungsfenster, Teilzeit) sind nicht abbildbar, und das Verhältnis Dauer↔Aufwand wird unscharf. Änderung: kleinste Einheit Stunde (Standard), `duration` in Stunden speichern, Kalender mit Stundenauflösung. „In Tagen" nur als Anzeigeformat.

**2. Abschnitt 4.1 / 6.3 — Es gibt keine Ist-Felder (`actual_start`, `actual_end`, Restdauer).** `percent_done` allein erlaubt kein Soll-Ist und keine echte Baseline-Aussage. Jedes ernste PM-Werkzeug (MS Project, OpenProject, Primavera) führt Ist-Termine. Ohne sie ist „Baselines" in Stufe 2 bloß eine statische Kopie. Änderung: `actual_start_date`, `actual_end_date`, `actual_duration`, `remaining` als echte Spalten ab Stufe 1, Abweichung (Varianz) daraus ableiten.

**3. Abschnitt 4.1 `ASSIGNMENT` / 6.3 — Ressourcenmodell ohne Einheiten, ohne Aufwandssteuerung, ohne Task-Typen.** „Anteil je Person" ist ein Label, keine Kapazitätsrechnung. Es fehlen: Zuordnungs-Prozent, die Relationship Aufwand = Dauer × Einheiten (effort-driven), Task-Typen *feste Dauer / fester Aufwand / feste Einheiten* und Nicht-Personen- bzw. Team-Ressourcen. Ohne das bleibt „Auslastung" ein Histogramm statt Planungsgröße. Änderung: `assignment(units, allocation)`, Flag `effort_driven`, Task-Typ je Paket.

**4. Abschnitt 15 — Auslastung und Portfolio liegen in Stufe 5, hinter Plugins und Cluster.** Das ist die Kern-Differenzierung zu Jira; sie in die letzte Stufe zu legen, bedeutet, dass die Vorabversionen 0.1–0.4 genau das nicht zeigen, wofür die Zielgruppe (PMO) das Produkt kauft. Änderung: Auslastung + Portfolio in Stufe 3, IT-Großbetrieb/SAML/SCIM/WebAuthn nach hinten.

**5. Abschnitt 6.1 / Annahme 12 — Fremde Projekte werden bei der Neuberechnung stillschweigend verändert.** Ein Editor mit Planungsrecht an *einem* Paket löst in allen verbundenen Projekten Terminänderungen aus, ohne dortiges Planungsrecht und ohne benachrichtigten Verantwortlichen. Das ist für PMO-Governance inakzeptabel (unbeabsichtigte Baseline-Verstöße, kein Change-Request). Änderung: Änderungsprotokoll je betroffenem Projekt, Pflicht-Benachrichtigung des dortigen PM, optionaler Freigabezwang vor Übernahme fremder Änderungen.

**6. Abschnitt 6.2 — Sprint-vererbte Termine sind „reine Anzeige" und speisen weder Abhängigkeiten noch Rollup.** Damit spiegelt der Epic/GANTT-Zeitraum nicht die tatsächlich geplanten Sprint-Termine der Stories wider — genau das „GANTT und Board zeigen Auseinanderlaufendes", das 1.3 ausschließt. Änderung: Sprint-Termine müssen (mindestens als früheste/späteste Schranke) in die Container-Terminrechnung einfließen oder die Erbschaftsregel wird klar als Nicht-Kopplung dokumentiert und die Anti-Ziel-Formulierung angepasst.

**7. Abschnitt 6.3 — Baselines sind unterdefiniert.** Nicht spezifiziert: welche Felder gesichert werden (nur Termine, nicht Aufwand/Dauer?), Neu-Baselining, mehrere Baselines, Baseline-Rollup auf Phasen, Sichtbarkeit der Baseline in Auslastung. Änderung: Baseline-Scope explizit festlegen (Start, Ende, Dauer, Aufwand je Paket), Versionshistorie der Baselines, „Rebaseline" als beschriebene Aktion.

**8. Abschnitt 11.2 / 6.1 — „10 000 Pakete in Millisekunden beim Laden des ganzen Netzes" ist ungeprüft und unterscheidet nicht zusammenhängendes Netz vs. projektweiten Teilgraph.** Bei projektübergreifenden Abhängigkeiten und Advisory Locks ist die Neuberechnungsreichweite unklar. Ungeprüfte Schätzung; im Konzept als Annahme kennzeichnen und Stufe-0-Spike (b) auch auf teilweise verbundene Netze und Lock-Contention ausdehnen.

**9. Abschnitt 5.1 — Status-Kategorie vs. BPMN ist konzeptionell sauber, aber die einfache Stufe erzeugt trotzdem BPMN-Artefakte, deren Fehler (Endlosschleife, deadlock) „Einfach"-Nutzer nicht sehen.** Ein verklemmter einfacher Workflow blockiert dann ein kanban-Board. Änderung: der einfache Editor validiert serverseitig Erreichbarkeit eines End-Zustands und warnt bei nicht terminierenden Übergängen; kein stilles Deployment ungeprüfter Modelle.

**10. Abschnitt 9 / 4.1 — Kein WBS-/Struktur-Code (Gliederungsnummern) für klassisches PM.** Projektleiter referenzieren „AP 1.3.2", nicht PROJ-123. `path`/`ltree` liefert die Hierarchie, aber keine stabile, anzeigbare Gliederungsnummer. Änderung: `outline_number` je Container-Hierarchie berechnen und anzeigen; stabile Nummern über Umsortierung hinweg definieren.

## 2. Fehlt

1. **Kapazitäts-/Verfügbarkeitsmodell:** persönliche Kalender wirken in v1 nur in der Auslastung — Feiertage, Urlaub, Teilzeit (FTE) müssen in die Terminrechnung eingehen, sonst ist der kritische Pfad falsch.
2. **Änderungsmanagement/Planfreigabe:** Baselines ohne Freigabe-/Ampel-/Changeprozess sind für PMO ohne Aussagekraft.
3. **Zwei-Wege-Anbindung/Austausch jenseits MS-Project-XML:** Import aus OpenProject/Jira/CSV-Roundtrip und API-Synchronisation mit externen Schedulern sind für den Wechsel zu ProTrack entscheidend und nur stiefmütterlich erwähnt.
4. **Durchlaufzeit-/Termintreue-KPIs auf Portfolioebene:** Abschnitt 6.3 nennt eine Roadmap mit Meilensteinen, aber keine Kennzahlen (pünktlich geliefert, Meilenstein-Trend), die ein PMO täglich braucht.
5. **Rückrechnung bei neu geschätztem Restaufwand:** Wie wirkt sich eine Restaufwand-Änderung auf Dauer/Ende aus (effort-driven vs. feste Dauer)? Ohne diese Regel ist percent/remaining-Verhalten unvorhersehbar.

*sicherheitshalber:* die genauen Versionen (Flowable 8/Spring Boot 4) und die bpmn-js-Lizenzauflage habe ich nicht gegengeprüft; das Konzept weist sie selbst als zu prüfen aus.

## 3. Streichen oder verschieben

1. **Plugin-Stufe 3 (WASM-Server-Hooks) aus der Definition von 1.0 herausnehmen** — auf oberflächlich unreifer Laufzeit (Chicory) basierend, wird sie den Release nicht tragen. Als Post-1.0-Pfad führen.
2. **Signal-/Message-Events und Call Activities im BPMN-Profil (5.3) verengen** — der volle Umfang ist für v1 unnötig und erhöht das Migrations-/Korrektheitsrisiko. Kernprofil: User Tasks, exklusive/parallele Gateways, Timer, Service-Aktionen, Boundary Events.
3. **SAML/SCIM (9) streichen** — OIDC + LDAP decken den Bedarf bis weit über v1; WebAuthn kann TOTP ersetzen statt ergänzen.

## 4. Größtes Risiko

ProTrack will ein *echter* Scheduler sein, doch mit Tagesgranularität, fehlenden Ist-Daten und einem Label-statt-Kapazität-Ressourcenmodell (Befunde 1–3) liefert Version 1 nur einen „Jira-Klon mit GANTT-Ansicht" — und genau das wird die PMO-Zielgruppe als Erstes bemerken und ablehnen.
