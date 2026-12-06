# Runde 2 – Moderation und eigene Thesen (Claude)

Teilnehmer: Architekt (gpt-6.2-sol), BPMN/Plugin-Sicherheit (grok-4.7), PMO/Produkt (deepseek-v4-pro),
Moderator mit eigener Stimme (Claude, Autor von Version 1).

## Bereits Konsens (wird in Version 2 übernommen, bitte nur bei Widerspruch kommentieren)

- Plugin-Stufe 3 (WASM-Hooks im Kern) fällt aus 1.0. Als Ausblick bleibt das Modell „Hook liefert nur
  Änderungsvorschlag, kein I/O in Host-Funktionen, kein JNI".
- Eigener Expression-Manager mit AST-Positivliste. Flowable-REST, IDM und Modeler-UI werden nicht ausgeliefert.
- `StatusProjector` als einzige Schreibstelle für `status_id`. Aktionen und Plugins dürfen `status_id`,
  `process_instance_id`, `security_level_id`, `project_id`, `type_id` nicht schreiben.
- Plugin-UI: eigene Origin, `sandbox="allow-scripts"` ohne `allow-same-origin`, kurzlebiges, eng
  gebundenes Token. Host-Aufrufe prüfen Schnittmenge aus Plugin-Grant und Principal. Rechte-Erweiterung
  bei Update braucht erneute Freigabe.
- `If-Match`/Revision mit `412`, Idempotenzschlüssel, Webhooks mindestens einmal mit Zustell-ID, SSE
  nur als Invalidierung.
- Module veröffentlichen versionierte SQL-Leseviews; nur `query` verbindet sie. Rechte in SQL vor
  Sortierung und Paginierung.
- Freie Felder: JSONB als Schreibmodell, freigegebene Felder in typisierte Suchtabellen projiziert.
  PQL mit Limits.
- SLA der einfachen Stufe als Scanner statt Timer je Ticket.
- Ist-Felder (`actual_start`, `actual_end`), Gliederungsnummer (WBS-Code), definierter Baseline-Umfang
  mit mehreren Baselines.
- Lastprofil und Messbudgets ab Stufe 0, nicht erst am Ende. Incident-Betrieb für Workflows ab Stufe 1.
- Datenbank-Invarianten, RPO/RTO, Engine-Upgrade-Regel werden ergänzt.
- SAML/SCIM und OpenSearch sind kein Teil von 1.0.

## Strittige Punkte – bitte zu jedem Stellung nehmen

**K1 – Wann läuft die Terminrechnung?**
- gpt: synchron in der Transaktion, aber nur projektintern und mit gemessener Größengrenze; darüber asynchron mit Revision.
- grok: nie in der Transaktion einer Transition; immer Auftrag über Outbox.
- These Claude: nach Auslöser trennen. Direkte Planungsänderung (Balken ziehen, Abhängigkeit setzen) rechnet
  synchron unter Projektsperre, weil der Planer sofort ein konsistentes Ergebnis braucht. Indirekte Auslöser
  (Statuswechsel, Fortschritt, Restaufwand) legen einen Auftrag in die Outbox. Jede Rechnung veröffentlicht
  eine Planrevision; Ansichten zeigen „Neuberechnung ausstehend".

**K2 – Projektübergreifende Abhängigkeiten.**
- Version 1: Änderung in A verschiebt B sofort, ohne Planungsrecht in B.
- gpt: zunächst gar nicht; später nur mit Freigabe beider Projekte.
- deepseek: erlauben, aber mit Protokoll, Pflicht-Benachrichtigung, optionalem Freigabezwang.
- These Claude: lose Kopplung. Ein Vorgänger aus einem fremden Projekt wirkt in B nur als externer Termin
  (Schranke). Ändert sich A, schreibt das System nichts in B, sondern erzeugt dort eine „ausstehende
  Auswirkung" mit Vorschau. Der Planer von B übernimmt sie, oder das Projekt stellt „automatisch
  übernehmen" ein. Das löst Sperren, Rechte und Governance zugleich. Ab Stufe 2 enthalten.

**K3 – Granularität der Planung.**
- Version 1: ganze Arbeitstage.
- deepseek: Stunden als kleinste Einheit, Kalender mit Stundenauflösung.
- These Claude: intern Minuten als Ganzzahl und Kalender mit Arbeitszeitfenstern, Projekt-Zeitzone;
  Anzeige standardmäßig in Tagen. Frage an alle: Ist der Mehraufwand (Zeitzonen, Kalenderlogik, GANTT-Raster)
  in 1.0 gerechtfertigt, oder reicht Tagesraster mit Datenmodell, das Stunden später erlaubt?

**K4 – Tiefe des Ressourcenmodells in 1.0.**
- deepseek: Einheiten je Zuweisung, effort-driven, Task-Typen (feste Dauer/Aufwand/Einheiten),
  persönliche Kalender in der Terminrechnung, Team- und Sachressourcen.
- Version 1: nur Auslastungsanzeige, kein Leveling.
- These Claude: Datenmodell jetzt vollständig anlegen (Einheiten, Task-Typ, Ist-Werte). In 1.0 rechnet
  die Engine aber nur „feste Dauer". Abwesenheiten erzeugen Warnungen, verschieben keine Termine.
  Effort-driven und Ressourcenkalender in der Rechnung folgen nach 1.0. Frage: Ist das für ein PMO
  akzeptabel oder der Punkt, an dem das Produkt als „Jira mit GANTT" abgelehnt wird?

**K5 – Reihenfolge der Stufen.**
- deepseek: Auslastung und Portfolio in Stufe 3, Großbetrieb nach hinten.
- gpt: Portfolio erst nach stabiler projektinterner Planung; Lastnachweis früh.
- These Claude: neue Reihenfolge: 0 Spikes + Lastprofil · 1 Kern · 2 Planung · 3 PM-Tiefe (Ist-Daten,
  Baselines, Auslastung, Portfolio-Roadmap, lose projektübergreifende Kopplung) · 4 voller BPMN-Editor ·
  5 Plugins und Importer · 6 Großbetrieb und 1.0. PM-Tiefe kommt also vor dem vollen BPMN-Editor, weil
  PM der Grund für das Produkt ist.

**K6 – Wie viel Flowable je Ticket? (eigene These des Moderators)**
- grok: Budget je offenem Ticket: eine Execution, ein Task, keine Identity-Links, keine Prozessvariablen;
  reduziertes Profil (keine Call Activities, Signal, Message, Event-Subprozesse, nicht unterbrechende Boundarys).
- These Claude, bewusst zugespitzt: Die Mehrheit der Projekte nutzt einfache Workflows (nur Status und
  Übergänge mit Bedingungen). Für diese instanziiert ProTrack gar keinen Flowable-Prozess. Das Artefakt
  bleibt gültiges BPMN-XML, ausgeführt wird es von einem kleinen Zustandsautomaten im Kern (User Tasks +
  exklusive Gateways). Flowable startet erst, wenn das Modell darüber hinausgeht (Timer, parallele Zweige,
  Service-Aktionen). Vorteil: Millionen Tickets ohne Engine-Zeilen, Migration einfacher Workflows wird
  reine Status-Zuordnung. Risiko: zwei Ausführungspfade mit möglicherweise abweichender Semantik, Wechsel
  eines Workflows von einfach zu voll braucht Instanz-Erzeugung für alle offenen Tickets.
- Frage: Tragfähig oder Selbstbetrug? Welcher Weg ist insgesamt risikoärmer?

**K7 – Workflow ändern bei offenen Tickets in Stufe 1.**
- Version 1: automatisches Mitwandern bei gleichen Statusschlüsseln.
- grok: streichen; nur expliziter Migrationsauftrag mit Dry-Run, Blocker-Liste, Batches.
- These Claude: Kanban-Nutzer, die eine Spalte ergänzen, erwarten sofortige Wirkung. Also: Speichern gilt
  für neue Tickets; der Editor zeigt sofort „auf N offene Tickets anwenden" mit Dry-Run. Mit K6 (ohne
  Engine-Instanz) ist das im einfachen Fall trivial und sicher.

**K8 – Mitgelieferte Erweiterungen (Git, E-Mail-Eingang, Jira-Import, MS-Project-Austausch).**
- Version 1: im Anwendungsprozess, nur über öffentliche Plugin-Schnittstelle.
- grok: getrennte Prozesse im Compose-File, kein In-Process-Adapter.
- These Claude: Das Anti-Ziel „Minimum ist Anwendung plus Datenbank" bleibt. Git-Webhooks und E-Mail-Eingang
  sind gewöhnliche Eingabeverarbeitung einer Webanwendung und bleiben im Prozess. Importer für fremde
  Dateiformate (Jira-Export, MPXJ) laufen als kurzlebiger Kindprozess (eigene JVM mit Speicher- und
  Zeitlimit), den die Anwendung bei Bedarf startet. Kein zusätzlicher Dauerdienst.

**K9 – Sprint-Termine im GANTT.**
- Version 1: reine Anzeige. deepseek: müssen in die Container-Rechnung einfließen.
- These Claude: Ein sprintfähiges Ticket ohne eigene Termine erhält „abgeleitete" Termine aus dem Sprint.
  Diese fließen in den Rollup des Containers ein (Epic-Balken deckt seine Sprints ab), werden aber nicht
  von Vorgängern verschoben. Abgeleitete Termine sind im GANTT als solche markiert.

**K10 – Sichtbarkeit und terminwirksame Beziehungen.**
- gpt: Abhängigkeiten und terminwirksame Eltern-Kind-Beziehungen nur zwischen Tickets mit derselben
  wirksamen Leseregel.
- These Claude: für 1.0 übernehmen. Einfach, prüfbar, kein Informationsleck über Rollup.
