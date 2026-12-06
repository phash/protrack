# ADR 0005: Schwelle für „bedienbar" bei 5 000 Arbeitspaketen im GANTT

- Status: vorgeschlagen
- Datum: 2026-12-06
- Aufgabe: S0-9
- Geprüft von:

## Kontext

Die Roadmap verlangt, dass die GANTT-Darstellung 5 000 Arbeitspakete anzeigt und eine vorab festgelegte Schwelle für Scrollen und Ziehen hält. Die Schwelle steht fest, bevor `web/src/gantt/GanttChart.tsx` entsteht.

Die Zahlen unten sind ein Vorschlag nach Messregel 4: Sie richten sich nach dem, was für die Bedienung annehmbar ist, nicht nach Messwerten. Der Auftraggeber darf sie vor der Annahme ändern (in diesem ADR und in `web/perf/gantt-thresholds.json` gleich), danach niemand mehr. Mit der Annahme werden `Datum` und `decidedAt` auf den Tag der Annahme gesetzt.

## Entscheidung

### Begriffe

„Bedienbar" heißt: Alle folgenden Bedingungen gelten in jedem der 6 Läufe (3 kalt, 3 warm), nicht im Mittel.

### Zahlen

- `gantt.initial_render` läuft von `performance.timeOrigin` bis zum zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. Je Lauf mindestens 10 Stichproben; das 95. Perzentil liegt bei höchstens 2000 ms, der größte Wert bei höchstens 3000 ms.
- `gantt.scroll_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Scrollen. Je Lauf mindestens 1800 Stichproben; das 95. Perzentil liegt bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 250 ms.
- `gantt.drag_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Ziehen eines Balkens. Je Lauf mindestens 1000 Stichproben; das 95. Perzentil liegt bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 250 ms.
- 34 ms heißt höchstens ein ausgelassenes Bild bei 60 Hz.
- Der Bildabstand im Leerlauf liegt zwischen 16.0 ms und 17.5 ms; sonst ist der Messaufbau ungültig.
- Je Bibliothek darf eine Messreihe höchstens 2-mal wegen ungültigen Messaufbaus wiederholt werden. Eine Messreihe mit gültigem Aufbau wird nie wiederholt.

### Funktion

Nach dem Scrollen an das Ende ist die Zeile des letzten Arbeitspakets (`AP 5000`) sichtbar. Ein Ziehen meldet genau ein `onTaskMove` für den gezogenen Balken. Kein Lauf hat `errors > 0`.

### Messaufbau

Rechner `testbox`, Chromium aus `@playwright/test`, ohne Kopf, Fenster 1920 × 1080, Skalierung 1, keine Drosselung, gebaute Anwendung über `vite preview`. Datensatz `makeSampleProject(5000, 1)` mit 7 500 Abhängigkeiten, alle Container aufgeklappt. Kalt: je Ladevorgang ein neuer Browser-Prozess mit leerem Cache. Warm: derselbe Browser-Prozess nach 120 Sekunden Vorlauf derselben Last. Je Lauf 10 Ladevorgänge und die Mindestzahl an Bildern aus `minSamples`. Ein Lauf ist ungültig, wenn der Bildabstand im Leerlauf (Median über 120 Bilder) außerhalb `idleFrameMs` liegt.

Alle Zahlen (ms, ohne Tausendertrennung, Punkt als Dezimalzeichen):

| Größe | minSamples | p95Ms | p99Ms | maxMs |
|---|---|---|---|---|
| gantt.initial_render | 10 | 2000 | - | 3000 |
| gantt.scroll_frame | 1800 | 34 | 51 | 250 |
| gantt.drag_frame | 1000 | 34 | 51 | 250 |
| idleFrameMs | 16 | 17.5 |
| maxInvalidSeries | 2 |

## Belege

Leer bis Aufgabe 38. Maschinenlesbare Quelle der Schwelle: `web/perf/gantt-thresholds.json`.

## Folgen

Hält SVAR React Gantt die Schwelle nicht, gilt die Abbruchregel der Roadmap: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche (5 Arbeitstage ab dem Tag des roten Abnahmetests). Die Schwelle wird dabei nicht geändert.
