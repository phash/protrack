# ADR 0006: GANTT-Bibliothek nach dem Spike mit 5 000 Arbeitspaketen

- Status: angenommen
- Datum: 2026-12-08
- Aufgabe: S0-9
- Geprüft von: MR (Auftraggeber), Sichtprüfung am lokalen Entwicklungsserver (`?tasks=200`) bestanden und angenommen am 2026-12-11 im Chat, eingetragen durch Claude in seinem Auftrag

## Kontext

Der Spike S0-9 prüft, ob SVAR React Gantt (`@svar-ui/react-gantt`, MIT-Kern) hinter dem Adapter `GanttChart` die Anforderungen der Roadmap trägt. Die Schwelle für „bedienbar" steht in ADR 0005 (angenommen am 2026-12-08, Schwellendatei `web/perf/gantt-thresholds.json` eingefroren). Der Spike beantwortet fünf Fragen (Plan, Aufgabe 37):

| Nr. | Frage |
|---|---|
| F1 | Läuft die Bibliothek mit React 19 ohne Fehler und Warnungen in der Konsole, auch im `StrictMode`? |
| F2 | Enthält der MIT-Kern Hierarchie, Meilensteine, Abhängigkeitslinien aller vier Arten und das Ziehen eines Balkens? |
| F3 | Lassen sich alle sichtbaren Texte der Bibliothek durch Katalogtexte und `Intl` ersetzen? |
| F4 | Sind das Paket und alle `@svar-ui`-Abhängigkeiten MIT, und gelangt weder `wx-react-gantt` noch ein PRO-Paket in die Sperrdatei? |
| F5 | Hält die Darstellung mit 5 000 Arbeitspaketen die Schwelle aus ADR 0005? |

## Entscheidung

Vorschlag nach Aufgabe 38, Schritt 12 („Rot wegen der Schwelle"): **SVAR React Gantt wird ersetzt durch DHTMLX Gantt (Community-Ausgabe, `dhtmlx-gantt` 10.1.1, MIT)**. Belegt an der npm-Registry am 2026-12-08: neueste Version 10.1.1 (2026-12-02), Lizenz MIT seit 10.0.0 (2026-06-11); Versionen bis 9.x stehen unter GPL-2.0 und sind ausgeschlossen.

F1 bis F4 sind erfüllt. F5 ist nicht erfüllt: In der einzigen, gültigen Messreihe (Commit `6109483`) verletzt der Lauf `warm-3` die Schwelle `maxMs` 100 von `gantt.drag_frame` mit einem größten Bildabstand von 100.1 ms. Alle anderen Bedingungen halten in allen sechs Läufen. Nach ADR 0005 gilt „bedienbar" nur, wenn jede Bedingung in jedem der sechs Läufe hält; eine Messreihe mit gültigem Aufbau wird nie wiederholt, und die Schwelle wird nicht geändert.

Damit greift die Abbruchregel der Roadmap und aus Aufgabe 37: andere Bibliothek hinter demselben Adapter, Zeitbox 5 Arbeitstage ab dem Tag des roten Abnahmetests (2026-12-08). Die Ersatzbibliothek braucht vorher eine an der Registry belegte neueste Version, eine Lizenz aus MIT, Apache-2.0 oder BSD und die Zustimmung des Auftraggebers in diesem ADR. Danach laufen die Schritte 10 bis 14 von Aufgabe 38 mit der Ersatzbibliothek erneut. Hält auch sie die Schwelle nicht: Stopp und Vorlage beim Auftraggeber.

Zustimmung des Auftraggebers zur Ersatzbibliothek: DHTMLX Gantt 10.1.1 (MIT) – 2026-12-08, MR (Auftraggeber) (Zusage im Chat, eingetragen durch Claude)

## Belege

### Fragen F1 bis F4

Alle Läufe auf `testbox` über `tb-run` (Spur g7).

| Nr. | Test | Ergebnis |
|---|---|---|
| F1 | `web/e2e/gantt.spec.ts`, `1 rendert ohne Fehler und Warnungen` | grün; vor der Umsetzung rot (Zeitüberschreitung in `open`) |
| F2 | `web/e2e/gantt.spec.ts`, `2 zeigt Hierarchie, Meilensteine und Abhängigkeitslinien aller vier Arten`, `3 Ziehen meldet genau ein onTaskMove mit unveränderter Dauer`, `4 readOnly: Ziehen meldet nichts` | grün; vor der Umsetzung rot. Test 2 lief zusätzlich 10-mal hintereinander ohne Fehler. |
| F2, Sichtprüfung | Setzen die vier Linienarten an den richtigen Balkenenden an? (Prüfer am Bild, Aufgabe 37, Schritt 10) | offen |
| F3 | `web/e2e/gantt.spec.ts`, `5 Spaltenköpfe und Zeitachse sind deutsch, kein Text der Bibliothek bleibt stehen` | grün; vor der Umsetzung rot |
| F4 | `web/perf/node/svarLicense.test.ts` (5 Tests: `die Verbotsmuster treffen feste Beispielzeilen und lassen das erlaubte Paket durch`, `@svar-ui/react-gantt ist in der festgelegten Version installiert und MIT`, `alle @svar-ui-Pakete neben react-gantt sind MIT`, `die Sperrdatei enthält weder das GPL-Paket noch ein PRO-Paket`, `React ist genau einmal installiert`) | grün; Gegenprobe rot mit `expected 'MIT' to be 'Apache-2.0'`, zurückgenommen |

`pnpm --dir web run ci` war auf Commit `cee0a52` grün (6 Playwright-Tests).

### F5: Messung

- Commit der Messung: `61094839fbd04e9012aa7705096aa393f5a5a431` (`6109483`), echter Klon auf `testbox`, sauberer Arbeitsbaum.
- Bibliothek `@svar-ui/react-gantt@2.8.4`, React 19.3.1, React DOM 19.3.1, `@playwright/test` 1.65.2, Browser `chromium 159.0.8154.6`, ohne Kopf, 1920 × 1080.
- Schwellendatei: `thresholdsSha256` in jeder Messdatei `5d3e6c5dae70f86b938996dcfcfe12f4dcc81a91940a18ce0869a9536fd9cd38`, gleich dem Hash in ADR 0005.
- Belegung vor dem Start (`tb-status`, 2026-12-08 12:09 MEZ): alle vier Plätze frei, Warteschlange leer, Last 0.59; während der Messung lief auf `testbox` kein anderer Auftrag. `loadAvg1` je Lauf 0.81 bis 1.4.
- Messdateien:
  - `perf/results/2026-12-08/gantt-browser-cold-1.json`
  - `perf/results/2026-12-08/gantt-browser-cold-2.json`
  - `perf/results/2026-12-08/gantt-browser-cold-3.json`
  - `perf/results/2026-12-08/gantt-browser-warm-1.json`
  - `perf/results/2026-12-08/gantt-browser-warm-2.json`
  - `perf/results/2026-12-08/gantt-browser-warm-3.json`
- Abnahmetest `web/perf/node/ganttAcceptance.test.ts`: rot mit genau einem Befund `{ state: 'warm', run: 3, operation: 'gantt.drag_frame', metric: 'max', actual: 100.10000000000582, limit: 100 }`. `thresholdsFrozen.test.ts` (5 Tests) und `ResultFilesTest` grün. Gegenprobe zu `thresholdsFrozen.test.ts` (`maxMs` von `gantt.drag_frame` vorübergehend 101, nur in der Kopie auf `testbox`): rot in `die Schwellendatei hat den bei der Annahme in ADR 0005 festgehaltenen Hash` und `keine GANTT-Messdatei ist älter als decidedAt, jede trägt den Hash der heutigen Schwelle`.

Werte je Lauf in ms, auf 0.1 ms gerundet (ungerundet in den Messdateien); in Klammern die Schwelle aus ADR 0005, `p50` und `p99` ohne Klammer haben keine Schwelle:

| Lauf | Operation | Stichproben (min.) | Fehler | p50 | p95 | p99 | max | Ergebnis |
|---|---|---|---|---|---|---|---|---|
| cold-1 | `gantt.initial_render` | 20 (20) | 0 | 1742.2 | 1755.7 (≤ 2000) | 1843.6 | 1843.6 (≤ 3000) | hält |
| cold-1 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| cold-1 | `gantt.drag_frame` | 3173 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 50.0 (≤ 100) | hält |
| cold-1 | `gantt.drag_drop` | 20 (20) | 0 | 63.7 | 68.5 (≤ 200) | 72.8 | 72.8 (≤ 500) | hält |
| cold-1 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| cold-2 | `gantt.initial_render` | 20 (20) | 0 | 1733.5 | 1746.4 (≤ 2000) | 1765.2 | 1765.2 (≤ 3000) | hält |
| cold-2 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| cold-2 | `gantt.drag_frame` | 3178 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 49.9 (≤ 100) | hält |
| cold-2 | `gantt.drag_drop` | 20 (20) | 0 | 63.6 | 75.4 (≤ 200) | 78.8 | 78.8 (≤ 500) | hält |
| cold-2 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| cold-3 | `gantt.initial_render` | 20 (20) | 0 | 1741.3 | 1766.7 (≤ 2000) | 1776.4 | 1776.4 (≤ 3000) | hält |
| cold-3 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| cold-3 | `gantt.drag_frame` | 3221 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 33.4 (≤ 100) | hält |
| cold-3 | `gantt.drag_drop` | 20 (20) | 0 | 63.3 | 73.8 (≤ 200) | 78.6 | 78.6 (≤ 500) | hält |
| cold-3 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-1 | `gantt.initial_render` | 20 (20) | 0 | 1319.8 | 1382.6 (≤ 2000) | 1486.4 | 1486.4 (≤ 3000) | hält |
| warm-1 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| warm-1 | `gantt.drag_frame` | 3304 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 33.4 (≤ 100) | hält |
| warm-1 | `gantt.drag_drop` | 20 (20) | 0 | 64.1 | 69.3 (≤ 200) | 73.4 | 73.4 (≤ 500) | hält |
| warm-1 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-2 | `gantt.initial_render` | 20 (20) | 0 | 1332.8 | 1442.3 (≤ 2000) | 1468.7 | 1468.7 (≤ 3000) | hält |
| warm-2 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| warm-2 | `gantt.drag_frame` | 3264 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 33.5 (≤ 100) | hält |
| warm-2 | `gantt.drag_drop` | 20 (20) | 0 | 67.5 | 74.5 (≤ 200) | 78.0 | 78.0 (≤ 500) | hält |
| warm-2 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-3 | `gantt.initial_render` | 20 (20) | 0 | 1326.6 | 1408.6 (≤ 2000) | 1493.2 | 1493.2 (≤ 3000) | hält |
| warm-3 | `gantt.scroll_frame` | 3454 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 33.4 (≤ 100) | hält |
| warm-3 | `gantt.drag_frame` | 3398 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | **100.1 (≤ 100)** | **verletzt: max** |
| warm-3 | `gantt.drag_drop` | 20 (20) | 0 | 65.5 | 68.7 (≤ 200) | 73.5 | 73.5 (≤ 500) | hält |
| warm-3 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |

Ergebnis je Lauf gegen ADR 0005 („bedienbar"): cold-1 ja, cold-2 ja, cold-3 ja, warm-1 ja, warm-2 ja, warm-3 nein (`gantt.drag_frame`, `max`). Die Messreihe ist gültig (Leerlauf in allen sechs Läufen 16.7 ms), ungültige Messreihen gibt es keine.

### Beobachtungen am Messaufbau

- **Waagerechtes Scrollen:** Die Zeitachse steht in Wochen (`lengthUnit` week, 28 px je Woche), damit bei 1920 px Breite das ganze Jahr in die Breite passt und Test 2 alle 75 Linien im Dokument findet (die Bibliothek rendert Linien nur im sichtbaren Bereich). Der waagerechte Scrollweg ist dadurch nur etwa 28 px; die 300 waagerechten Bildabstände je Lauf messen kaum echte Bewegung.
- **Stichproben beim Ziehen:** Das Messprogramm erfasst je Balken alle Bilder von kurz vor dem Drücken bis kurz nach dem Loslassen der Maustaste (`startFrames()` vor `mouse.down()`, `stopFrames()` nach `mouse.up()`, `web/perf/node/gantt.perf.ts`). Die Bilder, in denen die Bibliothek das Drücken und das Loslassen verarbeitet, können also in `gantt.drag_frame` liegen; welches Bild den größten Abstand von 100.1 ms in `warm-3` hatte, halten die Messdateien nicht fest. Je Bewegung vergehen mehr als ein Bild; es entstanden je Lauf 3173 bis 3398 Bildabstände statt der im Plan genannten 1180 (`minSamples` 1000 ist eine Untergrenze).
- **Höhe des Themas:** Ohne eigene Höhe an den Thema-Hüllen der Bibliothek (`web/src/gantt/GanttChart.css`, Commit `cee0a52`) virtualisierte die Bibliothek keine Zeilen: 106 815 DOM-Knoten, erste Darstellung etwa 6 s. Mit der Höhe: 795 Knoten.

## Folgen

- Abbruchregel S0-9 (Roadmap, Aufgabe 37): Ersatzbibliothek hinter demselben Adapter, Zeitbox 5 Arbeitstage ab 2026-12-08. `types.ts`, `sampleData.ts`, `gantt.spec.ts` und das Messprogramm bleiben unverändert; es ändern sich nur `GanttChart.tsx`, `ganttSelectors.ts`, `package.json` und die Muster der Import-Sperre. Dazu kommt `web/src/gantt/GanttChart.css` (Commit `cee0a52`): Sie gehört zum Adapter, nennt aber Klassennamen der Bibliothek (`.wx-theme`) und wird mit ihr ersetzt oder gelöscht; die Liste der Abbruchregel in Aufgabe 37 nennt sie nicht. Die Messdateien vom 2026-12-08 bleiben im Repository; nach dem Wechsel wertet `ganttAcceptance.test.ts` nur die Messreihen der jüngsten Bibliothek aus (`environment.library`).
- Lücken des MIT-Kerns, die der Spike gezeigt hat:
  - Zieht man einen Container (`type: "summary"`), verschiebt die Bibliothek seine Kinder selbst; der Adapter meldet nur den gezogenen Balken (`onTaskMove` genau einmal). Für Stufe 2, in der der Rechenkern Termine setzt, muss diese Eigenbewegung abgeschaltet oder zurückgenommen werden.
  - Die Bibliothek rendert Abhängigkeitslinien nur im sichtbaren Bereich der Zeitachse.
  - Ein Ziehen unter 20 Pixel beginnt nicht; eine Verschiebung unter einer halben Zelle löst kein `update-task` aus (Typdatei und Quelltext, Plan Aufgabe 37, Schritt 2).

Grenzen der Messung:

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-08; am 2026-12-09 nach der DHTMLX-Messung erneut geprüft, gleiches Ergebnis). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.

## Nachtrag 2026-12-09: Ersatzbibliothek DHTMLX Gantt 10.1.1

Abbruchregel aus „Entscheidung": Die Schritte 10 bis 13 von Aufgabe 38 liefen mit `dhtmlx-gantt` 10.1.1 (Community-Ausgabe, MIT) hinter demselben Adapter erneut. Zeitbox 5 Arbeitstage ab 2026-12-08; verbraucht bis zur Messung 2 Kalendertage (2026-12-08 und 2026-12-09).

### Entscheidung (Vorschlag)

**DHTMLX Gantt (Community-Ausgabe, `dhtmlx-gantt` 10.1.1, MIT) bleibt hinter dem Adapter.** F1 bis F4 sind erfüllt (die Sichtprüfung zu F2 steht aus). F5 ist erfüllt: In der einzigen Messreihe mit DHTMLX (Commit `b677437`) hält jede Bedingung aus ADR 0005 in allen sechs Läufen. `ganttAcceptance.test.ts` wertet nur die Messreihen der jüngsten Bibliothek aus (`environment.library` gleich `dhtmlx-gantt@10.1.1`); die SVAR-Reihe vom 2026-12-08 bleibt im Repository und zählt nicht mehr.

### Umsetzung hinter dem Adapter

Commits `9b749c7` (Prüftest Lizenz und Herkunft, Abhängigkeit), `dc45de8` (Adapter, Selektoren, Import-Sperre), `b677437` (Name der Bibliothek im Messprogramm). Geändert haben sich `web/src/gantt/GanttChart.tsx`, `web/e2e/ganttSelectors.ts`, `web/package.json`, `web/pnpm-lock.yaml`, `web/eslint.config.js` (Muster) und dazu `web/src/gantt/importBoundary.test.ts` (prüft die neuen Muster; vorher rot im ersten und dritten Test mit `expected false to be true`); `web/src/gantt/GanttChart.css` (SVAR-Thema) ist gelöscht; `web/perf/node/svarLicense.test.ts` ist durch `web/perf/node/dhtmlxLicense.test.ts` ersetzt. `types.ts`, `sampleData.ts` und `gantt.spec.ts` sind unverändert (bis zur Messung; Test 6 in `gantt.spec.ts` und die Selektoren `linkLine` und `dialog` kamen in der Prüfung danach hinzu, siehe „Beobachtete Lücken").

- Instanz je Effekt über `Gantt.getGanttInstance()`, Aufräumen mit `destructor()`; Linienarten FS, SS, FF, SF auf `"0"`, `"1"`, `"2"`, `"3"`; `readOnly` auf `config.readonly`; `onTaskMove` genau einmal über `onAfterTaskDrag` im Modus `move`, nie für Container (`drag_project` `false`); Ziehen der Größe, des Fortschritts und neuer Linien abgeschaltet; `config.smart_rendering` an; jede eigene Vorlage (Spalten, `task_text`, `link_description`, Skalen) gibt Text nur über `escapeHTML` aus. Ein Doppelklick auf eine Abhängigkeitslinie ist abgeschaltet (`onLinkDblClick` gibt `false` zurück, Nachprüfung nach der Messung, siehe „Beobachtete Lücken").
- Zeitachse in Wochen zu 28 px wie bei SVAR. Der Adapter setzt `config.start_date` auf den Montag eine Woche vor dem frühesten Anfang und `config.end_date` zwölf Wochen hinter das späteste Ende. Die Woche davor ist nötig, weil der Ziehgriff zwischen Tabelle und Zeitachse (`gantt_grid_resize_wrap`) über dem linken Rand der Zeitachse liegt: Ein Balken am Rand fing dort das Drücken der Maus nicht, Test 3 war rot (`move-count` blieb `0`, stattdessen wurde die Tabelle 160 px breiter). Die Wochen danach geben der Zeitachse bei 1920 px einen waagerechten Scrollweg.
- Zeilenhöhe 28 px (Vorgabe der Bibliothek 36 px), Skalenhöhe 50 px: Die Bibliothek rendert mit `smart_rendering` nur Zeilen im sichtbaren Bereich, ohne Puffer. Das Messprogramm zieht die ersten 20 Balken der Art `task`; im Beispielplan liegt der 20. in Zeile 25. Mit 36 px wären bei 1080 px Fensterhöhe nur etwa 22 Zeilen im Dokument.
- Ein `ResizeObserver` im Adapter ruft `setSizes()`, sobald sich die Größe des Behälters ändert. Die Bibliothek bemerkt eine neue Größe sonst erst nach einer Wartezeit von 20 ms (Quelltext `codebase/dhtmlxgantt.es.js`, `container_resize_timeout`), Test 2 zählt Linien direkt nach `setViewportSize`.

### Fragen F1 bis F4

Alle Läufe auf `testbox` über `tb-run` (Spur g7), am 2026-12-08.

| Nr. | Test | Ergebnis |
|---|---|---|
| F1 | `web/e2e/gantt.spec.ts`, `1 rendert ohne Fehler und Warnungen` | grün (React 19.3.1, `StrictMode`) |
| F2 | `gantt.spec.ts`, Tests 2 bis 4 | grün; Test 3 vor dem Ändern des Zeitachsenanfangs rot (siehe oben). Test 2 lief zusätzlich 10-mal hintereinander ohne Fehler (`--repeat-each 10`). |
| F2, Sichtprüfung | Setzen die vier Linienarten an den richtigen Balkenenden an? (Prüfer am Bild, Aufgabe 37, Schritt 10, mit `?tasks=200`) | offen |
| F3 | `gantt.spec.ts`, `5 Spaltenköpfe und Zeitachse sind deutsch, kein Text der Bibliothek bleibt stehen` | grün |
| F4 | `web/perf/node/dhtmlxLicense.test.ts` (5 Tests: `die Verbotsmuster treffen feste Beispielzeilen und lassen das erlaubte Paket durch`, `dhtmlx-gantt ist in der festgelegten Version ab 10.0.0 installiert und MIT`, `dhtmlx-gantt bringt keine weiteren Laufzeitpakete mit`, `die Sperrdatei enthält weder ein Test- oder PRO-Paket von DHTMLX noch SVAR`, `React ist genau einmal installiert`) | grün; Gegenprobe rot mit `expected 'MIT' to be 'Apache-2.0'`, zurückgenommen |

`pnpm --dir web run lint`, `typecheck` und `pnpm --dir web run e2e` (6 Playwright-Tests) grün auf dem Stand von `dc45de8`; `pnpm --dir web run test` grün bis auf `ganttAcceptance.test.ts`, der vor der neuen Messung erwartungsgemäß an der SVAR-Reihe scheiterte.

### F5: Messung

- Commit der Messung: `b677437` (volle Kennung in den Messdateien), echter Klon auf `testbox` aus einem Git-Bundle, sauberer Arbeitsbaum.
- Bibliothek `dhtmlx-gantt@10.1.1`, React 19.3.1, React DOM 19.3.1, `@playwright/test` 1.65.2, Browser `chromium 159.0.8154.6`, ohne Kopf, 1920 × 1080.
- Schwellendatei: `thresholdsSha256` in jeder Messdatei `5d3e6c5dae70f86b938996dcfcfe12f4dcc81a91940a18ce0869a9536fd9cd38`, gleich dem Hash in ADR 0005.
- Belegung vor dem Start (`tb-status`, 2026-12-09 01:43 MEZ): alle vier Plätze frei, Warteschlange leer, Last 0.96. Der Start war auf nach 01:00 MEZ gelegt, weil die Dateinamen das Datum in UTC tragen und die SVAR-Dateien vom 2026-12-08 sonst den Überschreibschutz ausgelöst hätten. `loadAvg1` je Lauf 0.89 bis 1.52, im Lauf `warm-3` 4.3; einen anderen Auftrag zeigt das Journal von `testbox` für diese Zeit nicht.
- Die Konsolenausgabe von Playwright ist nicht erhalten (Fehler in der Umleitung des Startbefehls, sie ging nach `/dev/null`). Beleg für das Ende jedes Tests sind die sechs Dateien: `gantt.perf.ts` schreibt eine Datei erst am Ende eines Tests.
- Messdateien:
  - `perf/results/2026-12-09/gantt-browser-cold-1.json`
  - `perf/results/2026-12-09/gantt-browser-cold-2.json`
  - `perf/results/2026-12-09/gantt-browser-cold-3.json`
  - `perf/results/2026-12-09/gantt-browser-warm-1.json`
  - `perf/results/2026-12-09/gantt-browser-warm-2.json`
  - `perf/results/2026-12-09/gantt-browser-warm-3.json`
- Abnahmetest `web/perf/node/ganttAcceptance.test.ts`: grün. `thresholdsFrozen.test.ts` (5 Tests) und `ResultFilesTest` grün. Gegenprobe zu `thresholdsFrozen.test.ts` (`maxMs` von `gantt.drag_frame` vorübergehend 101, nur in einer Wegwerfkopie auf `testbox`): rot in `die Schwellendatei hat den bei der Annahme in ADR 0005 festgehaltenen Hash` und `keine GANTT-Messdatei ist älter als decidedAt, jede trägt den Hash der heutigen Schwelle`.

Werte je Lauf in ms, auf 0.1 ms gerundet (ungerundet in den Messdateien); in Klammern die Schwelle aus ADR 0005, Werte ohne Klammer haben keine Schwelle:

| Lauf | Operation | Stichproben (min.) | Fehler | p50 | p95 | p99 | max | Ergebnis |
|---|---|---|---|---|---|---|---|---|
| cold-1 | `gantt.initial_render` | 20 (20) | 0 | 474.3 | 488.3 (≤ 2000) | 549.5 | 549.5 (≤ 3000) | hält |
| cold-1 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 33.5 (≤ 100) | hält |
| cold-1 | `gantt.drag_frame` | 3321 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | 66.7 (≤ 100) | hält |
| cold-1 | `gantt.drag_drop` | 20 (20) | 0 | 73.4 | 120.3 (≤ 200) | 139.0 | 139.0 (≤ 500) | hält |
| cold-1 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| cold-2 | `gantt.initial_render` | 20 (20) | 0 | 472.8 | 482.4 (≤ 2000) | 492.7 | 492.7 (≤ 3000) | hält |
| cold-2 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 33.4 (≤ 100) | hält |
| cold-2 | `gantt.drag_frame` | 3302 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | 50.0 (≤ 100) | hält |
| cold-2 | `gantt.drag_drop` | 20 (20) | 0 | 75.3 | 129.7 (≤ 200) | 147.3 | 147.3 (≤ 500) | hält |
| cold-2 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| cold-3 | `gantt.initial_render` | 20 (20) | 0 | 473.7 | 480.1 (≤ 2000) | 491.0 | 491.0 (≤ 3000) | hält |
| cold-3 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 16.8 (≤ 51) | 33.3 (≤ 100) | hält |
| cold-3 | `gantt.drag_frame` | 3356 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | 50.1 (≤ 100) | hält |
| cold-3 | `gantt.drag_drop` | 20 (20) | 0 | 71.7 | 131.9 (≤ 200) | 140.0 | 140.0 (≤ 500) | hält |
| cold-3 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-1 | `gantt.initial_render` | 20 (20) | 0 | 308.7 | 351.1 (≤ 2000) | 377.2 | 377.2 (≤ 3000) | hält |
| warm-1 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 16.8 (≤ 100) | hält |
| warm-1 | `gantt.drag_frame` | 3358 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | 50.1 (≤ 100) | hält |
| warm-1 | `gantt.drag_drop` | 20 (20) | 0 | 71.7 | 111.5 (≤ 200) | 128.1 | 128.1 (≤ 500) | hält |
| warm-1 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-2 | `gantt.initial_render` | 20 (20) | 0 | 306.8 | 359.7 (≤ 2000) | 364.9 | 364.9 (≤ 3000) | hält |
| warm-2 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.7 (≤ 34) | 16.8 (≤ 51) | 33.3 (≤ 100) | hält |
| warm-2 | `gantt.drag_frame` | 3031 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.4 (≤ 51) | 50.0 (≤ 100) | hält |
| warm-2 | `gantt.drag_drop` | 20 (20) | 0 | 73.5 | 132.9 (≤ 200) | 139.9 | 139.9 (≤ 500) | hält |
| warm-2 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |
| warm-3 | `gantt.initial_render` | 20 (20) | 0 | 435.4 | 542.5 (≤ 2000) | 576.8 | 576.8 (≤ 3000) | hält |
| warm-3 | `gantt.scroll_frame` | 2621 (1800) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 16.8 (≤ 51) | 66.6 (≤ 100) | hält |
| warm-3 | `gantt.drag_frame` | 2614 (1000) | 0 | 16.7 (≤ 18) | 16.8 (≤ 34) | 33.3 (≤ 51) | 66.6 (≤ 100) | hält |
| warm-3 | `gantt.drag_drop` | 20 (20) | 0 | 60.8 | 116.6 (≤ 200) | 136.4 | 136.4 (≤ 500) | hält |
| warm-3 | Leerlauf `idleFrameMs` | 120 Bilder | – | 16.7 (16.0 bis 17.5) | | | | gültig |

Ergebnis je Lauf gegen ADR 0005 („bedienbar"): cold-1 ja, cold-2 ja, cold-3 ja, warm-1 ja, warm-2 ja, warm-3 ja. Die Messreihe ist gültig (Leerlauf in allen sechs Läufen 16.7 ms).

### Abweichung: Messprogramm

ADR 0006 und Aufgabe 37 sagen, das Messprogramm bleibt unverändert. `web/perf/node/gantt.perf.ts` las den Namen der Bibliothek aber fest als `@svar-ui/react-gantt` aus `web/package.json`; nach dem Wechsel hätte `environment.library` `@svar-ui/react-gantt@undefined` gelautet, und die Auswertung nach `environment.library` wäre auf einer falschen Angabe gelaufen. Commit `b677437` ändert nur diese Konstante auf `dhtmlx-gantt`; Ablauf, Stichproben und Zeitmessung sind gleich. Der Prüfer bestätigt oder verwirft die Abweichung.

Entscheidung des Auftraggebers zu den Abweichungen (2026-12-10, im Chat „Annehmen, Abweichungen ok", eingetragen durch Claude): bestätigt sind (1) die Änderung der Konstante in `gantt.perf.ts` (`b677437`), (2) der zusätzliche Test 6 in `web/e2e/gantt.spec.ts` mit den Selektoren `linkLine` und `dialog` (`6b22263`, Sicherheitskorrektur zu `link_description`), (3) die Änderung an `GanttChart.tsx` nach der Messung ohne neue Messung (`6b22263`; sie wirkt nur bei Doppelklick auf eine Linie und im Löschdialog, die die Messung nicht berührt) und (4) der Commit `9b749c7`, der für sich allein nicht baut (der Kopf des Zweigs ist grün). Die Annahme des ADR folgt nach der menschlichen Sichtprüfung aus Aufgabe 37, Schritt 10, die noch offen ist; bis dahin bleibt der Status „vorgeschlagen".

### Beobachtungen

- Ein Probelauf vor der Messung (Ziel `/tmp`, nicht eingecheckt) auf dem belasteten Rechner (Last 4.4 bis 9.7, drei fremde Aufträge) überschritt die Schwelle (`gantt.drag_frame` `max` 133.4 ms in `warm-3`, `gantt.scroll_frame` `p95` 33.4 ms in `warm-2`). Er zählt nach ADR 0005 nicht; er zeigt, dass die Bildabstände auf Last des Rechners reagieren.
- `gantt.drag_drop` liegt mit `p95` 111.5 bis 132.9 ms näher an der Schwelle (200 ms) als bei SVAR (68.5 bis 75.4 ms); die erste Darstellung ist mit `p95` 351.1 bis 542.5 ms deutlich schneller (SVAR 1382.6 bis 1766.7 ms).
- Waagerechter Scrollweg wie bei SVAR klein (gerechnet etwa 130 px, nicht gemessen), weil das Jahr bei 1920 px in die Breite passen muss: Die Bibliothek rendert Balken nur bis 200 px und Linien nur bis 100 px außerhalb des sichtbaren Bereichs, auch waagerecht (Quelltext, `isInViewPort` der Ebenen).
- Nach dem Ziehen um 160 px rundet die Bibliothek auf `config.time_step` (60 min); Test 3 sah einen neuen Anfang 147 px weiter rechts.

### Beobachtete Lücken der Community-Ausgabe

- Nur das, was die Spike-Tests und der Quelltext zeigen: Es gibt keine React-Komponente (`ReactGantt` ist PRO); der Adapter bindet die Bibliothek selbst in den Lebenszyklus von React ein.
- Die Vorlage `task_text` und alle eigenen Vorlagen setzen HTML ungeschützt ein; jeder Text aus den Daten muss über `escapeHTML` laufen. Eine einstellbare HTML-Richtlinie (`applyTemplatePolicy`) wird exportiert, aber im Paket nirgends angewandt.
- Auch die Standardvorlagen setzen Texte aus den Daten ungeschützt ein: `link_description` (`"<b>" + Text + "</b>"`) landet bei einem Doppelklick auf eine Linie ohne `readonly` in einem Bestätigungsdialog, der den Text als HTML einsetzt (`codebase/dhtmlxgantt.es.js`, `_delete_link_confirm`, `_simple_confirm`); nach „OK" löscht die Bibliothek die Linie, ohne dass der Adapter davon erfährt, und der Dialog ist englisch. Gefunden in der Prüfung nach der Messung; der Adapter überschreibt `link_description` mit `escapeHTML` und schaltet den Doppelklick ab (`gantt.spec.ts`, Test 6, vor der Änderung rot mit einem offenen `.gantt_modal_box`). `drag_link` bleibt Standard: Es setzt HTML nur beim Ziehen neuer Linien ein, das ist abgeschaltet (`drag_links` `false`), und die Bibliothek ruft es bei jeder gezeichneten Linie für `aria-label` über `setAttribute` auf, also ohne HTML; ein Überschreiben hätte den gemessenen Zeichenweg geändert. Für Stufe 1, wenn Linien bearbeitbar werden, sind alle Standardvorlagen mit Text zu überschreiben (`drag_link`, dazu `tooltip_text` und `quick_info_content`, falls die Erweiterungen Tooltip und Quick Info eingeschaltet werden).
- Die Bibliothek setzt `aria-label` an jedem Balken aus ihren englischen Standardtexten (zum Beispiel `Task: AP 2, Start date: 2027-01-04, …`). Test 5 prüft nur sichtbaren Text; für Stufe 1 müssen diese Texte über den Katalog oder ein deutsches Gebietsschema der Bibliothek kommen.
- Ein verschobener Balken lässt die Bibliothek die Termine der Elternelemente (`type: "project"`) selbst neu berechnen; der Adapter meldet nur den gezogenen Balken. Für Stufe 2, in der der Rechenkern Termine setzt, gilt wie bei SVAR: diese Eigenrechnung abschalten oder zurücknehmen.
- Laut `README.md` des Pakets („Community vs PRO") fehlen in der MIT-Ausgabe unter anderem automatische Terminplanung, kritischer Pfad, Arbeitszeitkalender, Basispläne, Einschränkungen und Mehrfachauswahl. Der Spike hat diese Funktionen nicht gebraucht und nicht geprüft.

## Nachtrag 2026-12-11: Annahme und Wunsch des Auftraggebers zu Abhängigkeitslinien

Bei der Sichtprüfung hat der Auftraggeber die Darstellung als gut bewertet und ADR 0006 angenommen. Dazu äußerte er einen Wunsch für die Bedienung, der nicht Teil von S0-9 ist und in S2-3 (GANTT-Bedienung) gehört:

- Eine Abhängigkeitslinie lässt sich per Klick markieren. Sie bleibt dick, solange sie ausgewählt ist, und wird erst durch einen Klick in den leeren Hintergrund abgewählt.
- Linien lassen sich beschriften.
- Linien lassen sich farblich markieren.

Machbarkeit in der MIT-Ausgabe 10.1.1, nur am Quelltext des Pakets abgelesen, nicht im Spike erprobt:

- **Farbe:** möglich. Eine Linie mit Eigenschaft `color` setzt `--dhx-gantt-link-background` (`codebase/dhtmlxgantt.es.js`, Zeichenweg der Linien).
- **Markieren:** voraussichtlich möglich über die Ereignisse `onLinkClick` und `onEmptyClick` sowie die Vorlage `link_class` (CSS-Klasse für die ausgewählte Linie). Die Auswahl hielte der Adapter, nicht die Bibliothek.
- **Beschriften:** nicht eingebaut. Eigene Ebenen (`addLinkLayer`, `addTaskLayer`) entfernt die MIT-Ausgabe ausdrücklich (`delete t.addTaskLayer, delete t.addLinkLayer`); sie gehören zur PRO-Ausgabe, deren Lizenz nach der Regel dieses ADR ausgeschlossen ist. Eine Beschriftung müsste der Adapter selbst über die Zeichenfläche legen und bei Scrollen, Zoomen und Ziehen nachführen. Das ist Aufwand und ein Risiko für die Schwelle aus ADR 0005 bei 5 000 Arbeitspaketen; es ist nicht gemessen.

Die Annahme dieses ADR hängt nicht an dem Wunsch. Die drei Punkte stehen als Anforderung bei S2-3 in der Roadmap.

## Nachtrag 2026-12-12: Wunsch des Auftraggebers zu Meilensteinen

Der Auftraggeber hat den Wunsch für S2-3 erweitert:

- Meilensteine lassen sich einfärben.
- Optional werden alle Knoten und Abhängigkeitslinien, die vor einem Meilenstein liegen, in der Farbe dieses Meilensteins gezeichnet, abgeschwächt (etwa mit Transparenz), so dass der Weg zum Meilenstein erkennbar ist.

Machbarkeit in der MIT-Ausgabe 10.1.1, nicht am Quelltext geprüft und nicht im Spike erprobt:

- **Meilenstein einfärben:** voraussichtlich möglich. Meilensteine sind ein Aufgabentyp der Bibliothek; eine Aufgabe trägt eine Eigenschaft `color`, alternativ setzt die Vorlage `task_class` eine CSS-Klasse.
- **Vorgänger in der Farbe des Meilensteins:** Die Bibliothek bietet das nicht an. Der Adapter bestimmt die Vorgänger selbst, indem er die Abhängigkeiten vom Meilenstein aus rückwärts durchläuft, und setzt für die gefundenen Aufgaben und Linien eine Klasse über `task_class` und `link_class`. Die Transparenz entsteht im CSS. Offen ist, wie Aufgaben gefärbt werden, die vor zwei Meilensteinen mit verschiedenen Farben liegen (zum Beispiel der nächstgelegene Meilenstein gewinnt), und ob die Berechnung bei 5 000 Arbeitspaketen innerhalb der Schwelle aus ADR 0005 bleibt; beides ist bei S2-3 zu klären und zu messen.

Die Annahme dieses ADR hängt auch an diesem Wunsch nicht. Er steht bei S2-3 in der Roadmap.
