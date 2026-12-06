# Fremdprüfung Welle 1 (Gemini und DeepSeek)

Stand: 2026-12-06, Repo-Stand `d6c76fe` (main)

> **Hinweis:** Eine Prüfung durch Fremdmodelle ersetzt nicht die menschliche Prüfung nach Plan
> (Aufgabe 27 Schritt 16, Annahme der ADRs durch Manuel). Sie ist nur eine zusätzliche Zweitmeinung.

## Ergebnis in Kürze

In dieser Runde hat **keines der beiden Fremdmodelle eine inhaltliche Prüfung geliefert**. Es gibt
deshalb keine bestätigten und keine widerlegten Befunde. Es wurde nichts geändert, kein Test geschrieben
und kein Code committet. Alle vier Prüfpunkte sind weiterhin **nicht extern geprüft**.

| Prüfpunkt | Gemini (agy) | DeepSeek (Mammouth, `mm-zweit`) |
|---|---|---|
| Ausdrucksprüfer (Aufgabe 27, Schritt 16) | ausgefallen (Rechte im Headless-Modus) | ausgefallen (exit 1, keine Ausgabe) |
| ADR 0001 Versionskombination | ausgefallen (Rechte im Headless-Modus) | ausgefallen (exit 1, keine Ausgabe) |
| ADR 0005 GANTT-Schwellen | ausgefallen (Rechte im Headless-Modus) | ausgefallen (exit 1, keine Ausgabe) |
| Kleinfragen aus Welle 1 | ausgefallen (Rechte im Headless-Modus) | abgebrochen während der Recherche (exit 1) |

## Ausfallursachen

### Gemini über agy

Alle vier Läufe lieferten nur diese Meldung (Rückgabewert trotzdem 0):

```
jetski: no output produced — a tool required the "command" permission that headless mode cannot prompt for, so it was auto-denied.
```

agy wollte einen Shell-Befehl ausführen (vermutlich zum Lesen von Repo-Dateien). Im nicht-interaktiven
Modus wurde das automatisch abgelehnt. Am Kontingent lag es nicht (kein `RESOURCE_EXHAUSTED`).

### DeepSeek über Mammouth (`mammouth-ai/deepseek-v4-pro`)

- Ausdrucksprüfer, ADR 0001, ADR 0005: leere Ausgabe, exit 1, auf stderr nur `[mm-zweit] cost: $0`
  und `[tb-run] fertig: slot … frei (exit 1)`. Das Modell ist verfügbar (`tb-mammouth --models` listet es).
  Kosten von $0 deuten darauf hin, dass schon die Anfrage oder die Aufrufkette davor scheiterte
  (`mm-zweit`, `tb-mammouth`, Repo-Synchronisation). Die Ursache ist nicht geklärt.
- Kleinfragen: Die Ausgabe enthält nur angekündigte Rechercheschritte (z. B. „Let me read Aufgabe 32…“),
  dann Abbruch mit exit 1. Zu den Fragen (1) bis (5) steht keine Aussage darin.

## Je Prüfpunkt

### Ausdrucksprüfer (Aufgabe 27, Schritt 16)

- Bestätigte Befunde: keine
- Widerlegte Befunde: keine
- Stand: nicht extern geprüft. Ein eigener Red-Team-Durchgang wurde bewusst nicht gemacht (Auftrag war,
  fremde Befunde zu prüfen, nicht eigene zu erfinden).

### ADR 0001 Versionskombination

- Bestätigte Befunde: keine
- Widerlegte Befunde: keine
- Stand: Zur Annahme von ADR 0001 liegt von den Fremdmodellen weder Beleg noch Gegenbeleg vor.
  `docs/adr/0001-versionskombination.md` ist unverändert.

### ADR 0005 GANTT-Schwellen

- Bestätigte Befunde: keine
- Widerlegte Befunde: keine
- Stand: Ob die `gantt.*`-Schwellen fachlich passen (erste Darstellung, Scrollen und Ziehen bei
  5000 Arbeitspaketen, gemessen an RAIL und INP), hat kein Fremdmodell geprüft. ADR 0005 und
  `web/perf/gantt-thresholds.json` sind unverändert.

### Kleinfragen aus Welle 1

- Bestätigte Befunde: keine
- Widerlegte Befunde: keine
- Offen bleiben alle fünf Fragen:
  1. Kotlin-Flag `-Xannotation-default-target=param-property`
  2. `pnpm peers check` in `web/scripts/check-peers.sh`
  3. TypeScript 6.0 ohne `strict`
  4. Lizenzregel gegenüber EPL/LGPL/EDL/CPE unter AGPL-3.0
  5. Patch-Updates für `@svar-ui/react-gantt` 2.8.5 und `i18next` 27.2.11

## Kosten

| Modell | Kosten |
|---|---|
| Gemini über agy | keine Angabe (keine Ausgabe) |
| DeepSeek über Mammouth, Ausdrucksprüfer / ADR 0001 / ADR 0005 | je $0 |
| DeepSeek über Mammouth, Kleinfragen | $0.0689 |
| **Summe** | **$0.0689** |

## Offene Entscheidungen für Manuel

- [ ] **agy-Rechte:** Soll agy für reine Lese-Zweitmeinungen Shell-Befehle ausführen dürfen? Möglich sind
  eine `permissions.allow`-Regel nur für lesende Befehle in den agy-Einstellungen oder ein Lauf ohne
  Rechteabfrage (`--dangerously-skip-permissions`). Ohne deine Freigabe wurde keins von beidem gemacht.
  Alternative ohne Rechteänderung: die zu prüfenden Dateien direkt in den Prompt einfügen.
- [ ] **DeepSeek-Ausfall klären:** `mm-zweit` einmal ohne `-q` laufen lassen und den tb-run-Log auf
  testbox ansehen. Danach entscheiden: DeepSeek erneut versuchen oder auf ein anderes Modell wechseln
  (Standard `mammouth-ai/gpt-6.1-sol`, oder `mammouth-ai/deepseek-v4.1-flash`).
- [ ] **Kleinfragen neu stellen:** mit dem Hinweis „ohne weitere Tool-Recherche direkt antworten“, damit
  der Lauf nicht in der Recherche abbricht.
- [ ] **Wiederholung von Welle 1:** Sollen alle vier Prüfpunkte nach Behebung der Werkzeugfehler mit
  Fremdmodellen wiederholt werden, bevor du ADR 0001 und ADR 0005 annimmst?
- [ ] **Menschliche Prüfung:** Ausdrucksprüfer (Aufgabe 27 Schritt 16), ADR 0001 und ADR 0005 nach Plan
  selbst prüfen und annehmen bzw. ablehnen. Diese Prüfung ist unabhängig von den Fremdmodellen fällig.
- [ ] **Kleinfragen (1) bis (5)** entscheiden oder an eine spätere Welle verweisen.
