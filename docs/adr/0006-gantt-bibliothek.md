# ADR 0006: GANTT-Bibliothek nach dem Spike mit 5 000 Arbeitspaketen

- Status: vorgeschlagen
- Datum: 2026-12-08
- Aufgabe: S0-9
- Geprüft von: (Name des menschlichen Prüfers)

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

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-08). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.
