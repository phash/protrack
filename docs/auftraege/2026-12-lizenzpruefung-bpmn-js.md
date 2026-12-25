# Auftrag: Lizenzprüfung bpmn-js (S0-10, Gate G4)

Dieses Dokument beschreibt Sachverhalt und Fragen. Es trifft keine juristische Aussage; die Antwort gibt die beauftragte Stelle.

## Auftrag

Juristische Prüfung der Frage aus Gate G4 (Roadmap, Abschnitt 5): Ist die Wasserzeichen-Auflage der bpmn-js-Lizenz mit AGPL-3.0 vereinbar?

Auftraggeber ist der Auftraggeber von ProTrack. Die prüfende Stelle wählt der Auftraggeber; sie steht nach der Beauftragung im Abschnitt „Stand".

## Sachverhalt

- ProTrack-Kern unter AGPL-3.0 (Entscheidung vom 2026-12-01, Konzept Abschnitt 13). Plugin-SDK, API-Beschreibung und Manifest-Schema unter Apache-2.0.
- Geplante Nutzung: bpmn-js als Workflow-Editor in der Oberfläche ab Stufe 4 (S4-2), ausgeliefert als Teil der Anwendung, die Dritte selbst betreiben und verändern dürfen. In Stufe 0 wird bpmn-js nicht eingebaut.
- Geprüfte Version: bpmn-js 18.33.1 (am 2026-12-06 die aktuelle Version laut `https://registry.npmjs.org/bpmn-js/latest`).
- Feld `license` im Paket: `SEE LICENSE IN LICENSE`, kein SPDX-Kennzeichen.
- Der Lizenztext ist der MIT-Wortlaut mit einem Zusatz: Der Quelltext, der das bpmn.io-Wasserzeichen mit Link auf https://bpmn.io anzeigt, darf nicht entfernt oder geändert werden; das Wasserzeichen muss vollständig sichtbar bleiben und darf nicht überdeckt werden. Der genaue Wortlaut steht in der Anlage.
- bpmn-js hängt von diagram-js ab (im Paket 18.33.1: `diagram-js` `^15.30.0`). Das Konzept führt diagram-js als MIT (Konzept Abschnitt 13).

Quellen mit Abrufdatum:

| Quelle | Abgerufen am |
|---|---|
| Anlage `anlagen/bpmn-js-18.33.1-LICENSE.txt`: Datei `package/LICENSE` aus dem veröffentlichten Paket `https://registry.npmjs.org/bpmn-js/-/bpmn-js-18.33.1.tgz` (Integrität laut Registry und nachgerechnet: `sha512-xDK8FlRcArp7LekflO6oJM0ld7EIdWl70nq0HFfDaz6FqYtFDzYIcY/Df1rdoKuFkCxciekqtmzp1Tm7AQ8jDw==`), unverändert kopiert | 2026-12-06 |
| Paketangaben (`license`, Abhängigkeiten) aus `https://registry.npmjs.org/bpmn-js/latest` | 2026-12-06 |
| https://forum.bpmn.io/t/license-questions/85 | 2026-12-06 |

## Fragen

1. Darf bpmn-js mit dieser Auflage in ein Werk aufgenommen werden, das als Ganzes unter AGPL-3.0 verbreitet wird?
2. Ist die Auflage eine weitere Beschränkung im Sinn der AGPL-3.0, die Empfänger entfernen dürften, und was folgt daraus für ProTrack und für Betreiber, die ProTrack verändern?
3. Welche Hinweis- und Kennzeichnungspflichten entstehen bei Auslieferung als Quelltext, als gebautes Paket und beim Betrieb als Dienst?
4. Ändert sich die Antwort, wenn der Editor als getrennt ladbares Modul unter eigener Lizenzangabe ausgeliefert wird?
5. Bestätigt die Prüfung, dass diagram-js ohne diese Auflage nutzbar ist, sodass der Ausweichweg trägt?

## Erwartetes Ergebnis

Schriftliche Stellungnahme mit einer der drei Antworten „vereinbar", „vereinbar unter Bedingungen" (Bedingungen benannt) oder „nicht vereinbar", je Frage begründet.

## Fristen

Beauftragung in Stufe 0. Das Ergebnis soll zum Ende von Stufe 3a vorliegen, damit der Ausweichweg planbar bleibt; es muss vor Beginn von Stufe 4 vorliegen. Fehlt es, beginnt Stufe 4 nicht, und Version 1.0 verschiebt sich um die Wartezeit (Roadmap, Abschnitt 5).

## Folgen je Ergebnis

| Ergebnis | Folge |
|---|---|
| Vereinbar | S4-2 wie geplant. |
| Nicht vereinbar | Editor auf diagram-js selbst bauen; S4-2 wächst grob auf das Doppelte, nicht belastbar geschätzt; der Listen-Editor bleibt unberührt. |
| Vereinbar unter Bedingungen | Die Bedingungen werden als ADR vor Stufe 4 bewertet. |

## Anlagen

- `anlagen/bpmn-js-18.33.1-LICENSE.txt` (Lizenztext bpmn-js 18.33.1)
- Konzept Abschnitt 13 (`docs/konzept-v3.md`)
- Roadmap Abschnitt 5 (`docs/roadmap.md`)

## Stand

| Feld | Wert |
|---|---|
| Beauftragt am | entfällt (E8, 2026-12-25) |
| Beauftragt bei | entfällt |
| Zugesagte Frist | entfällt |
| Ergebnis liegt vor am | 2026-12-25, als Entscheidung des Auftraggebers |
| Ergebnis (Verweis) | vereinbar unter Bedingungen, ohne juristische Stellungnahme; Nachtrag 2026-12-25 unten |

**Nachtrag 2026-12-16, Anfrage beim Rechteinhaber:** Der Auftraggeber hat die Fragen 1, 4 und 5 sinngemäß und dazu die Bitte um eine ausdrückliche Erlaubnis für ein AGPL-3.0-only-Projekt per E-Mail an Camunda gestellt (foss@camunda.com, auf Deutsch). Antwort ausstehend. Ob eine Antwort von Camunda die juristische Prüfung für G4 ersetzt, entscheidet der Auftraggeber (E8).

**Nachtrag 2026-12-25, Antwort von Camunda und Entscheidung zu E8:** Camunda hat am 2026-12-23 per E-Mail geantwortet, sinngemäß:

- Ob sich die bpmn.io-Lizenz mit AGPL-3.0 vereinbaren lässt, kann Camunda nicht verbindlich beurteilen. Das gilt auch für die Auslieferung als getrennt ladbares Modul.
- Nutzung und Weitergabe von bpmn-js als Teil von ProTrack erlaubt die Lizenz nach Ansicht von Camunda bereits, auch in einem AGPL-Projekt. Camunda sieht keinen Grund, dagegen vorzugehen, solange die Bedingungen eingehalten sind, unabhängig von der AGPL-Frage. Für Betreiber, die ProTrack einsetzen oder verändern, gelten dieselben Bedingungen.
- diagram-js steht unter MIT ohne den Zusatz zum Wasserzeichen; maßgeblich ist die LICENSE-Datei der verwendeten Version.

Der Auftraggeber hat entschieden, dass das ohne juristische Prüfung reicht (E8). Die AGPL-Frage ist damit nicht rechtlich geklärt; das Restrisiko trägt der Auftraggeber.

Bedingungen, als ADR vor Stufe 4 festzuhalten:

1. Copyright- und Lizenzhinweis von bpmn-js bleibt in Quelltext und Paket erhalten.
2. Das Wasserzeichen bleibt unverändert, vollständig sichtbar und nicht überdeckt.
3. Der ProTrack-Kern erhält vor der Aufnahme von bpmn-js eine Zusatzerlaubnis nach Abschnitt 7 der AGPL-3.0 für die Verbindung mit bpmn-js. Sie braucht die Zustimmung aller Rechteinhaber am Kern.
4. Betreiber werden in der Dokumentation auf die Bedingungen 1 und 2 hingewiesen.
