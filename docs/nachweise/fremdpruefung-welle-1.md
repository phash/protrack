# Fremdprüfung Welle 1 (Gemini, DeepSeek)

Stand: 2026-12-06. **Diese Prüfung ersetzt keine menschliche Prüfung nach Plan**, also weder Aufgabe 27 Schritt 16 (mindestens eine Stunde eigene Umgehungsversuche am Ausdrucksprüfer) noch die Annahme von ADR 0001 und ADR 0005 durch den Auftraggeber. Sie liefert Kandidaten für diese Prüfung.

## Ablauf und Ausfälle

- **Runde 1:** beide Modelle ohne Ergebnis.
  - agy/Gemini: Im Headless-Modus durfte es keine Befehle ausführen (`a tool required the "command" permission that headless mode cannot prompt for`).
  - Mammouth/DeepSeek v4 pro: Das Ausgabenlimit war erreicht (`ExceededBudget: you reached your 3-hour spend limit across all of your API keys: $1.03 spent of $1.00`).
- **Runde 2:** agy mit allen relevanten Dateien im Prompt (ohne Werkzeuge), Modell Gemini 4 Hydrogen. Den Ausdrucksprüfer haben zwei Läufe geprüft, Stufe medium und xhigh. DeepSeek ist nicht gelaufen, weil das Mammouth-Limit erst ab etwa 19:41 Uhr wieder Budget freigibt.
- **Runde 3 (ab 19:44 Uhr):** Mammouth, Modell `deepseek-v4-pro`, mit Lesezugriff auf das Repository (Stand `e175b73`). Ausdrucksprüfer und ADR 0005 mit Ergebnis. Die Läufe zu ADR 0001 und zu den Kleinfragen brachen mit Exit 1 ohne Ergebnis ab. Eine Wiederholung um 19:51 Uhr zeigte die Ursache: `ExceededBudget: User=643240 over budget. Spend=3.000322662399999, Budget=3.0`. Das Gesamtbudget des Mammouth-Testkontos ist damit verbraucht.
- Kosten: agy 0 $; Mammouth Runde 1 und 2: 0 $, Runde 3: 0,27 $ (Ausdrucksprüfer 0,08 $, ADR 0005 0,12 $, ADR 0001 abgebrochen 0,07 $, Kleinfragen 0 $).
- Jeden Befund hat Claude am Plan und am Code nachgeprüft.

## Ausdrucksprüfer (Aufgabe 27)

Beide Läufe melden **keine Befunde**. Geprüft wurden:

- Zeichensatz: nur druckbares ASCII, höchstens 500 Zeichen.
- `${` und `#{` überall verboten, auch in Textliteralen.
- Kein Escape in Textliteralen; `[`, `]` und `\` sind abgelehnt.
- Grammatik: genau ein Vergleich oder `hasRole`.
- `rejectMemberAccess` nach jedem Operanden.
- Rekursionstiefe von `daysBetween`: höchstens etwa 33 Ebenen, kein Stack-Overflow.
- Zahlen mit höchstens 18 Ziffern, kein `Long`-Überlauf.
- Typgleichheit in `isEqual` und `order`.
- `ProTrackExpressionManager`: kein JUEL, `getElContext` wirft, leere Beans.

Bewertung: Das stützt die vorhandenen 41 Angriffsfälle. Ein Freispruch ist es nicht, denn die menschliche Prüfung steht aus. Kein Code geändert.

### Runde 3: DeepSeek

DeepSeek fand keine Umgehung der Positivliste und keinen Weg, auf dem die Engine einen Ausdruck selbst auswertet. Es meldet drei Befunde der Stufe low.

| Befund (DeepSeek) | Schwere | Urteil |
|---|---|---|
| Der Rollenname in `hasRole('…')` ist ein beliebiger Text bis zur Längengrenze; andere Schlüssel sind auf `[a-z][a-z0-9_]{0,39}` beschränkt | low | stimmt, entspricht aber der Grammatik im Plan (`roleCheck := "hasRole(" 'text' ")"`). Eine Beschränkung wäre eine Härtung; Frage für die Prüfstunde |
| `field.x == null` wirft, wenn das Feld einen nicht erlaubten Typ hat (zum Beispiel `Double`, Liste) | low | so gewollt: `DefaultExpressionEvaluatorTest` verlangt die Ausnahme. Kein Fehler |
| `ProTrackExpressionManager` nimmt jeden Text ohne `$`, `#`, `{` und `}` als festen Wert an, auch wenn er wie eine Bedingung aussieht | low | so gewollt (feste Werte wie Timer-Dauern). Es wird nichts ausgewertet; die BPMN erzeugt ProTrack selbst. Kein Fehler |

## ADR 0001

Gemini hält die Pflichtinhalte für vollständig und die Belege für die Kernkombination für tragfähig.

| Befund (Gemini) | Schwere | Urteil | Maßnahme |
|---|---|---|---|
| `FlywayStartIT bleibt grün` ist nur mit einem gefilterten Lauf belegt | medium | stimmt für den Beleg im ADR | Voller Lauf `./gradlew :app:integrationTest` auf `d6c76fe`, 2026-12-06 auf testbox: BUILD SUCCESSFUL, mit `FlywayStartIT`, `FlowableSmokeIT`, `RestartOnExistingDatabaseIT`, `EngineEvaluatesNothingTest`. Kann als Beleg ins ADR. |
| „`act_hi_*` bleiben leer“ ist nur für `act_hi_procinst` und `act_hi_taskinst` getestet | low | stimmt | Aussage abschwächen oder den Test erweitern (Entscheidung Auftraggeber) |
| Tabelle nennt `dependencyInsight` auch für Kotest (nur Test-Classpath); „Temurin“ ist nicht durch den Test belegt | low | stimmt | Formulierung präzisieren |
| Begründung für Kotlin 2.4.21 („2.5.0 nicht belegt“) widerspricht der grünen Gegenprobe Lauf 1 | low | stimmt | Begründung auf „BOM-Treue“ umstellen oder 2.5.0 übernehmen |
| Mündliche Zusage zu E6/E7 als Beleg | low | stimmt | Schriftlich in `docs/vorlagen/entscheidungen-vor-beginn.md` eintragen |

## ADR 0005 (GANTT-Schwellen)

| Befund (Gemini) | Schwere | Urteil |
|---|---|---|
| `gantt.initial_render`: Bei `minSamples` 10 je Lauf ist das 95. Perzentil nach Nearest Rank gleich dem Maximum (`ceil(0.95·10) = 10`). `maxMs` 3000 kann deshalb nie allein greifen. | hoch | **bestätigt** (Plan, Aufgabe 38: `percentile` nach Nearest Rank, je Lauf 10 Ladevorgänge) |
| „Kalt“ gilt praktisch nur für die erste Darstellung; Scrollen und Ziehen laufen im schon geladenen Browser | hoch | **bestätigt** (Messablauf Aufgabe 38) |
| Die 7 500 Abhängigkeiten werden nicht geprüft | hoch | **größtenteils widerlegt**: Aufgabe 37 prüft, dass alle Links gezeichnet sind. Richtig ist nur, dass die Messdatei die Zahl der Links nicht ausweist. |
| `maxMs` 250 beim Scrollen und Ziehen zu lax (RAIL 100 ms) | hoch | fachliche Frage für den Auftraggeber |
| Kein `p50Ms`, Operationen Ablegen (INP ≤ 200 ms), Auf- und Zuklappen und Zoom fehlen | mittel | fachliche Frage für den Auftraggeber |
| Im ADR fehlen die Nearest-Rank-Definition, die Hardware-Eckdaten von testbox und die Definition von `errors` | mittel | stimmt |

Vorschläge von Gemini:

- `initial_render`: `minSamples` 20 (oder 90. statt 95. Perzentil); kalt 2000/2500 ms, warm 1000/1500 ms.
- `scroll_frame` und `drag_frame`: `p50Ms` 18, `maxMs` 100.
- Neu: `drag_drop` mit `maxMs` 200, `toggle_collapse` mit 200, `zoom` mit 400.

### Runde 3: DeepSeek

DeepSeek bestätigt die Befunde von Gemini, ohne die Arbeit von Gemini zu kennen:

- `minSamples` 10 macht das 95. Perzentil zum Maximum. Vorschlag: 20, `p95Ms` 2000 und `maxMs` 3000 bleiben.
- `maxMs` 250 beim Scrollen und Ziehen ist zu lax. Vorschlag: 100 ms.
- Ablegen fehlt (`drag_drop`, Vorschlag `p95Ms` 200, `maxMs` 500, `minSamples` ≥ 100), ebenso Auf- und Zuklappen (`toggle_collapse`, `p95Ms` 200, `maxMs` 500) und optional Zoom (`p95Ms` 400).
- „Kalt“ gilt praktisch nur für die erste Darstellung.

Neu gegenüber Gemini:

| Befund (DeepSeek) | Schwere | Urteil |
|---|---|---|
| `initial_render` endet am zweiten Bild nach dem ersten Balken und der ersten Tabellenzeile. Das misst „etwas ist sichtbar“, nicht „bedienbar“. Vorschlag: Endpunkt schärfen oder zusätzliche Operation `initial_interactive` | mittel | stimmt in der Sache (ADR 0005, Zahlen; Aufgabe 38, Init-Skript). Fachliche Frage für den Auftraggeber |
| Was nach dem zweiten ungültigen Wiederholen (`maxInvalidSeries` 2) gilt, steht nicht im ADR. Vorschlag: dann Messung vertagt und Vorlage beim Auftraggeber, Abbruchregel greift nicht | niedrig | stimmt: Weder ADR 0005 noch Aufgabe 38 nennen die Folge |
| `idleFrameMs` 16.0 bis 17.5 ist auf einem geteilten Rechner eng. Vorschlag: höchstens 18.5 ms | niedrig | fachliche Frage; testbox wird während der Messung allein genutzt (Plan, „Ausführung in Wellen“) |
| Begründungen fehlen im ADR: warum 2000 ms für die erste Darstellung, und dass 34/51 ms bewusst streng sind | mittel | stimmt: Der Kontext begründet die Zahlen nicht |

### Runde 4: agy nach der Berichtigung (2026-12-07, Spur e5)

ADR 0005 ist auf `spur/e5` berichtigt (Commit `b3a0e14`): `minSamples` von `gantt.initial_render` 20 statt 10, je Lauf 20 Ladevorgänge, Prüftest `web/perf/node/thresholdsSampling.test.ts`, Begriffe Nearest Rank und `errors`, Eckdaten von `testbox`, Begründung der Zahlen; die übrigen Befunde stehen im ADR unter „Offene Punkte zur Annahme". Danach hat agy (`agy --mode plan`, ohne Werkzeuge, ADR, Schwellendatei, beide Tests, diese Datei und Plan Aufgaben 35 und 38 im Prompt) das ADR gegengeprüft. Ein erster Aufruf brach ohne Ausgabe ab, weil agy einen Befehl ausführen wollte (`a tool required the "command" permission that headless mode cannot prompt for`); der zweite Aufruf mit dem Hinweis „keine Werkzeuge" lieferte vier Befunde. Kosten: 0 $.

| Befund (agy) | Schwere | Urteil | Maßnahme |
|---|---|---|---|
| `scroll_frame`: Eine Stichprobe ist ein Bildabstand. n Bilder ergeben n − 1 Abstände; „mindestens 1 500 Bilder senkrecht und 300 waagerecht" in Aufgabe 38 liefern dann nur 1 799 oder 1 798 Stichproben, also weniger als `minSamples` 1800 | mittel | **bestätigt** (Aufgabe 38, Ablauf Punkt 5; ADR, Begründung) | Aufgabe 38, Ablauf Punkt 5 zählt jetzt Bildabstände (1 500 senkrecht, 300 waagerecht); ADR-Begründung entsprechend. `drag_frame` ist nicht betroffen (5 × 239 = 1 195 Abstände, mehr als 1000) |
| Begründung von `maxMs` 3000 nennt den Start des Browser-Prozesses als Ausreißer; `initial_render` misst ab `performance.timeOrigin`, also erst ab der Navigation | niedrig | bestätigt | Begründung berichtigt: leerer Cache und erstes Übersetzen des JavaScript |
| Offener Punkt 2 nennt `p50Ms` als Vorschlag „der Prüfer"; nur Gemini hat ihn gemacht. Die Folge spricht von `p50Ms` „je Operation", gemeint sind nur Scrollen und Ziehen | niedrig | bestätigt | Wortlaut berichtigt |
| Die Alternative „90. Perzentil statt `minSamples` 20" aus Aufgabe 35 fehlt unter den offenen Punkten | niedrig | bestätigt | als offener Punkt 10 mit Empfehlung (20 behalten) ergänzt |

Nachprüfung eines Urteils aus Runde 3: Zur Folge nach `maxInvalidSeries` heißt es oben „Weder ADR 0005 noch Aufgabe 38 nennen die Folge". Das stimmt nur für das ADR. Aufgabe 38, Schritt 12 sagt „Nach `maxInvalidSeries` ungültigen Messreihen je Bibliothek: Stopp und Vorlage beim Auftraggeber"; offen ist, ob danach die Abbruchregel greift (ADR, offener Punkt 5).

## Kleinfragen

1. **Kotlin-Flag `-Xannotation-default-target=param-property`:** Ab Kotlin 2.4 ist das ohnehin Standard. Empfehlung: entfernen. Das ist eine Planänderung, der Auftraggeber entscheidet.
2. **`pnpm peers check` in `web/scripts/check-peers.sh`:** sinnvoll. Das zusätzliche `grep -qi peer` kann falsch-positiv werden. Empfehlung: einschränken oder streichen.
3. **TypeScript 6 prüft schon ohne Einstellung strikt:** Die Annahme in Aufgabe 32, Schritt 9 ist falsch. `"strict": true` bleibt trotzdem ausdrücklich stehen.
4. **Lizenzen:** Logback (LGPL-2.1 gewählt), EDL-1.0 und EPL-2.0 mit Classpath-Ausnahme sind mit AGPL-3.0 verträglich. Die Plan-Regel „nur Apache-2.0, MIT oder BSD“ ist zu eng, weil sie schon am Classpath von Spring Boot scheitert. Vorschlag: Die Regel gilt nur für **direkte** Laufzeitabhängigkeiten. Transitive Abhängigkeiten sind zulässig, wenn sie mit AGPL-3.0 verträglich und in `THIRD-PARTY-NOTICES.md` dokumentiert sind.
5. **Patches `@svar-ui/react-gantt` 2.8.5 und `i18next` 27.2.11:** Empfehlung: übernehmen, nach Changelog-Prüfung. Das ist eine Versionsänderung, der Auftraggeber entscheidet.

## Offene Entscheidungen für den Auftraggeber

- [ ] Ausdrucksprüfer: eigene Prüfstunde, Vermerk in `docs/nachweise/sicherheitspruefungen.md`
- [ ] ADR 0001: annehmen. Dabei klären: Kotlin 2.5.0 und JDBC 42.7.15 übernehmen (Gegenprobe grün) oder bei der BOM bleiben? Low-Befunde einarbeiten lassen?
- [ ] ADR 0005: `minSamples` für `initial_render` ist auf 20 berichtigt und die Begründung der Zahlen ergänzt (Spur e5, `spur/e5`, noch nicht in `main`; mit der Annahme zu bestätigen oder durch das 90. Perzentil zu ersetzen). Offen: über `maxMs`, `p50Ms`, neue Operationen, den Endpunkt der ersten Darstellung, die Folge nach `maxInvalidSeries` und die weiteren Punkte im ADR-Abschnitt „Offene Punkte zur Annahme" entscheiden; danach annehmen
- [ ] E1, E2 (b), E6, E7, E9 schriftlich eintragen; E8 (Lizenzprüfung bpmn-js) besetzen
- [ ] Kleinfragen 1, 2, 4, 5: Plan oder Regel ändern?
- [ ] Prüfstunde Ausdrucksprüfer: Rollenname in `hasRole` auf das Schlüsselmuster beschränken (Härtung, DeepSeek)?
- [ ] Optional: Mammouth-Budget erhöhen, wenn die DeepSeek-Läufe zu ADR 0001 und zu den Kleinfragen nachgeholt werden sollen (Gesamtbudget 3 $ verbraucht)
