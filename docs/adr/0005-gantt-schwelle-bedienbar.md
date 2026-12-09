# ADR 0005: Schwelle für „bedienbar" bei 5 000 Arbeitspaketen im GANTT

- Status: angenommen
- Datum: 2026-12-08
- Aufgabe: S0-9
- Geprüft von: MR (Auftraggeber) (Annahme im Chat, eingetragen durch Claude)

## Kontext

Die Roadmap verlangt, dass die GANTT-Darstellung 5 000 Arbeitspakete anzeigt und eine vorab festgelegte Schwelle für Scrollen und Ziehen hält. Die Schwelle steht fest, bevor `web/src/gantt/GanttChart.tsx` entsteht.

Die Zahlen unten folgen Messregel 4: Sie richten sich nach dem, was für die Bedienung annehmbar ist, nicht nach Messwerten. Seit der Annahme ändert sie niemand mehr, weder in diesem ADR noch in `web/perf/gantt-thresholds.json`.

Berichtigung vom 2026-12-07 nach der Fremdprüfung Welle 1 (`docs/nachweise/fremdpruefung-welle-1.md`): `minSamples` von `gantt.initial_render` ist von 10 auf 20 angehoben, und je Lauf gibt es 20 statt 10 Ladevorgänge. Bei 10 Stichproben war das 95. Perzentil nach Nearest Rank der größte Wert (Rang `ceil(0.95 · 10) = 10`), `maxMs` griff also nie allein. Ergänzt sind die Begriffe Nearest Rank und `errors`, die Eckdaten von `testbox` und die Begründung der Zahlen. Die übrigen Befunde der Prüfer (Gemini, DeepSeek, Runde 4 mit agy) standen als zehn offene Punkte mit je einer Empfehlung in diesem ADR.

Annahme am 2026-12-08 (Entscheidung E5): Der Auftraggeber hat das ADR im Chat „mit allen Empfehlungen" angenommen. Übernommen sind damit: `maxMs` 100 statt 250 beim Scrollen und Ziehen (Punkt 1); neues `p50Ms` 18 beim Scrollen und Ziehen (Punkt 2); neue Operation `gantt.drag_drop`, aber nicht Auf- und Zuklappen und Zoom (Punkt 3); Endpunkt der ersten Darstellung bleibt (Punkt 4); Folge nach `maxInvalidSeries` (Punkt 5); „kalt" gilt nur für die erste Darstellung (Punkt 6); eine Schwelle für kalt und warm (Punkt 7); `idleFrameMs` bis 17.5 ms (Punkt 8); keine Änderung an der Messdatei wegen der Zahl der Abhängigkeiten (Punkt 9); `minSamples` 20 statt 90. Perzentil (Punkt 10). Die Ergebnisse stehen in den Abschnitten unten; der Abschnitt mit den offenen Punkten ist gestrichen.

## Entscheidung

### Begriffe

„Bedienbar" heißt: Alle folgenden Bedingungen gelten in jedem der 6 Läufe (3 kalt, 3 warm), nicht im Mittel.

Perzentile werden nach Nearest Rank bestimmt: Das p. Perzentil von n Stichproben ist der Wert auf Rang `ceil(p / 100 · n)` der aufsteigend sortierten Stichproben (`percentile` in `web/perf/stats.ts`, Aufgabe 38). Damit ein Perzentil nicht mit dem größten Wert zusammenfällt, muss dieser Rang kleiner als n sein. Für das 95. Perzentil gilt das ab n = 20, für das 99. ab n = 100. `web/perf/node/thresholdsSampling.test.ts` prüft das für jede Operation der Schwellendatei.

`errors` ist die Zahl der Funktionsfehler eines Laufs je Operation, wie sie das Messprogramm zählt (Aufgabe 38, Ablauf Punkte 5 und 6): `AP 5000` ist am Ende des senkrechten Scrollens in keiner Zeile sichtbar; `scrollTop` hat sich beim senkrechten Scrollen nicht geändert; `scrollLeft` ist nach dem waagerechten Scrollen nicht größer als 0 (alle drei bei `gantt.scroll_frame`); nach dem Ziehen eines Balkens ist die Zahl der gemeldeten `onTaskMove` nicht innerhalb von 5000 ms um genau 1 gestiegen (bei `gantt.drag_frame` und `gantt.drag_drop`).

### Zahlen

- `gantt.initial_render` läuft von `performance.timeOrigin` bis zum zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. Je Lauf mindestens 20 Stichproben; das 95. Perzentil (Rang 19 von 20) liegt bei höchstens 2000 ms, der größte Wert bei höchstens 3000 ms.
- `gantt.scroll_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Scrollen. Je Lauf mindestens 1800 Stichproben; das 50. Perzentil liegt bei höchstens 18 ms, das 95. Perzentil bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 100 ms.
- `gantt.drag_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Ziehen eines Balkens. Je Lauf mindestens 1000 Stichproben; das 50. Perzentil liegt bei höchstens 18 ms, das 95. Perzentil bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 100 ms.
- `gantt.drag_drop` ist die Zeit vom Loslassen eines gezogenen Balkens (Zeitstempel des Ereignisses `pointerup`) bis zum zweiten Bild, nachdem die Seite das zugehörige `onTaskMove` angezeigt hat. Je Lauf mindestens 20 Stichproben (20 gezogene Balken); das 95. Perzentil (Rang 19 von 20) liegt bei höchstens 200 ms, der größte Wert bei höchstens 500 ms.
- 34 ms heißt höchstens ein ausgelassenes Bild bei 60 Hz, 18 ms heißt: der typische Bildabstand ist 60 Hz.
- Der Bildabstand im Leerlauf liegt zwischen 16.0 ms und 17.5 ms; sonst ist der Messaufbau ungültig.
- Je Bibliothek darf eine Messreihe höchstens 2-mal wegen ungültigen Messaufbaus wiederholt werden. Eine Messreihe mit gültigem Aufbau wird nie wiederholt.

### Begründung der Zahlen

Die Begründung ist am 2026-12-07 nachgetragen und bei der Annahme am 2026-12-08 um die Entscheidungen zu den offenen Punkten ergänzt.

- **Erste Darstellung, Endpunkt:** `gantt.initial_render` endet am zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. Das misst „etwas ist sichtbar", nicht „bedienbar". Der Endpunkt bleibt, weil er eindeutig messbar ist und Scrollen, Ziehen und Ablegen die Bedienbarkeit danach eigens prüfen. Eine eigene Operation für „bedienbar nach dem Laden" gibt es nicht.
- **Erste Darstellung, 2000 ms im 95. Perzentil:** Das Öffnen der Planansicht ist ein Seitenwechsel, kein Klick innerhalb der Seite. Wartezeiten bis etwa 1 s nimmt der Benutzer als Fluss wahr, ab etwa 10 s verliert er die Aufmerksamkeit (Nielsen, Antwortzeiten); dazwischen ist eine Wartezeit spürbar, aber hinnehmbar. 2 s liegt im unteren Teil dieses Bereichs und entspricht dem Ziel von RAIL für wiederholte Seitenaufrufe. Die Messung läuft auf einem Desktop-Rechner ohne Drosselung gegen `vite preview` auf demselben Rechner, ohne Netz und ohne Server-Antwortzeit. Die Zahl ist darum streng gemeint: Sie misst nur die Arbeit des Browsers.
- **Erste Darstellung, 3000 ms als größter Wert:** Einzelne Ausreißer (zum Beispiel Speicherbereinigung, oder im kalten Lauf leerer Cache und erstes Übersetzen des JavaScript) sind bis zum 1,5-fachen des 95. Perzentils erlaubt. Erst mit 20 Stichproben ist das eine eigene Bedingung (siehe Begriffe).
- **Erste Darstellung, eine Schwelle für kalt und warm:** Nach Messregel 4 zählt, was der Benutzer erträgt, und das hängt nicht am Cache. Getrennte, strengere Zahlen für den warmen Lauf gibt es darum nicht.
- **20 Stichproben:** die kleinste Zahl, bei der das 95. Perzentil nach Nearest Rank nicht der größte Wert ist (Rang 19 von 20). Das Messprogramm lädt die Seite je Lauf 20-mal (Messaufbau). Die Alternative, bei 10 Ladevorgängen das 90. Perzentil zu prüfen, ist verworfen: Alle Operationen bleiben beim 95. Perzentil, der Preis sind 10 Ladevorgänge mehr je Lauf. Ob `timeout` 900 000 ms je Test dafür reicht, zeigt der Probelauf in Aufgabe 38, Schritt 8.
- **Scrollen und Ziehen, 34 ms im 95. und 51 ms im 99. Perzentil:** Ein Bild dauert bei 60 Hz 16.7 ms. 34 ms erlaubt in 95 von 100 Bildern höchstens ein ausgelassenes Bild, 51 ms in 99 von 100 Bildern höchstens zwei. Das ist bewusst streng: Ruckeln beim Scrollen und ein Balken, der dem Mauszeiger hinterherläuft, fallen sofort auf.
- **Scrollen und Ziehen, 18 ms im 50. Perzentil:** Mit 34 ms im 95. Perzentil allein bestünde ein Lauf, der durchgehend mit 30 Bildern je Sekunde (33.3 ms) läuft. Der typische Bildabstand soll 60 Hz sein, nicht 30 Hz; 18 ms lässt dem Soll von 16.7 ms wenig Spiel.
- **Scrollen und Ziehen, 100 ms als größter Wert:** Auf eine Eingabe soll innerhalb von 100 ms eine sichtbare Antwort folgen (RAIL). Ein Hänger von einer Viertelsekunde ist beim Ziehen deutlich sichtbar; der Vorschlag 250 ms ist darum verworfen. Ein einzelner Ausreißer der Speicherbereinigung über 100 ms lässt die Bibliothek durchfallen; das ist nach Messregel 4 gewollt, weil der Benutzer ihn sieht.
- **Ablegen, 200 ms im 95. Perzentil und 500 ms als größter Wert:** Das Ablegen gehört zum Ziehen: Nach dem Loslassen muss der Balken an der neuen Stelle stehen und die Änderung gemeldet sein. 200 ms bleibt im Bereich, den der Benutzer noch als unmittelbare Folge seiner Handlung wahrnimmt; ein einzelner Ausreißer darf bis 500 ms gehen. 20 Stichproben aus demselben Grund wie bei der ersten Darstellung.
- **Keine Schwellen für Auf- und Zuklappen und Zoom:** Das Abnahmekriterium der Roadmap nennt nur Anzeigen, Scrollen und Ziehen, und die Globalen Vorgaben („Umfang") verbieten Zusätzliches. Beide sind als Prüfpunkt für Stufe 2 vorgemerkt (Folgen).
- **1800 und 1000 Stichproben:** Eine Stichprobe ist ein Bildabstand, nicht ein Bild; n Bilder einer Erfassung ergeben n − 1 Abstände. Das Messprogramm sammelt je Lauf beim Scrollen mindestens 1500 Abstände senkrecht und 300 waagerecht (1800) und beim Ziehen 20 Balken mit je 60 Bewegungen (je Balken eine Erfassung mit 59 Abständen, zusammen 1180, also mehr als 1000; Aufgabe 38, Ablauf Punkte 5 und 6). Bei 1800 und 1000 Stichproben liegt das 99. Perzentil auf Rang 1782 von 1800 und 990 von 1000, also nicht auf dem größten Wert.
- **Leerlauf 16.0 bis 17.5 ms:** Bei 60 Hz ist der Soll-Abstand 16.7 ms. Liegt der Median im Leerlauf außerhalb, ist der Rechner belastet oder der Browser gedrosselt, und die Messung sagt nichts über die Bibliothek. Die vorgeschlagene Obergrenze 18.5 ms für einen geteilten Rechner ist verworfen: `testbox` wird während der Messung allein genutzt, und für Ausreißer gibt es `maxInvalidSeries`.
- **Höchstens 2 ungültige Messreihen:** Wer einen ungültigen Aufbau zweimal nicht beheben kann, hat ein Problem mit dem Messrechner, nicht mit der Bibliothek. Weitere Wiederholungen würden das Ergebnis vom Zufall abhängig machen.
- **Zahl der Abhängigkeiten:** Die Messdatei weist die 7 500 Abhängigkeiten nicht eigens aus. Das bleibt so; Aufgabe 37 prüft, dass alle Linien gezeichnet sind, und der Datensatz ist durch `makeSampleProject(5000, 1)` festgelegt.

### Funktion

Nach dem Scrollen an das Ende ist die Zeile des letzten Arbeitspakets (`AP 5000`) sichtbar. Ein Ziehen meldet genau ein `onTaskMove` für den gezogenen Balken. Kein Lauf hat `errors > 0`.

### Messaufbau

Rechner `testbox` (Intel Core i5-9400, 6 Kerne, 14 GB RAM, Ubuntu 26.04; während der Messung allein genutzt), Chromium aus `@playwright/test`, ohne Kopf, Fenster 1920 × 1080, Skalierung 1, keine Drosselung, gebaute Anwendung über `vite preview`. Datensatz `makeSampleProject(5000, 1)` mit 7 500 Abhängigkeiten, alle Container aufgeklappt. Kalt: je Ladevorgang ein neuer Browser-Prozess mit leerem Cache. Im kalten Lauf ist nur die erste Darstellung kalt; Scrollen, Ziehen und Ablegen messen eine frisch geladene Seite, denn ein Benutzer scrollt erst nach dem Laden. Warm: derselbe Browser-Prozess nach 120 Sekunden Vorlauf derselben Last. Je Lauf 20 Ladevorgänge, 20 gezogene Balken und die Mindestzahl an Bildern aus `minSamples`. Für kalte und warme Läufe gilt dieselbe Schwelle. Ein Lauf ist ungültig, wenn der Bildabstand im Leerlauf (Median über 120 Bilder) außerhalb `idleFrameMs` liegt.

Alle Zahlen (ms, ohne Tausendertrennung, Punkt als Dezimalzeichen):

| Größe | minSamples | p50Ms | p95Ms | p99Ms | maxMs |
|---|---|---|---|---|---|
| gantt.initial_render | 20 | - | 2000 | - | 3000 |
| gantt.scroll_frame | 1800 | 18 | 34 | 51 | 100 |
| gantt.drag_frame | 1000 | 18 | 34 | 51 | 100 |
| gantt.drag_drop | 20 | - | 200 | - | 500 |
| idleFrameMs | 16 | 17.5 |
| maxInvalidSeries | 2 |

## Belege

Messung mit Aufgabe 38: ADR 0006 (`docs/adr/0006-gantt-bibliothek.md`), Messdateien `perf/results/2026-12-08/gantt-browser-{cold,warm}-{1,2,3}.json` (Commit `6109483`); nach dem Wechsel zu DHTMLX Gantt (ADR 0006, Nachtrag 2026-12-09) `perf/results/2026-12-09/gantt-browser-{cold,warm}-{1,2,3}.json` (Commit `b677437`). Maschinenlesbare Quelle der Schwelle: `web/perf/gantt-thresholds.json`, bei der Annahme eingefroren:

- SHA-256 der Schwellendatei: 5d3e6c5dae70f86b938996dcfcfe12f4dcc81a91940a18ce0869a9536fd9cd38

## Folgen

Hält SVAR React Gantt die Schwelle nicht, gilt die Abbruchregel der Roadmap: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche (5 Arbeitstage ab dem Tag des roten Abnahmetests). Die Schwelle wird dabei nicht geändert.

Nach `maxInvalidSeries` ungültigen Messreihen je Bibliothek ist die Messung vertagt: Stopp und Vorlage beim Auftraggeber. Die Abbruchregel greift dann nicht, denn ein ungültiger Messaufbau ist kein Befund gegen die Bibliothek.

Ab der Annahme ist jedes Byte der Schwellendatei eingefroren. Jede spätere Änderung, auch an Leerzeichen, macht jede GANTT-Messdatei ungültig (Hash `thresholdsSha256` in der Messdatei) und lässt `web/perf/node/thresholdsFrozen.test.ts` scheitern (Hash unter „Belege").

Prüfpunkt für Stufe 2: Schwellen für Auf- und Zuklappen (`gantt.toggle_collapse`, Vorschlag der Fremdprüfung 200 und 500 ms) und Zoom (`gantt.zoom`, Vorschlag 400 ms im 95. Perzentil). Sie gehören nicht zu Stufe 0.
