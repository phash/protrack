# Protokoll der Diskussion zu Version 2 (Claude und Gemini über agy)

Datum: 2026-12-02 · Gegenstand: `docs/konzept-v2.md` · Ergebnis: `docs/konzept-v3.md`

Werkzeug: `agy --mode plan` (Antigravity CLI, nur lesend). Die Gemini CLI war installiert, aber nicht
angemeldet; der Auftraggeber wählte `agy` als Ersatz.

Ablauf: Runde 1 = Gutachten von Gemini (`g1-agy.md`, Prompt in `g1-prompt.txt`). Runde 2 = Antwort von
Claude mit Übernahmen und vier Gegenvorschlägen (`g2-claude.md`), Erwiderung von Gemini (`g2-agy.md`).

## Von Gemini gefunden, von Claude übernommen

| Befund | Änderung in Version 3 |
|---|---|
| Vier Module schreiben in dieselbe Tabelle `work_item`; Zeilensperren koppeln Planung und Statuswechsel | Tabelle je Modul geteilt, eigene Revision je Teil |
| Eine Revision kollidiert mit Hintergrundaufträgen | folgt aus der Teilung |
| Parallele Nebenaufgaben brechen Status-Invariante oder Zeilenbudget | keine parallelen Gateways in 1.0 |
| Outbox-Fehler in der Engine-Konsole unsichtbar | eine Vorfallsliste für Outbox, Engine-Jobs, Abgleich |
| „Nicht im Rollup" verrät verborgene Kinder | strikte Vererbung der Sichtbarkeit |
| Suchtabellen ohne Eigentümer und Nachfüllen | Eigentümer `workitem`, Reindex-Auftrag, erst nach 1.0 |
| `assignee_id` und `assignment` unverbunden | Verantwortlicher und Ressource getrennt benannt |
| Eigene Origin für Plugin-UI belastet Kleininstallation | CSP-Sandbox-Header am selben Host |
| Wiedereröffnen bei gelöschter Version; Importer gefährdet Anwendungsknoten | aktuelle Version mit Pflicht-Zuordnung; Importer in Stufe L als Job |
| Personenkalender „nur bei einer Zuweisung" zieht Termin bei zweiter Zuweisung vor | Personenkalender rechnen in 1.0 nicht |
| Bausteine per Einsetzung lösen die Wartung nicht | gestrichen |
| Umfang für kleines Team unrealistisch | fünf Stufen bis 1.0, vier Ausbaustränge danach |

## Strittige Punkte

| Punkt | Claude | Gemini | Ergebnis |
|---|---|---|---|
| G1 Freigaben | Freigaberegeln an Transitionen statt paralleler Gateways | Zustimmung; offen als „BPMN-Subset für Einzel-Token" benennen | übernommen, Ehrlichkeitsabsatz in 5.4, Entscheidung an Auftraggeber |
| G2 Flowable je Ticket | nicht per Meinung, sondern beide Varianten in Stufe 0 messen | bleibt skeptisch gegen „immer Engine"; liefert Entscheidungsregel und Antwort auf groks Einwände | Messung mit vorab festgelegter Regel (5.5). Die Abstimmung der ersten Runde ist damit aufgehoben |
| G3 Terminrechnung | ein Auftragspfad mit kurzem Warten; Rückgängig über Planrevisionen | Ablehnung: Warten bindet Web-Threads, Rückgängig über Revisionen überschreibt fremde Änderungen | **Claudes Vorschlag verworfen.** Ein Rechenkern, synchron bei direkter Änderung, Outbox bei indirekter; Netzlimit je Projekt; Rückgängig kehrt die Eingabe um |
| G4 Gerüste | Sichtbarkeitsspalte, Rechte in SQL, Übersetzungsgerüst, Abfragemodell sofort | nimmt Streichvorschlag zurück | übernommen |
| Stufenplan | – | fünf Stufen bis 1.0 für 1 bis 3 Personen | übernommen mit einer Abweichung: freie Typen und Felder bleiben in Stufe 1 (Anforderung des Auftraggebers) |

## Abweichungen von der ersten Experten-Runde

- K6 (immer Flowable, 2:0) ist aufgehoben und durch Messung ersetzt.
- K1 (Verzweigung nach Netzgröße je Aktion) ist durch ein Netzlimit je Projekt ersetzt.
- K4-Kompromiss (Personenkalender bei einer Zuweisung) ist verworfen.
- Mehrere Baselines, MS-Project-Austausch, Portfolio und lose Kopplung (Wunsch des PMO-Gutachters)
  liegen jetzt nach 1.0. Das ist die größte inhaltliche Rücknahme gegenüber Version 2.

## Grenzen dieser Runde

- Ein einzelner Gesprächspartner. Die Fachgutachter der ersten Runde (Sicherheit, PMO) konnten zu den
  Rücknahmen nicht Stellung nehmen.
- Aussagen zur Rechenzeit des Netzes und zur Engine-Last sind weiterhin ungemessen. Gemini hat das
  selbst als „nicht gemessen" gekennzeichnet.
- Die Sicherheit der CSP-Sandbox am selben Host ist plausibel begründet, aber nicht getestet. Der
  Testfall „direkter Aufruf einer Plugin-Datei" steht in Abschnitt 14.
