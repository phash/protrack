# ADR 0003: Workflow-Laufzeit nach der Regel aus 5.5

- Status: angenommen
- Datum: 2026-12-10
- Aufgabe: S0-6b
- Geprüft von: MR (Auftraggeber), angenommen am 2026-12-10 im Chat, eingetragen durch Claude in seinem Auftrag

## Kontext

Regel aus Konzept 5.5, wörtlich: „**Regel, vorab festgelegt:** Variante A gilt, wenn (1) Transitionen im 95. Perzentil das Budget halten, (2) die Engine-Tabellen das in Stufe 0 gesetzte Größenbudget einhalten und eine Installation der Stufe S ohne zusätzliche Wartungsschritte läuft, und (3) der Migrationsauftrag für einfache Workflows in A nicht mehr Fehlerfälle kennt als in B. Ist eine Bedingung verletzt, gilt Variante B. Die Schwellenwerte zu (1) und (2) werden vor der Messung festgeschrieben, nicht danach."

Schwellen, Budgets und Zählregel stehen in ADR 0002 (angenommen am 2026-12-08, `decidedAt` 2026-12-08). Die ausführbare Form der Regel ist `RuntimeRule` (`perf/src/main/kotlin/org/protrack/perf/eval/RuntimeRule.kt`); jede Messdatei der Vergleichsmessung trägt den Hash von `perf/budgets.json` und den Hash über `RuntimeRule.kt` und `perf/migration-error-cases.json` (`BudgetsFrozenTest`). Weder Budget noch Regel sind nach der Messung geändert.

Antwort des Auftraggebers zu E2: (b) – Zählung nach Ergebnisarten, die der Betreiber unterscheidet (2026-12-06, nach Berichtigung des Sachverhalts am 2026-12-07 erneut bestätigt; `docs/vorlagen/g1-bedingung-3.md`, ADR 0002). Danach hat jede Variante drei Ergebnisarten, A = 3, B = 3, Bedingung (3) ist erfüllt. Die Messung hat G1 damit entschieden, nicht nur belegt: Ausschlaggebend sind die gemessenen Bedingungen (1) und (2).

Erzeugungsdauer je Variante (Datensatz `arch-1m`, 1 100 000 Arbeitspakete, davon 1 000 000 offen, Seed 1; aus den Protokollen `perf/results/2026-12-08/logs/runtime-a-generate.txt` und `runtime-b-generate.txt`): Variante A 977 s (1 125 Arbeitspakete/s), Variante B 197 s (5 579 Arbeitspakete/s). A legt beim Erzeugen je offenem Ticket eine Engine-Instanz an. Die Erzeugungsdauer ist kein Kriterium für G1.

Weitere Entscheidungen des Auftraggebers, die dieser Auswertung zugrunde liegen:

- `engine.tables.rows` steht bewusst auf 3 500 000 (E4, 2026-12-08, ADR 0002, „Folgen"), in Kenntnis, dass G1 damit voraussichtlich auf Variante B fällt, wenn A die Zahl reißt.
- Die Basismessung vom 2026-12-07 (`perf/results/2026-12-07`, Commit `b1b9c3e`) gilt als Basis, mit dem Befund „schwere Lesevorgänge mit Rechteprüfung sind CPU-gebunden": Die Rechtebedingung wird je Zeile über rund 21 000 Tickets des heißen Projekts geprüft (Roadmap, Abschnitt 9). Der Fehlversuch `perf/results/2026-12-06` zählt für keine Auswertung.
- **Fremdlast während der Vergleichsmessung, Entscheidung „Gilt mit Vermerk":** Die Vergleichsmessung vom 2026-12-08 (06:48 bis 09:30 UTC) lief nicht allein auf `testbox`. In weiteren Slots von `tb-run` liefen Aufträge anderer Projekte (Benchmarks `lumen-n6:t21bench8` bis `t21bench11`, CI-Läufe `praxiszeit:ci`, ein `claude -p`-Auftrag `praxiszeit`). Der Auftraggeber nannte einen CPU-Druck zeitweise bis 35 %; protokolliert ist mehr: Die Auszüge von `tb-status` am Anfang der Messblöcke in `perf/results/2026-12-08/logs/runtime-*-measure-*.txt` zeigen 2,99 % bis 84,60 % (84,60 % vor `runtime-b` auf M, 56,64 % vor dem zweiten Block `runtime-b` auf S, 33,51 % vor `runtime-a` auf M). Der Auftraggeber hat entschieden: Die Messung gilt; die Fremdlast wird als Befund vermerkt; die Latenzen für G3 sind mit Vorsicht zu lesen. Beispiel: `workflow.transition` von `runtime-b` auf S hat im warmen Lauf 1 ein p95 von 203 ms, in den Läufen 2 und 3 von 86 und 88 ms. Die Größen der Engine-Tabellen in Bedingung (2) hängen nicht von der Fremdlast ab.

## Entscheidung

Entscheidung: Variante B

Die Auswertung (`./gradlew :perf:evaluate` am 2026-12-09) liefert sie nach der Regel aus 5.5; ein Mensch überstimmt die Regel nicht. Bedingung (1) und Bedingung (2) sind verletzt, Bedingung (3) ist erfüllt. S1-3 führt den Zustand in `work_item_workflow`; Instanzen entstehen nur für Workflows mit Timern oder asynchronen Aktionen.

## Belege

Abschnitt G1 des Nachweisberichts `docs/nachweise/stufe-0-nachweisbericht.md`, unverändert:

Ergebnis G1: Variante B

Bedingung (1): verletzt

Auswertung: `S workflow.transition p95 682.665542 ms, budget 100.0 ms; M workflow.transition p95 1699.987105 ms, budget 100.0 ms`

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | workflow.transition | p95 | 100.0 | 682.665542 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| M | workflow.transition | p95 | 100.0 | 1699.987105 | verletzt | runtime-a-M-warm-1.json, runtime-a-M-warm-2.json, runtime-a-M-warm-3.json |

Bedingung (2): verletzt

Auswertung: `engine.tables.bytes warm run 3 / warm run 1 on S = 1.0202 (at most 1.1); engine.tables.rows 6080166.0 (budget 3500000.0) VIOLATED; engine.tables.bytes 3.980771328E9 (budget 2.147483648E9) VIOLATED; engine.tables.dead_tuple_ratio 0.046735158238798 (budget 0.2) HELD`

| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |
|---|---|---|---|---|---|---|
| S | engine.tables.rows | gauge | 3500000.0 | 6080166.0 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| S | engine.tables.bytes | gauge | 2.147483648E9 | 3.980771328E9 | verletzt | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |
| S | engine.tables.dead_tuple_ratio | gauge | 0.2 | 0.046735158238798 | gehalten | runtime-a-S-warm-1.json, runtime-a-S-warm-2.json, runtime-a-S-warm-3.json |

Bedingung (3): gehalten, A = 3, B = 3

Inhalt von `perf/migration-error-cases.json` (Zuordnung nach Antwort (b) zu E2, Prüfervergleich durch den Auftraggeber am 2026-12-09: stimmt überein, `docs/nachweise/migration-fehlerfaelle.md`):

```json
{
  "counting": "outcomes",
  "a": ["BLOCKED_STATUS_MISSING", "BLOCKED_END_STATUS", "FAILED"],
  "b": ["BLOCKED_STATUS_MISSING", "BLOCKED_END_STATUS", "FAILED"],
  "notCounted": []
}
```

- Variante A: `BLOCKED_STATUS_MISSING` (F1, F2), `BLOCKED_END_STATUS` (F6), `FAILED` (F3, F4, F5).
- Variante B: `BLOCKED_STATUS_MISSING` (F1, F2), `BLOCKED_END_STATUS` (F6), `FAILED` (F3, F4).

Die 24 Messdateien der Vergleichsmessung (Commit `60dd30a`, gemessen an `0cb4351`, alle auf `testbox`; `budgetsSha256` `fd5555048ea329038d49ef7c1846ecdeb992482d708e5fc593297506c9bfc81e`, `ruleSha256` `b649d121fbbc4696574db6f5182b7fa34658dfeb304369bdcd03ce2e1ce4908c`):

- `perf/results/2026-12-08/runtime-a-M-cold-1.json`
- `perf/results/2026-12-08/runtime-a-M-cold-2.json`
- `perf/results/2026-12-08/runtime-a-M-cold-3.json`
- `perf/results/2026-12-08/runtime-a-M-warm-1.json`
- `perf/results/2026-12-08/runtime-a-M-warm-2.json`
- `perf/results/2026-12-08/runtime-a-M-warm-3.json`
- `perf/results/2026-12-08/runtime-a-S-cold-1.json`
- `perf/results/2026-12-08/runtime-a-S-cold-2.json`
- `perf/results/2026-12-08/runtime-a-S-cold-3.json`
- `perf/results/2026-12-08/runtime-a-S-warm-1.json`
- `perf/results/2026-12-08/runtime-a-S-warm-2.json`
- `perf/results/2026-12-08/runtime-a-S-warm-3.json`
- `perf/results/2026-12-08/runtime-b-M-cold-1.json`
- `perf/results/2026-12-08/runtime-b-M-cold-2.json`
- `perf/results/2026-12-08/runtime-b-M-cold-3.json`
- `perf/results/2026-12-08/runtime-b-M-warm-1.json`
- `perf/results/2026-12-08/runtime-b-M-warm-2.json`
- `perf/results/2026-12-08/runtime-b-M-warm-3.json`
- `perf/results/2026-12-08/runtime-b-S-cold-1.json`
- `perf/results/2026-12-08/runtime-b-S-cold-2.json`
- `perf/results/2026-12-08/runtime-b-S-cold-3.json`
- `perf/results/2026-12-08/runtime-b-S-warm-1.json`
- `perf/results/2026-12-08/runtime-b-S-warm-2.json`
- `perf/results/2026-12-08/runtime-b-S-warm-3.json`

Einschränkung zu `workflow.migrate_batch`: Je Messlauf migriert ein eigener Thread alle 7 Sekunden eine der 40 Migrationsgruppen (500 Tickets) auf die jeweils andere Version; die Dauer eines Aufrufs ist eine Stichprobe. Geplant sind damit rund 40 Stichproben je Lauf (300 Sekunden), und das 99. Perzentil ist dann der größte Wert. Dauert ein Aufruf länger als 7 Sekunden, entstehen weniger. Gezählt in den warmen Läufen 1 bis 3: auf S bei A 23, 19 und 13, bei B 5, 41 und 41; auf M bei A 2, 1 und 1, bei B je 5. Das 99. Perzentil ist in allen zwölf warmen Läufen gleich dem größten Wert, das 95. Perzentil nur in den Läufen mit höchstens 19 Stichproben (bei 23 und 41 Stichproben liegt es darunter). Der G3-Messwert auf S, p95 = p99 = 76 188 ms, stammt aus dem warmen Lauf 1 von B mit 5 Stichproben. `workflow.migrate_batch` gehört zu keiner der drei Bedingungen aus 5.5 und zählt nur für G3.

## Folgen

- Ausgang von G1 nach Roadmap, Abschnitt 5: Variante B. S1-3 führt den Zustand in der Tabelle, Instanzen entstehen nur bei Timern oder asynchronen Aktionen. S4-1 und S4-3 erhalten zusätzlich das Erzeugen von Instanzen für offene Tickets. Geschätzter Mehraufwand der Klasse M (rund 2 bis 5 PW), verteilt auf S1-3, S4-1 und S4-3.
- Ausgang von G3 laut Nachweisbericht: `Ergebnis G3: verletzt`. Die Arbeit an Stufe 1 beginnt nicht, bis der Auftraggeber zwischen Nacharbeit an Schema und Leseviews und geänderten Hardware-Richtwerten entschieden hat (Roadmap, Abschnitt 5). Kein Budget wird geändert. Entscheidung des Auftraggebers zu G3 (2026-12-10, im Chat, eingetragen durch Claude): Nacharbeit an den Lesewegen (Rechteprüfung je Projekt statt je Zeile, Leseviews, Indizes) in Stufe 0, danach neue Messung; die Budgets bleiben eingefroren, die Hardware-Richtwerte bleiben. Stufe 1 beginnt erst, wenn G3 nach der Nacharbeit gehalten ist.
- Ausgang von G2 laut Nachweisbericht: `Ergebnis G2: günstig` (Netzlimit 5 000 Aufgaben, ADR 0004).

Der Datenträger ist seit ADR 0002 unverändert (`lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-09); das Docker-Volume der Messdatenbank liegt unter `/var/lib/docker` auf diesem Datenträger.

Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: NVMe-SSD (`nvme0n1`, ROTA 0, Modell HP SSD EX900 250GB laut `lsblk -d -o NAME,ROTA,MODEL` auf `testbox` am 2026-12-07, Angabe aus ADR 0002). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.
