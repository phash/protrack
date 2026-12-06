

<｜DSML｜_calls>

## 1. Stellungnahme K1 bis K10

**K1** Moderator / Position GPT teilweise / Vorschlag: Trennung nach Auslöser wie Claude, aber auch direkte Änderungen am Netz brauchen eine gemessene Größengrenze. Der Planer braucht das konsistente Ergebnis sofort, indirekte Auslöser (Status, Fortschritt, Restdauer) vertragen den Outbox-Auftrag. Ohne Größengrenze bei direkten Edits hält ein Balken-Zug an einem gekoppelten Netz immer noch die Sperre. Im Konzept festhalten: „Direkte Planungsänderungen rechnen synchron unter Projektsperre bis zu einer gemessenen Netzgröße; darüber und für indirekte Auslöser erfolgt ein Auftrag über die Outbox, jede Rechnung veröffentlicht eine Planrevision, Ansichten zeigen ‚Neuberechnung ausstehend'."

**K2** Moderator / Position Deepseek / Vorschlag: lose Kopplung wie Claude, aber die „ausstehende Auswirkung" muss in B im Änderungsprotokoll auftauchen und als Baseline-Abweichung markiert sein. Das löst Rechte, Sperren und Governance zugleich und erfüllt Deepseeks Pflicht-Benachrichtigung über die Vorschau. Automatische Übernahme projektbezogen abschaltbar lassen, aber Standard = Übernahme durch den Planer von B. Ab Stufe 2, exakt wie vorgeschlagen.

**K3** Moderator / Position Deepseek / Vorschlag: kleinste Einheit Stunde, `duration` in Stunden speichern, Kalender mit Stundenauflösung, „Tage" nur Anzeigeformat. Ein Tagesraster, das „Stunden später erlaubt", ist Selbstbetrug: Kopplungen, Kurzläufer und Dauer↔Aufwand müssten trotzdem sofort korrekt rechnen, sonst lohnt die spätere Umstellung niemand. Der Mehraufwand ist begrenzt, weil Minuten intern bleiben und die UI in Tagen rendert. Für ein PMO ist Tagesgranularität der sichtbarste Ablehnungspunkt, nicht ein Luxus.

**K4** Moderator / Position Deepseek / Vorschlag: Datenmodell vollständig (Einheiten je Zuweisung, `effort_driven`, Task-Typen), Effort-driven-Rechnung erst nach 1.0 — aber persönliche Kalender müssen in 1.0 Termine verschieben. „Feste Dauer" als einziger Rechenmodus bei gleichzeitig vollständigem Ist-Soll ist für ein PMO nur akzeptabel, wenn Abwesenheit den kritischen Pfad sichtbar verschiebt; genau das ist billig zu rechnen. Nur echtes Kapazitäts-Leveling (Überlast automatisch auflösen) bleibt nach 1.0. So wird aus „Jira mit GANTT" ein Planungswerkzeug, ohne die Engine jetzt voll ausbauen zu müssen.

**K5** Moderator / Position GPT teilweise / Vorschlag: Claudes Reihenfolge übernehmen, mit einer Verschiebung — Ist-Felder als Spalten bereits in Stufe 1, Austausch/MPXJ-Import in Stufe 2 statt 5. PM-Tiefe vor dem vollen BPMN-Editor ist richtig, denn PM, nicht Editor, ist der Kaufgrund; aber die Zielgruppe wechselt nur, wenn Import und Ist-Daten früh funktionieren. Lastnachweis bleibt als durchgehendes Gate ab Stufe 0 erhalten.

**K6** Moderator / Position Grok / Vorschlag: ein Ausführungspfad. Zwei Pfade (Zustandsautomat im Kern vs. Flowable) sind Selbstbetrug: genau die Status-Invariante, die das ganze Konzept trägt, wird mit zwei Semantiken unprüfbar, und der Wechsel „einfach zu voll" erzeugt den Massen-Instanz-Start, den wir vermeiden wollten. Stattdessen Groks Budget durchsetzen: eine Execution, ein Task, keine Identity-Links, keine Prozessvariablen je offenem Ticket; der einfache Editor emittiert nur minimale BPMN (User Tasks, exklusive Gateways). Damit tragen Millionen Tickets, ohne die Engine zu duplizieren.

**K7** Moderator / Position Grok / Vorschlag: Claudes Variante. Ein Kanban-Nutzer, der eine Spalte ergänzt, akzeptiert keine getrennte Migration; aber der Dry-Run vor dem Anwenden und die isolierte Fehlerbehandlung je Ticket sind Pflicht. Speichern gilt für neue Tickets, der Editor zeigt „auf N offene Tickets anwenden" mit Blocker-Liste (aktive Jobs, Kindinstanzen). Ohne K6-Dualbetrieb ist das im einfachen Fall ein reines Status-Mapping und sicher.

**K8** Moderator / Position Grok / Vorschlag: Claudes Kompromiss, mit einer Bedingung. Import/Export (Jira, MPXJ/CSV) ist kein Randfall, sondern die Einstiegshürde der Zielgruppe und muss verlustfrei und robust sein; der kurzlebige Kindprozess mit Speicher-/Zeitlimit deckt das, ohne das Anti-Ziel „App + DB" zu brechen. Git-Webhooks und E-Mail-Eingang bleiben im Prozess. Kein zusätzlicher Dauerdienst.

**K9** Moderator / Position Deepseek / Vorschlag: Claudes Variante annehmen. Abgeleitete Termine aus dem Sprint, die in den Container-Rollup einfließen und im GANTT markiert werden, erfüllen mein ursprüngliches Anliegen: Epic-Balken und Sprint-Termine laufen nicht auseinander. Nicht durch Vorgänger verschoben und als abgeleitet markiert ist die saubere Abgrenzung.

**K10** Moderator / Position GPT (abgeschwächt) / Vorschlag: nicht als pauschales Verbot übernehmen. Dass Abhängigkeiten nur zwischen gleichen Leseregeln erlaubt sind, blockiert alltägliche fachliche Abhängigkeiten über Sicherheitsgruppen hinweg und schadet dem Produktversprechen mehr als es schützt. Stattdessen: terminwirksame Beziehungen über verschiedene Leseregeln erlaubt, aber der fremde Knoten erscheint als anonyme „externe Abhängigkeit" ohne Inhalt und ohne Rollup-Leak — kombiniert mit K2-Freigabe. Das schließt das Informationsleck, ohne legitime Verknüpfungen zu verbieten.

## 2. Widerspruch

**W1 (gegen GPT Befund 2 / K10):** „Nur gleiche Leseregel" ist überzogen. Es kauft Sicherheit mit der Funktion, für die man das Werkzeug kauft. Die anonyme-externe-Abhängigkeit plus K2-Freigabe ist billiger und richtiger.

**W2 (gegen Grok, Streichen 1):** Call Activities, Signal-, Message-Events und Event-Subprozesse pauschal aus dem 1.0-Profil zu werfen ist zu teuer. Gemeinsame Freigabe-Teilprozesse sind Standard im klassischen PM; die Invariante „Status-Tasks nur auf dem Hauptpfad, genau ein Token" begrenzt das Risiko bereits, ohne die Ausdruckskraft zu kappen. Timer und Boundary Events bleiben ohnehin.

**W3 (gegen die Festlegung, persönliche Kalender wirken in V1 nur in der Auslastung):** Das erzeugt einen nachweisbar falschen kritischen Pfad — Abwesenheit, die nicht verschiebt, ist für ein PMO eine Fehlplanung, keine fehlende Funktion. Abwesenheits-Kalender in die Terminrechnung zu nehmen ist günstig; nur das automatische Kapazitäts-Leveling ist teuer und bleibt zu Recht draußen.

## 3. Nachtrag

**N1 — Parallellauf als Einstiegsphase:** Kein Gutachten behandelt den Real-Test, dass ein PMO von MS Project/Jira wechselt. Bulletproof-Import reicht nicht; es braucht einen dokumentierten Parallellauf über ein bis zwei Perioden (Alt-System und ProTrack nebeneinander, Ist-Abgleich) als Teil des Stufenplans — sonst scheitert die Übernahme an Vertrauen, nicht an Funktion.

**N2 — Bedienbarkeit nicht-technischer Nutzer ist kein Befund:** Die GANTT-Interaktion (Balken ziehen, Abhängigkeit zeichnen, Inline-Editing in der Tabelle, Undo) und ein Akzeptanzkriterium „ein PM ohne Tool-Erfahrung plant in <15 Minuten ein einfaches Netz" fehlen im ganzen Konzept. Als Produktpunkt in Stufe 2 aufnehmen.

## 4. Muss in Version 2

1. Stunden statt Tag als Planungseinheit (K3) und Ist-Felder als echte Spalten ab Stufe 1.
2. Lose projektübergreifende Kopplung mit Vorschau/Freigabe (K2) statt Leseregel-Verbot (K10).
3. Ressourcen-/Kalendermodell: vollständiges Datenmodell, Abwesenheit verschiebt Termine, nur Leveling nach 1.0 (K4).
4. Stufen-Reihenfolge (K5) mit PM-Tiefe vor vollem BPMN-Editor und MPXJ-Import früh.
5. Ein Ausführungspfad (kein Dual-Betrieb), Flowable mit Budget je Ticket, einfacher Editor emittiert minimale BPMN (K6).
