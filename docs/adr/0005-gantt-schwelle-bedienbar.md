# ADR 0005: Schwelle für „bedienbar" bei 5 000 Arbeitspaketen im GANTT

- Status: vorgeschlagen
- Datum: 2026-12-06
- Aufgabe: S0-9
- Geprüft von:

## Kontext

Die Roadmap verlangt, dass die GANTT-Darstellung 5 000 Arbeitspakete anzeigt und eine vorab festgelegte Schwelle für Scrollen und Ziehen hält. Die Schwelle steht fest, bevor `web/src/gantt/GanttChart.tsx` entsteht.

Die Zahlen unten sind ein Vorschlag nach Messregel 4: Sie richten sich nach dem, was für die Bedienung annehmbar ist, nicht nach Messwerten. Der Auftraggeber darf sie vor der Annahme ändern (in diesem ADR und in `web/perf/gantt-thresholds.json` gleich), danach niemand mehr. Mit der Annahme werden `Datum` und `decidedAt` auf den Tag der Annahme gesetzt.

Berichtigung vom 2026-12-07 nach der Fremdprüfung Welle 1 (`docs/nachweise/fremdpruefung-welle-1.md`): `minSamples` von `gantt.initial_render` ist von 10 auf 20 angehoben, und je Lauf gibt es 20 statt 10 Ladevorgänge. Bei 10 Stichproben war das 95. Perzentil nach Nearest Rank der größte Wert (Rang `ceil(0.95 · 10) = 10`), `maxMs` griff also nie allein. Ergänzt sind die Begriffe Nearest Rank und `errors`, die Eckdaten von `testbox` und die Begründung der Zahlen. Die übrigen Befunde der Prüfer sind nicht entschieden; sie stehen im Abschnitt „Offene Punkte zur Annahme".

## Entscheidung

### Begriffe

„Bedienbar" heißt: Alle folgenden Bedingungen gelten in jedem der 6 Läufe (3 kalt, 3 warm), nicht im Mittel.

Perzentile werden nach Nearest Rank bestimmt: Das p. Perzentil von n Stichproben ist der Wert auf Rang `ceil(p / 100 · n)` der aufsteigend sortierten Stichproben (`percentile` in `web/perf/stats.ts`, Aufgabe 38). Damit ein Perzentil nicht mit dem größten Wert zusammenfällt, muss dieser Rang kleiner als n sein. Für das 95. Perzentil gilt das ab n = 20, für das 99. ab n = 100. `web/perf/node/thresholdsSampling.test.ts` prüft das für jede Operation der Schwellendatei.

`errors` ist die Zahl der Funktionsfehler eines Laufs je Operation, wie sie das Messprogramm zählt (Aufgabe 38, Ablauf Punkte 5 und 6): `AP 5000` ist am Ende des senkrechten Scrollens in keiner Zeile sichtbar; `scrollTop` hat sich beim senkrechten Scrollen nicht geändert; `scrollLeft` ist nach dem waagerechten Scrollen nicht größer als 0; nach dem Ziehen eines Balkens ist die Zahl der gemeldeten `onTaskMove` nicht um genau 1 gestiegen.

### Zahlen

- `gantt.initial_render` läuft von `performance.timeOrigin` bis zum zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. Je Lauf mindestens 20 Stichproben; das 95. Perzentil (Rang 19 von 20) liegt bei höchstens 2000 ms, der größte Wert bei höchstens 3000 ms.
- `gantt.scroll_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Scrollen. Je Lauf mindestens 1800 Stichproben; das 95. Perzentil liegt bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 250 ms.
- `gantt.drag_frame` ist der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`) beim Ziehen eines Balkens. Je Lauf mindestens 1000 Stichproben; das 95. Perzentil liegt bei höchstens 34 ms, das 99. Perzentil bei höchstens 51 ms, der größte Wert bei höchstens 250 ms.
- 34 ms heißt höchstens ein ausgelassenes Bild bei 60 Hz.
- Der Bildabstand im Leerlauf liegt zwischen 16.0 ms und 17.5 ms; sonst ist der Messaufbau ungültig.
- Je Bibliothek darf eine Messreihe höchstens 2-mal wegen ungültigen Messaufbaus wiederholt werden. Eine Messreihe mit gültigem Aufbau wird nie wiederholt.

### Begründung der Zahlen

Die Begründung ist am 2026-12-07 nachgetragen. Sie ändert keine Zahl; die Zahlen bleiben ein Vorschlag nach Messregel 4.

- **Erste Darstellung, 2000 ms im 95. Perzentil:** Das Öffnen der Planansicht ist ein Seitenwechsel, kein Klick innerhalb der Seite. Wartezeiten bis etwa 1 s nimmt der Benutzer als Fluss wahr, ab etwa 10 s verliert er die Aufmerksamkeit (Nielsen, Antwortzeiten); dazwischen ist eine Wartezeit spürbar, aber hinnehmbar. 2 s liegt im unteren Teil dieses Bereichs und entspricht dem Ziel von RAIL für wiederholte Seitenaufrufe. Die Messung läuft auf einem Desktop-Rechner ohne Drosselung gegen `vite preview` auf demselben Rechner, ohne Netz und ohne Server-Antwortzeit. Die Zahl ist darum streng gemeint: Sie misst nur die Arbeit des Browsers.
- **Erste Darstellung, 3000 ms als größter Wert:** Einzelne Ausreißer (zum Beispiel Speicherbereinigung, oder im kalten Lauf leerer Cache und erstes Übersetzen des JavaScript) sind bis zum 1,5-fachen des 95. Perzentils erlaubt. Erst mit 20 Stichproben ist das eine eigene Bedingung (siehe Begriffe).
- **20 Stichproben:** die kleinste Zahl, bei der das 95. Perzentil nach Nearest Rank nicht der größte Wert ist (Rang 19 von 20). Das Messprogramm lädt die Seite je Lauf 20-mal (Messaufbau).
- **Scrollen und Ziehen, 34 ms im 95. und 51 ms im 99. Perzentil:** Ein Bild dauert bei 60 Hz 16.7 ms. 34 ms erlaubt in 95 von 100 Bildern höchstens ein ausgelassenes Bild, 51 ms in 99 von 100 Bildern höchstens zwei. Das ist bewusst streng: Ruckeln beim Scrollen und ein Balken, der dem Mauszeiger hinterherläuft, fallen sofort auf.
- **Scrollen und Ziehen, 250 ms als größter Wert:** Ein einzelner Hänger je Lauf (zum Beispiel beim ersten Zeichnen eines neuen Zeilenbereichs) bleibt unter einer Viertelsekunde. Ob stattdessen 100 ms gelten (Antwortzeit nach RAIL), ist offener Punkt 1.
- **1800 und 1000 Stichproben:** Eine Stichprobe ist ein Bildabstand, nicht ein Bild; n Bilder einer Erfassung ergeben n − 1 Abstände. Das Messprogramm sammelt je Lauf beim Scrollen mindestens 1500 Abstände senkrecht und 300 waagerecht (1800) und beim Ziehen 5 Balken mit je 240 Bewegungen (etwa 1200 Abstände, also mehr als 1000; Aufgabe 38, Ablauf Punkte 5 und 6). Bei 1800 und 1000 Stichproben liegt das 99. Perzentil auf Rang 1782 von 1800 und 990 von 1000, also nicht auf dem größten Wert.
- **Leerlauf 16.0 bis 17.5 ms:** Bei 60 Hz ist der Soll-Abstand 16.7 ms. Liegt der Median im Leerlauf außerhalb, ist der Rechner belastet oder der Browser gedrosselt, und die Messung sagt nichts über die Bibliothek.
- **Höchstens 2 ungültige Messreihen:** Wer einen ungültigen Aufbau zweimal nicht beheben kann, hat ein Problem mit dem Messrechner, nicht mit der Bibliothek. Weitere Wiederholungen würden das Ergebnis vom Zufall abhängig machen.

### Funktion

Nach dem Scrollen an das Ende ist die Zeile des letzten Arbeitspakets (`AP 5000`) sichtbar. Ein Ziehen meldet genau ein `onTaskMove` für den gezogenen Balken. Kein Lauf hat `errors > 0`.

### Messaufbau

Rechner `testbox` (Intel Core i5-9400, 6 Kerne, 14 GB RAM, Ubuntu 26.04; während der Messung allein genutzt), Chromium aus `@playwright/test`, ohne Kopf, Fenster 1920 × 1080, Skalierung 1, keine Drosselung, gebaute Anwendung über `vite preview`. Datensatz `makeSampleProject(5000, 1)` mit 7 500 Abhängigkeiten, alle Container aufgeklappt. Kalt: je Ladevorgang ein neuer Browser-Prozess mit leerem Cache. Warm: derselbe Browser-Prozess nach 120 Sekunden Vorlauf derselben Last. Je Lauf 20 Ladevorgänge und die Mindestzahl an Bildern aus `minSamples`. Ein Lauf ist ungültig, wenn der Bildabstand im Leerlauf (Median über 120 Bilder) außerhalb `idleFrameMs` liegt.

Alle Zahlen (ms, ohne Tausendertrennung, Punkt als Dezimalzeichen):

| Größe | minSamples | p95Ms | p99Ms | maxMs |
|---|---|---|---|---|
| gantt.initial_render | 20 | 2000 | - | 3000 |
| gantt.scroll_frame | 1800 | 34 | 51 | 250 |
| gantt.drag_frame | 1000 | 34 | 51 | 250 |
| idleFrameMs | 16 | 17.5 |
| maxInvalidSeries | 2 |

## Belege

Leer bis Aufgabe 38. Maschinenlesbare Quelle der Schwelle: `web/perf/gantt-thresholds.json`.

## Folgen

Hält SVAR React Gantt die Schwelle nicht, gilt die Abbruchregel der Roadmap: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche (5 Arbeitstage ab dem Tag des roten Abnahmetests). Die Schwelle wird dabei nicht geändert.

## Offene Punkte zur Annahme

Diese Punkte stammen aus der Fremdprüfung (Gemini, DeepSeek, Runde 4 mit agy). Sie sind nicht entschieden. Der Auftraggeber entscheidet sie vor der Annahme; danach wird dieser Abschnitt gestrichen, und was übernommen ist, steht in den Abschnitten oben. Ändert eine Entscheidung eine Zahl oder die Form der Schwellendatei, ändern sich ADR, `web/perf/gantt-thresholds.json` und die genannten Stellen im Plan gleich.

1. **`maxMs` beim Scrollen und Ziehen: 250 oder 100 ms?** Beide Prüfer halten 250 ms für zu lax (RAIL: Antwort auf Eingabe in 100 ms). Ein Hänger von einer Viertelsekunde ist beim Ziehen deutlich sichtbar. **Empfehlung:** 100 ms für `gantt.scroll_frame` und `gantt.drag_frame`. Risiko: Ein einzelner Ausreißer der Speicherbereinigung lässt die Bibliothek durchfallen; das ist nach Messregel 4 gewollt, weil der Benutzer ihn sieht. Folge: nur Zahlen (ADR, Schwellendatei, Plan Aufgabe 35 „Liefert", Aufgabe 38 `six()` in `evaluate.test.ts`).
2. **`p50Ms` beim Scrollen und Ziehen?** Mit `p95Ms` 34 besteht ein Lauf, der durchgehend mit 30 Bildern je Sekunde (33.3 ms) läuft. Vorschlag von Gemini (DeepSeek nennt `p50Ms` nicht): `p50Ms` 18. **Empfehlung:** übernehmen, denn der typische Bildabstand soll 60 Hz sein, nicht 30 Hz. Folge: neues Feld `p50Ms` nur bei `gantt.scroll_frame` und `gantt.drag_frame` in der Schwellendatei (wie `p99Ms` bei `gantt.initial_render` ohne Wert), neue Spalte in der ADR-Tabelle (Zeilenform in Aufgabe 35, Schritt 3 und im zweiten Test von `ganttAcceptance.test.ts`), neue `ViolationMetric` `'p50'` und neue Fälle in `evaluate.test.ts` (Aufgabe 38).
3. **Weitere Operationen: Ablegen (`gantt.drag_drop`), Auf- und Zuklappen (`gantt.toggle_collapse`), Zoom (`gantt.zoom`)?** Vorschläge: `drag_drop` `p95Ms` 200, `maxMs` 500; `toggle_collapse` 200 und 500; `zoom` `p95Ms` 400. **Empfehlung:** `toggle_collapse` und `zoom` nicht in Stufe 0; das Abnahmekriterium der Roadmap nennt nur Anzeigen, Scrollen und Ziehen, und die Globalen Vorgaben („Umfang") verbieten Zusätzliches. Als Prüfpunkt für Stufe 2 vormerken. `drag_drop` gehört zum Ziehen und ist sinnvoll; wird es übernommen, braucht es je Lauf mindestens 20 Ablagen (Nearest Rank wie oben), also 20 statt 5 gezogene Balken in Aufgabe 38, Ablauf Punkt 6 (dann je Balken 60 statt 240 Bewegungen, damit `drag_frame` bei 1200 Bildern bleibt), dazu eine Messung von Loslassen bis zum Aufruf von `onTaskMove` plus zwei Bilder und eine neue Zeile in Schwellendatei, ADR und `evaluate.test.ts`. Ohne Übernahme bleibt das Ablegen über `errors` nur funktional geprüft.
4. **Endpunkt der ersten Darstellung.** `initial_render` endet am zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. Das misst „etwas ist sichtbar", nicht „bedienbar" (DeepSeek); der Kopf des Plans (Abschnitt „Messdateien") nennt die Operation dagegen „Zeit bis zur ersten vollständigen Darstellung". **Empfehlung:** Endpunkt behalten, weil er eindeutig messbar ist und Scrollen und Ziehen die Bedienbarkeit danach eigens prüfen; die Beschreibung im Kopf des Plans auf „Zeit bis zur ersten Darstellung (erster Balken und erste Tabellenzeile, zweites Bild danach)" angleichen. Eine eigene Operation `initial_interactive` nicht einführen.
5. **Folge nach `maxInvalidSeries`.** Das ADR sagt nicht, was nach der zweiten ungültigen Messreihe gilt. Aufgabe 38, Schritt 12 sagt bereits „Stopp und Vorlage beim Auftraggeber"; ob die Abbruchregel der Roadmap greift, sagt keine Stelle. **Empfehlung:** unter „Folgen" ergänzen: „Nach `maxInvalidSeries` ungültigen Messreihen je Bibliothek ist die Messung vertagt: Stopp und Vorlage beim Auftraggeber. Die Abbruchregel greift dann nicht, denn ein ungültiger Messaufbau ist kein Befund gegen die Bibliothek."
6. **„Kalt" gilt praktisch nur für die erste Darstellung.** Scrollen und Ziehen laufen auf der zuletzt geladenen Seite, also in einem Browser, der die Seite schon gezeichnet hat (beide Prüfer). **Empfehlung:** so lassen und unter „Messaufbau" ausdrücklich sagen: „Im kalten Lauf ist nur die erste Darstellung kalt; Scrollen und Ziehen messen eine frisch geladene Seite." Eine eigene kalte Messung von Scrollen und Ziehen bringt für die Bedienung wenig, weil ein Benutzer erst nach dem Laden scrollt.
7. **Getrennte Schwellen kalt und warm für die erste Darstellung?** Vorschlag von Gemini: kalt 2000/2500 ms, warm 1000/1500 ms. **Empfehlung:** eine Schwelle für beide Zustände behalten. Nach Messregel 4 zählt, was der Benutzer erträgt, und das hängt nicht am Cache.
8. **`idleFrameMs` bis 18.5 ms statt 17.5 ms?** Vorschlag von DeepSeek für einen geteilten Rechner. **Empfehlung:** 17.5 ms behalten. `testbox` wird während der Messung allein genutzt (Plan, „Ausführung in Wellen"), und für Ausreißer gibt es `maxInvalidSeries`.
9. **Zahl der Abhängigkeiten in der Messdatei.** Die Messdatei weist die 7 500 Abhängigkeiten nicht aus (Gemini). Aufgabe 37 prüft schon, dass alle Links gezeichnet sind. **Empfehlung:** keine Änderung nötig; wer es sichtbar haben will, ergänzt in Aufgabe 38 `environment.links` mit der Zahl aus `makeSampleProject`.

10. **`minSamples` 20 oder 90. Perzentil für die erste Darstellung?** Eingearbeitet ist `minSamples` 20 (Vorschlag beider Prüfer). Die Alternative aus Plan Aufgabe 35 und von Gemini ist, bei 10 Ladevorgängen das 90. statt des 95. Perzentils zu prüfen (Rang 9 von 10). **Empfehlung:** 20 behalten. Alle Operationen bleiben beim 95. Perzentil, und der Preis sind 10 Ladevorgänge mehr je Lauf. Die zusätzliche Dauer ist nicht gemessen; der Probelauf in Aufgabe 38, Schritt 8 zeigt, ob `timeout` 900 000 ms je Test reicht.

Nach den Entscheidungen (Plan Aufgabe 35, Schritte 5 und 6): Der Auftraggeber oder die in E1 benannte Person arbeitet die Entscheidungen in ADR und Schwellendatei gleich ein, streicht diesen Abschnitt, trägt den Namen bei „Geprüft von" ein, setzt `Status: angenommen` und das Tagesdatum bei `Datum` und als `decidedAt` in `web/perf/gantt-thresholds.json`. Danach ist `pnpm --dir web exec vitest run perf/node/thresholdsFrozen.test.ts perf/node/thresholdsSampling.test.ts` grün (4 und 2 Tests), ebenso `pnpm --dir web test` und damit `./ci.sh fast`. Ab diesem Commit ist jedes Byte der Schwellendatei eingefroren: Jede spätere Änderung, auch an Leerzeichen, macht jede GANTT-Messdatei ungültig (Hash `thresholdsSha256`).
