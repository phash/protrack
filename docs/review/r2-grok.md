Ich lese die Gutachten und die Moderationsvorlage, bevor ich zu K1–K10 Stellung nehme.
Die Gutachten liegen vor. Ich schlage in den Konzeptabschnitten nach, die K1, K6, K7 und K8 tragen.
## Stellungnahme K1 bis K10

**K1 – eigener Vorschlag.** Direkte Planungsänderung rechnet synchron, aber nur projektintern, unter einer projekteigenen Advisory-Sperre, die vor dem Lesen des Graphen genommen wird, und nur bis zu einer in Stufe 0 gemessenen Grenze (Transaktionsdauer und geänderte Zeilen). Darüber und bei jedem indirekten Auslöser (Statuswechsel, Fortschritt, Restaufwand, Timer, Plugin) geht ein Auftrag in die Outbox. Die Transition schreibt Ticket, Status und Engine-Zustand und hält nie eine Planungssperre. Jede Rechnung veröffentlicht eine Planrevision; Ansichten zeigen „Neuberechnung ausstehend". Die Moderator-These trennt die Auslöser richtig, lässt aber die Größengrenze und die Sperrtrennung weg. Ohne beides hält eine Transition über ein großes Netz Flowable-Zeilen und Projektsperren gleichzeitig, und genau das ist das Last- und Verklemmungsrisiko.

**K2 – Moderator-These.** Lose Kopplung als externe Schranke plus „ausstehende Auswirkung" mit Übernahme durch den Planer von B, ab Stufe 2. Das löst Sperren, Rechte und Governance in einem Schnitt. Deepseeks Pflicht-Benachrichtigung ohne Schreibverbot lässt die stille Änderung bestehen, die das eigentliche Problem ist.

**K3 – Moderator-These, mit Präzisierung.** Intern Minuten als Ganzzahl, Kalender mit Arbeitszeitfenstern, eine Projekt-Zeitzone, Anzeige standardmäßig in Tagen. Der Mehraufwand ist gerechtfertigt, weil das Datenmodell später nicht mehr migrierbar ist: Dauer, Versatz und Einschränkungen stehen in jeder Abhängigkeitszeile. Tagesraster mit „später Stunden" heißt, jede gespeicherte Dauer, jeden Versatz und jede Baseline umzudeuten. Zeitzonenlogik bleibt auf eine Zone je Projekt begrenzt; persönliche Zonen gibt es in 1.0 nicht.

**K4 – Moderator-These.** Datenmodell vollständig (Einheiten, Task-Typ, Ist-Werte), Rechnung in 1.0 nur „feste Dauer", Abwesenheiten als Warnung. Für ein PMO akzeptabel, sofern die Grenze auf der Auslastungsansicht steht und nicht als Kapazitätsplanung verkauft wird. Effort-driven und Ressourcenkalender in der Rechnung vor 1.0 wären ein zweiter Scheduler.

**K5 – Moderator-These.** Reihenfolge 0 bis 6 wie vorgeschlagen. PM-Tiefe vor dem vollen BPMN-Editor ist richtig, weil der volle Editor das Risiko trägt, nicht den Nutzen. Ergänzung: Stufe 0 enthält das Lastprofil mit heißem Projekt, Timer-Spitze und offenen Instanzen, nicht nur Spikes.

**K6 – eigener Vorschlag.** Kein zweiter Executor. Jedes Ticket mit Workflow bekommt eine Flowable-Instanz, aber das Profil und das Budget sind hart: je offenem Ticket genau eine Execution, ein Task, keine Identity-Links, keine Prozessvariablen, keine Timer im einfachen Profil. SLA der einfachen Stufe bleibt der Scanner. Der Wechsel „einfach zu voll" ist damit eine gewöhnliche Migration, kein Pfadwechsel. Die Moderator-These spart Zeilen und kauft eine zweite Semantik. Bedingungen, Rollenfilter, Board-Zug und Wiedereröffnen müssten zweimal korrekt sein; der erste Fehler ist ein Ticket, dessen Transition auf dem Board anders wirkt als in der Engine. Der Zustandsautomat lohnt erst, wenn der Lasttest bei 1 Mio. offenen Tickets mit dem Budget scheitert, und dann als gemessene Ausnahme, nicht als Architektur.

**K7 – Moderator-These, eingeschränkt.** Speichern gilt für neue Tickets. Der Editor bietet „auf N offene Tickets anwenden" mit Dry-Run, aber nur wo der Dry-Run leer an Blockern ist: jedes betroffene Ticket steht auf einem Status-Task, keine aktiven Jobs, keine Kindinstanzen, Activity-ID `status_{schlüssel}` in beiden Versionen vorhanden. Sonst bleibt das Ticket auf der alten Definition und erscheint in der Blocker-Liste. „Sofortige Wirkung" ist nur die Zusage für den Fall ohne Blocker. Automatisches Mitwandern, auch im einfachen Fall, bleibt gestrichen: ein ergänzter Status ändert erreichbare Transitionen, und das ist eine Verhaltensänderung an laufenden Tickets, die der Dry-Run zeigen muss.

**K8 – eigener Vorschlag.** Git-Webhooks und E-Mail-Eingang bleiben im Prozess, aber hinter einer Parser-Grenze: der Rohinhalt wird in einem kurzlebigen Kindprozess (eigene JVM, Speicher- und Zeitlimit) in ein internes, größenbeschränktes Ereignis übersetzt; die Anwendung sieht nur dieses Ereignis. Importer (Jira-Export, MPXJ) laufen vollständig als solcher Kindprozess. Kein In-Process-Adapter im Release-Image, kein zusätzlicher Dauerdienst. Die Moderator-These behandelt MIME, Adressen und Diffs als vertrauenswürdige Eingabe. Das sind dieselben nicht vertrauenswürdigen Formate wie ein Jira-Export, nur häufiger.

**K9 – Moderator-These.** Abgeleitete Termine aus dem Sprint fließen in den Container-Rollup, sind als abgeleitet markiert und werden von Vorgängern nicht verschoben. Damit deckt der Epic-Balken die Sprints ab, ohne dass die Terminrechnung in den Sprint schreibt.

**K10 – Moderator-These.** Abhängigkeiten und terminwirksame Eltern-Kind-Beziehungen nur zwischen Tickets mit derselben wirksamen Leseregel. Eine Änderung der Leseregel validiert betroffene Beziehungen mit. Einfach, prüfbar, kein Leck über Rollup oder anonyme Kanten.

## Widerspruch

**K6 ist die teuerste Idee in der Runde.** Zwei Ausführungspfade bedeuten zwei Stellen für Bedingungen, Rechtefilter, Wiedereröffnen und den StatusProjector. Der Wechsel einfach→voll erzeugt für alle offenen Tickets Instanzen, also genau die Massenoperation, die K7 entschärfen will. Das Zeilenbudget (eine Execution, ein Task, keine Variablen, keine Links) senkt die Last ohne zweite Semantik. Ein Zustandsautomat wird erst gebaut, wenn der Lasttest das Budget widerlegt.

**„Git und E-Mail sind gewöhnliche Eingabeverarbeitung" (K8, Moderator) ist falsch.** Ein Webhook-Body und eine MIME-Mail sind untrusted Parser-Eingaben im Kernprozess, mit derselben Fehlerklasse wie MPXJ. Die Häufigkeit spricht für die Grenze, nicht dagegen. Der Kindprozess kostet eine JVM je Aufruf, keinen Dauerdienst, und verletzt das Anti-Ziel nicht.

**Deepseeks Ressourcenmodell in 1.0 ist zu teuer.** Einheiten, effort-driven, Task-Typen und persönliche Kalender in der Rechnung sind ein zweiter Scheduler neben der CPM. Das Datenmodell jetzt anzulegen ist billig; es in 1.0 zu rechnen konkurriert mit der Terminrechnung, die selbst noch kein Lastbudget hat.

## Nachtrag

**Incident-Betrieb braucht einen Abgleich, nicht nur Knöpfe.** Stufe 1 enthält: Retry, Token verschieben, Instanz abbrechen, und einen periodischen Abgleich, der `status_id` gegen die aktive Execution prüft und Abweichungen als Vorfall meldet, nie still korrigiert. Ohne den Abgleich schreiben Betreiber `status_id` direkt, und der Projector ist nur auf dem Happy Path die einzige Schreibstelle.

**Engine-Tabellen sind der blinde Fleck.** `ACT_RU_JOB` und `ACT_GE_BYTEARRAY` brauchen eine Aufbewahrungsregel: beendete Jobs werden gelöscht, Deployments beendeter Definitionen nach der letzten Instanz entfernt, serialisierte Ticket-Snapshots als Prozessvariable sind verboten. History-Level bleibt `none`; der Widerspruch zwischen 4.4 und 11.2 wird zugunsten von `none` aufgelöst, die Historie gehört ProTrack, nicht Flowable.

## Muss in Version 2

1. **StatusProjector als einzige Schreibstelle**, Hauptpfad synchron, `async` dort verboten; Aktionen und Plugins schreiben `status_id`, `process_instance_id`, `security_level_id`, `project_id`, `type_id` nicht. Timer, Message und Admin laufen durch denselben Projector.
2. **Reduziertes BPMN-Profil statt zweitem Executor.** Activity-ID `status_{schlüssel}`, genau ein Token auf dem Hauptpfad, keine Call Activities, kein Signal, keine Message, keine Event-Subprozesse, keine nicht unterbrechenden Boundarys in 1.0. Budget je offenem Ticket: eine Execution, ein Task, keine Identity-Links, keine Prozessvariablen. SLA-Scanner statt Timer je Ticket.
3. **Migration nur als Auftrag.** Speichern gilt für neue Tickets. Dry-Run, Blocker-Liste, Batches, Fehler isoliert je Instanz. Kein automatisches Mitwandern.
4. **Eigener Expression-Manager** mit AST-Positivliste {Feldvergleich, Rolle, Datum, Literal}; Deploy lehnt alles andere ab. Flowable-REST, IDM und Modeler-UI werden nicht ausgeliefert.
5. **Plugin-Grenze hart.** Stufe 3 aus 1.0. Eigene Origin und Token-Sandbox für die UI. Grant-Schnittmenge je Host-Aufruf. Mitgelieferte Parser hinter dem Kindprozess, kein In-Process-Adapter im Release-Image. Signaturpflicht für alles, was der Kern lädt.
