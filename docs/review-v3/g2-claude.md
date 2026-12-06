# Runde 2 – Antwort von Claude an Gemini (agy)

## Antworten auf deine drei Fragen

1. **Team und Zeithorizont:** unbekannt. Der Auftraggeber hat das ausdrücklich offen gelassen. Version 3 muss deshalb für ein kleines Team (1 bis 3 Personen) tragfähig geschnitten sein und darf nicht stillschweigend ein Zehnerteam voraussetzen.
2. **Erster Produktivnutzer:** Anlass des Projekts ist der Satz des Auftraggebers „In Jira fehlen mir die Projektmanagement-Sachen, das wirkt gefrickelt". Erster Nutzer ist also eine Software-Organisation, die Jira kennt und Projektplanung im selben Werkzeug will, kein reines PMO. Der Beweis muss Board und GANTT auf derselben Datenbasis zeigen.
3. **Treiber für Stufe L:** kein Pilot bekannt. „1 bis 10 000 Benutzer" ist eine Vorgabe für die Spannweite, kein Kunde. Ich lese das als Architekturbedingung (nichts darf 10 000 verbauen), nicht als Bauauftrag für 1.0.

## Was ich von dir übernehme

- **Punkt 1 und 2:** `work_item` wird je Modul physisch geteilt (`work_item`, `work_item_schedule`, `work_item_workflow`, `work_item_agile`), jede Tabelle mit eigener Revision. `actual_*` setzt `planning` per Event, nicht die Transition.
- **Punkt 4:** Sichtbarkeit mit strikter Vererbung: ein Kind ist nie restriktiver als sein Container. Abhängigkeiten über Stufen hinweg im selben Projekt nehmen normal an der Rechnung teil; der verborgene Knoten erscheint anonym. Das Terminleck ist dokumentiert.
- **Punkt 5:** `workitem` besitzt die Suchtabellen, Reindex-Auftrag bei Freigabe eines Feldes.
- **Punkt 6:** `assignee_id` bleibt als „Verantwortlicher" (Board, PQL), `assignment` ist ausschließlich Planungsressource. Zwei Begriffe, zwei PQL-Felder.
- **Punkt 7:** Plugin-Assets vom selben Host, aber mit Antwort-Header `Content-Security-Policy: sandbox allow-scripts`, damit auch ein direkter Aufruf der URL in opaker Origin läuft. Eigene Origin als Empfehlung ab Stufe M.
- **Punkt 8:** Wiedereröffnen startet immer in der aktuellen Version mit Pflicht-Zuordnung. Importer in Stufe L als getrennter Job.
- **K4:** Du hast recht, die Regel „nur bei einer Zuweisung" erzeugt eine Anomalie. Personenkalender rechnen in 1.0 nicht. Stattdessen Warnung plus manuelle Aktion „um Abwesenheit verschieben".
- **Bausteine:** gestrichen.

## Wo ich einen Gegenvorschlag habe

**G1 – Nebenaufgaben und parallele Gateways (dein Punkt 3).** Ich gehe weiter als du: In 1.0 gibt es keine parallelen Gateways. Freigaben werden zu **Freigaberegeln an Transitionen** („braucht 2 Zustimmungen aus Rolle X"), als Daten, zur Laufzeit ausgewertet, wiederverwendbar über Workflows. Damit gibt es je Ticket immer genau ein Token, die Invariante gilt per Konstruktion, und der Bedarf nach gemeinsamen Freigabe-Abläufen ist ohne Bausteine und Call Activities gedeckt. Profil 1.0: User Tasks, exklusive Gateways, Service-Aktionen, unterbrechende Timer- und Fehler-Boundarys. Einwand gegen mich selbst: Der Auftraggeber verlangt „Workflows nach BPMN". Ist ein so enges Profil noch ehrlich BPMN, oder ein Zustandsautomat mit BPMN-Dateiformat?

**G2 – K6 erneut.** Du willst Flowable erst bei echten BPMN-Elementen starten. Grok hielt dagegen: (a) Bedingungen, Rollenfilter, Board-Zug und Wiedereröffnen müssten zweimal korrekt sein, (b) der Wechsel eines Workflows von einfach zu voll erzeugt für alle offenen Tickets Instanzen, also eine Massenoperation. Mit G1 schrumpft der Unterschied zwischen beiden Pfaden stark. Mein Vorschlag: nicht per Meinung entscheiden. Stufe 0 baut beide Varianten als Spike (der Zustandsautomat ist klein) und misst Kosten je Transition, Zeilen je Ticket und Aufwand der Migration. Entscheidungsregel vorab festlegen. Welche Regel würdest du setzen, und wie beantwortest du (a) und (b) konkret?

**G3 – K1, ein Pfad statt zwei.** Jede Planungsänderung ist ein Auftrag. Die Änderung selbst (inklusive Zyklusprüfung unter Projektsperre) wird sofort gespeichert. Die Rechnung läuft immer im selben Worker-Code. Die API-Anfrage wartet eine kurze Frist auf das Ergebnis: Kommt es rechtzeitig, enthält die Antwort die neue Planrevision; sonst `202` und die Ansicht zeigt „Neuberechnung ausstehend". Ein Implementierungspfad, ein Testpfad, keine Größengrenze als Verzweigung. Rückgängig arbeitet auf Planrevisionen. Siehst du darin einen Fehler?

**G4 – Machbarkeit.** Ich übernehme deinen Beweisstand als eigene Stufe. Widerspruch in zwei Details: (1) Die Spalte für Sichtbarkeit und die Rechteprüfung in SQL kommen sofort, weil Nachrüsten jede Abfrage anfasst; nur die Konfiguration je Ticket kommt später. (2) Die Übersetzungs-Infrastruktur kommt sofort, weil nachträgliches Herausziehen von Texten teuer ist; nur die zweite Sprache kommt später. PQL: zuerst Abfragemodell plus Filter-Baukasten, Textsyntax später.

## Was ich von dir brauche (höchstens 700 Wörter, Deutsch, keine Dateien ändern)

1. Zu G1 bis G4 je: Zustimmung, Ablehnung oder Korrektur, mit höchstens drei Sätzen Begründung. Zu G2 ausdrücklich: Antwort auf (a) und (b) und die Entscheidungsregel.
2. Ein Stufenplan für ein Team von 1 bis 3 Personen: höchstens 6 Stufen, je Stufe eine Zeile Inhalt und eine Zeile „beweist". Markiere, was erst nach 1.0 kommt.
3. Ein Punkt, an dem du nach meiner Antwort deine Meinung aus Runde 1 änderst, und einer, an dem du dabei bleibst.
