# Agenten-API in Konzept und Roadmap – Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Den freigegebenen Entwurf der Agenten-API in Entscheidungsregister, Konzept v3, Roadmap, Kalibrierung und G5-Vorlage übernehmen.

**Architecture:** Nur Dokumente, kein Code (strikte Roadmap; Code entsteht in Stufe 1). Jede Aufgabe ändert ein Dokument und endet mit einem Commit. Die Entscheidungen stehen zuerst im Register, alle anderen Dokumente verweisen auf deren Nummern.

**Tech Stack:** Markdown; Prüfung über `RepositoryLayoutTest` (Gradle, auf testbox via `tb-run`).

**Spec:** `docs/superpowers/specs/2026-12-15-agenten-api-design.md` (freigegeben durch MR (Auftraggeber) am 2026-12-15, Zusage im Chat)

## Global Constraints

- Sprache Deutsch, normale Prosa, Stil der umgebenden Abschnitte.
- Chat-Entscheidungen stehen als Name „MR (Auftraggeber)“ mit „(Zusage im Chat, eingetragen durch Claude)“.
- Eigene Festlegungen von Claude sind als „Festlegung durch Claude“ bzw. „Vorschlag Claude“ gekennzeichnet.
- `docs/nachweise/stufe-0-nachweisbericht.md` nie von Hand ändern (wird generiert, `DecisionRecordTest`).
- Felder, die laut Vorlage der Auftraggeber füllt (G5-Vorlage: „Bestätigt am“, „Bestätigt von“), bleiben leer.
- Kopfzeile des Registers bleibt `| Nr. | Entscheidung | Vorschlag des Plans | Sperrt | Antwort | Datum | Name |` (7 Spalten).
- Größenklassen und Rechenregel: Roadmap Abschnitt 2 (K = 1–2 PW, M = 2–5, G = 5–10; untere Grenze +15 %, obere +25 %, auf ganze PW gerundet). Kalenderspannen: Roadmap Abschnitt 6 (untere Aufwandsgrenze ÷ obere Kapazität, obere ÷ untere Kapazität, nach außen gerundet, mindestens Untergrenze der Kette).
- Testläufe nur auf testbox über `tb-run`; rsync mit den Excludes `.mcp.json`, `.pindex`, `.claude/settings.local.json`.

## Review Focus

1. Widerspruch zwischen §10.1 (bisher „persönliche Tokens“) und neuer Regel: Jede Stelle in Konzept und Roadmap, die persönliche Tokens nennt, muss angepasst sein – Prüfung per `grep -n "persönliche Tokens"` in Task 2 und 3.
2. Rechenfehler in der neuen Spanne der Stufe 1 und den Summenzeilen – Rechnung steht ausgeschrieben im Plan; Task 3 und 4 prüfen die Zahlen gegen die Rohsumme.
3. Kalibrierung und Roadmap nennen verschiedene alte Spannen für Stufe 1 – Task 4 prüft per `grep` auf `47–115`, dass jede verbliebene Nennung als historisch erkennbar ist.
4. Registereinträge brechen die Tabelle (falsche Spaltenzahl) – Task 1 prüft die Spaltenzahl per Skript.
5. Ein KI-Agent füllt Bestätigungsfelder der G5-Vorlage aus – Task 5 prüft, dass B8 leere Felder hat.

---

### Task 1: Entscheidungsregister und Ist-Aufwand

**Files:**
- Modify: `docs/vorlagen/entscheidungen-vor-beginn.md` (neue Zeilen nach E-G3-17, vor dem Absatz „ADR 0001, 0002, 0003 und 0005 …“)
- Modify: `docs/nachweise/stufe-0-ist-aufwand.md` (neue Zeile nach der Zeile „40 (Kalibrierung …)“)

**Interfaces:**
- Produces: Nummern E-AG-1 bis E-AG-4, auf die Task 2 bis 5 verweisen.

- [ ] **Step 1: Vier Zeilen anlegen**, Spalte „Sperrt“ jeweils `S1-1b, S1-2a, S1-5, S1-7, S1-12, S1-13`, Datum `2026-12-15`, Name `MR (Auftraggeber)`, Antwort endet mit „(Zusage im Chat, eingetragen durch Claude). Entwurf `docs/superpowers/specs/2026-12-15-agenten-api-design.md`.“

| Nr. | Entscheidung (Kern) | Vorschlag | Antwort (Kern) |
|---|---|---|---|
| E-AG-1 | Was schreiben lokale Agenten zurück? | A: nur bestehende Objekte (Kommentare, Felder, Links, Anhänge, neue Tickets, Transitionen); B: zusätzlicher Wissensspeicher | A; Wissensspeicher wird mit der Anforderungsanalyse entworfen |
| E-AG-2 | Wer entscheidet, ob Agenten in ein Projekt dürfen? | 1: allein der Entwickler; 2: zusätzlich Agentengrenze je Projekt (aus / nur lesen / lesen und schreiben) | 2; Vorgabewert im Rechteschema nur durch Administratoren, Voreinstellung überall „aus“ (Festlegung durch Claude) |
| E-AG-3 | Wie wird die Agenten-API gebaut? | A: Agent-Tokens in `/api/v1` plus dünner MCP-Server; B: eigene Fassade; C: nur MCP | A; MCP-Server als S1-13 im laufenden Betrieb; harte Sperre für zustimmen, ablehnen, Release veröffentlichen, Workflow deployen, Migration starten, Plugin freigeben, verwalten, Tokens verwalten (Festlegung durch Claude) |
| E-AG-4 | Bleiben persönliche Tokens neben Agent-Tokens bestehen? | A: ja, Schutzregeln nur für Agent-Tokens; B: entfallen, jeder Token außer der Sitzung ist zugeschnitten und „im Auftrag“ | B |

- [ ] **Step 2: Ist-Aufwand-Zeile** `| Agenten-API (Entwurf, Prüfung durch Claude-Agenten, Plan zur Übernahme in Konzept und Roadmap) | Erweiterung | 0.05 | 2026-12-15 |` – Wert anpassen, falls die tatsächliche Laufzeit abweicht (Stunden ÷ 8).

- [ ] **Step 3: Spaltenzahl prüfen**

Run: `awk -F'|' '/^\| E-AG-/{print $2, NF}' docs/vorlagen/entscheidungen-vor-beginn.md`
Expected: vier Zeilen, jeweils `NF` = 9.

- [ ] **Step 4: Commit** `docs: trage Entscheidungen zur Agenten-API ein (E-AG-1 bis E-AG-4)`

---

### Task 2: Konzept v3

**Files:**
- Modify: `docs/konzept-v3.md` §1.1, §1.2, §9, §10.1, §15 (Zeile Stufe 1), §19

**Interfaces:**
- Consumes: E-AG-1 bis E-AG-4 (Task 1).

- [ ] **Step 1: §1.1 Ziele** um einen Punkt ergänzen: Lokale KI-Agenten lesen und dokumentieren im Auftrag eines Entwicklers über die API, mit feingranularen Rechten.
- [ ] **Step 2: §1.2 Nicht-Ziele** ergänzen: autonome Agenten mit eigener Identität und ein eigener Wissensspeicher für Agenten (später; Rechtemodell bleibt dafür offen).
- [ ] **Step 3: §9** neuer Punkt „**Agenten im Auftrag:**“ mit Kurzfassung von Entwurf 6.1–6.5 (Schnittmenge Entwickler ∩ Token ∩ Agentengrenze; Agentengrenze je Projekt, Voreinstellung „aus“; harte Sperre mit vollständiger Liste; Sichtbarkeit wie Entwickler) und Verweis auf den Entwurf.
- [ ] **Step 4: §10.1** „persönliche Tokens“ ersetzen durch zugeschnittene Tokens im Auftrag (Projekte, Aktionen, Ablauf höchstens 90 Tage, Widerruf); Satz zu Verlauf („Agent X im Auftrag von Y“) und mitgeliefertem MCP-Server ohne eigene Logik (Entwurf 8.2) ergänzen.
- [ ] **Step 5: §15** in der Zeile Stufe 1 „REST-API“ ergänzen um „mit Tokens im Auftrag; MCP-Server für lokale Agenten“.
- [ ] **Step 6: §19** Nachtrag „2026-12-15: Agenten-API (E-AG-1 bis E-AG-4)“ mit je einem Satz pro Entscheidung.
- [ ] **Step 7: Prüfen**

Run: `grep -n "persönliche Tokens" docs/konzept-v3.md`
Expected: keine Treffer, außer in §19 als Hinweis auf die Ersetzung.

- [ ] **Step 8: Commit** `docs(konzept): nimm Agenten im Auftrag in Konzept v3 auf (E-AG-1 bis E-AG-4)`

---

### Task 3: Roadmap

**Files:**
- Modify: `docs/roadmap.md` Stufe-1-Tabelle (Zeilen S1-1b, S1-2a, S1-5, S1-7, S1-12, neue Zeile S1-13), Satz unter der Tabelle, Abnahmekriterien Stufe 1, Abschnitt 6 (Tabelle), Abschnitt 9 (Offene Punkte), Abschnitt 10 (Prüfhistorie)

**Interfaces:**
- Consumes: E-AG-1 bis E-AG-4 (Task 1).
- Produces: neue Spanne Stufe 1 `48–118` PW und Summenzeile `174–415`, genutzt in Task 4 und 5.

- [ ] **Step 1: Paketzeilen ergänzen** gemäß Entwurf Abschnitt 9 (S1-1b Agentengrenze; S1-2a Handelnder, Auftraggeber, Token-ID in der Historie; S1-5 Filter „durch Agenten“; S1-7 Tokens im Auftrag statt persönlicher Tokens, harte Sperre, Fehlermeldung mit Ursache, `GET /api/v1/me`; S1-12 Ratenbegrenzung je Token, Audit-Einträge). Größenklassen dieser Pakete bleiben (Festlegung durch Claude: die Ergänzungen passen in die Klassen).
- [ ] **Step 2: Neue Zeile** `| S1-13 | MCP-Server für lokale Agenten, ohne eigene Logik und Rechteprüfung, Werkzeuge gegen die OpenAPI-Beschreibung getestet (10.1) | übergreifend | S1-7, S1-10 | K |`; im Satz unter der Tabelle „S1-4, S1-8 und S1-10 bis S1-12 folgen im laufenden Betrieb“ zu „S1-4, S1-8 und S1-10 bis S1-13“.
- [ ] **Step 3: Abnahmekriterium** ergänzen: „Angriffstests weisen nach, dass ein Token nie mehr kann als die Schnittmenge aus Rechten des Entwicklers, Zuschnitt des Tokens und Agentengrenze des Projekts, nie eine gesperrte Aktion ausführt und dass es keinen Token-Typ ohne Zuschnitt gibt.“
- [ ] **Step 4: Abschnitt 6** Zeile Stufe 1 und Summe neu. Rechnung (in einen Satz unter der Tabelle übernehmen): Rohsumme Stufe 1 bisher 10 M + 4 G + 1 K = 41–92 PW, ergibt 47–115; mit S1-13 (K) 42–94 PW, ×1,15 = 48,3 → 48, ×1,25 = 117,5 → 118.

| Stufe | Aufwand in PW | 2 Personen | 3 Personen | 5 Personen |
|---|---|---|---|---|
| 1 | 48–118 | 25–74 | 17–54 | 15–43 |
| Summe | 174–415 | 88–261 | 70–191 | 63–159 |

Kalender: 48 ÷ 1,9 = 25,3 → 25; 118 ÷ 1,6 = 73,75 → 74; 48 ÷ 2,7 = 17,8 → 17; 118 ÷ 2,2 = 53,6 → 54; 48 ÷ 3,6 = 13,3 → Untergrenze der Kette 15; 118 ÷ 2,8 = 42,1 → 43.

- [ ] **Step 5: Abschnitt 9** neuer Punkt nach „Konzeptteile ohne Stufe“: „**Erweiterung Agenten-API (Entscheidungen E-AG-1 bis E-AG-4, 2026-12-15):** …“ – Inhalt, Paketänderungen, Spanne Stufe 1 von 47–115 auf 48–118 PW, braucht die Bestätigung des Auftraggebers vor G5 (B8 der G5-Vorlage). Außerdem: Anforderungsanalyse ist als eigene Erweiterung angekündigt und noch nicht eingeplant.
- [ ] **Step 6: Abschnitt 10** Prüfhistorie: Zeile 2026-12-15 „Agenten-API aufgenommen (E-AG-1 bis E-AG-4)“ im Format der vorhandenen Zeilen.
- [ ] **Step 7: Prüfen**

Run: `grep -n "persönliche Tokens\|S1-13\|48–118" docs/roadmap.md`
Expected: keine Treffer für „persönliche Tokens“; S1-13 in Tabelle, Satz und Abschnitt 9; 48–118 in Abschnitt 6 und 9.

- [ ] **Step 8: Commit** `docs(roadmap): plane Agenten-API in Stufe 1 ein (E-AG-1 bis E-AG-4)`

---

### Task 4: Kalibrierung

**Files:**
- Modify: `docs/nachweise/stufe-0-kalibrierung.md` (Tabelle „Neue Spannen der Stufen 1 bis 4“, Kalenderspannen, Festlegungen)

**Interfaces:**
- Consumes: Spanne 48–118 (Task 3).

- [ ] **Step 1: Festlegung** ergänzen: „**Agenten-API:** Seit E-AG-1 bis E-AG-4 (2026-12-15) ist die alte Spanne der Stufe 1 48–118 statt 47–115 PW (Roadmap Abschnitt 6, neues Paket S1-13). Neue Spanne und Kalenderspannen sind nach derselben Regel neu gerechnet.“
- [ ] **Step 2: Zeile Stufe 1**: alt `48–118`, neu `0–118`, Rechnung `48 × 0,02 = 0,96, abgerundet 0; 118 × 1 = 118, aufgerundet 118`. Summenzeile: alt `157–371`, neu `2–376` mit ausgeschriebener Rechnung.
- [ ] **Step 3: Kalenderspannen** der Stufe 1 und der Summen nach der Regel des Dokuments neu rechnen (Stufe 1 mit G1-Hälfte: 1–120,5 PW, also 0 + 1 und 118 + 2,5); jede geänderte Zahl mit Rechnung im Text der Zeile.
- [ ] **Step 4: Prüfen**

Run: `grep -n "47–115\|115" docs/nachweise/stufe-0-kalibrierung.md`
Expected: Treffer nur dort, wo die frühere Spanne ausdrücklich als „vor E-AG“ benannt ist.

- [ ] **Step 5: Commit** `docs: rechne die Kalibrierung mit der Agenten-API neu`

---

### Task 5: G5-Vorlage, Tests, Push

**Files:**
- Modify: `docs/vorlagen/g5-zeitrahmen.md` (Tabelle „Zu bestätigen vor G5“, Zeile B2 Spanne)

- [ ] **Step 1: Zeile B8** `| B8 | Erweiterung Agenten-API (Entscheidungen E-AG-1 bis E-AG-4) | Pakete wie in Roadmap Stufe 1 ergänzt, neues Paket S1-13 (K), Spanne der Stufe 1 48–118 PW, eingerechnet |  |  |`. In B2 die Spanne „47–115 PW“ durch „47–115 PW (vor E-AG, siehe B8)“ ergänzen, nicht ersetzen.
- [ ] **Step 2: Felder prüfen**

Run: `grep -n "^| B8 " docs/vorlagen/g5-zeitrahmen.md`
Expected: Zeile endet mit `|  |  |`.

- [ ] **Step 3: Tests auf testbox**

```bash
R=$(git rev-parse --show-toplevel); P=$(basename "$R")
rsync -a --delete --exclude node_modules --exclude target --exclude .venv --exclude dist --exclude __pycache__ --exclude .mcp.json --exclude .pindex --exclude .claude/settings.local.json "$R/" testbox:work/$P/
ssh testbox "tb-run '${P}:doku-tests (cachytop)' -- bash -lc 'cd ~/work/$P && ./gradlew :app:test --tests \"*RepositoryLayoutTest*\" :perf:test --tests \"*DecisionRecordTest*\"'"
```
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Commit und Push** `docs: nimm die Agenten-API in die Vorlage zu G5 auf (B8)`; danach `git push`; tb-ci-Status des Commits prüfen (`ssh testbox tb-ci status`).
