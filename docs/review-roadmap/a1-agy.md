Bezug: [roadmap.md](file:///home/manuel/claude/protrack/docs/roadmap.md) · [konzept-v3.md](file:///home/manuel/claude/protrack/docs/konzept-v3.md)

### 1. Befunde

1. **Abschnitt 6 & 4 – Unterschrittener kritischer Pfad in Stufen 1–4**
   - *Problem:* Für Stufen 1–4 fehlt die Sequenz-Untergrenze aus Stufe 0; die Mindestwochen für 3 und 5 Personen sind teils physisch unmöglich.
   - *Beleg:* In Stufe 2 misst `S2-8 → S2-1 → S2-3 → S2-7` (K+G+G+M) mindestens 13 PW roh (~15 PW mit 15 %), Abschnitt 6 nennt bei 5 Personen **7 Wochen** (`28 / 4,0`). In Stufe 1 liegt `S1-2 → S1-7 → S1-6` (3×G) bei ≥15 PW roh gegenüber **11 Wochen**, in Stufe 4 `S4-1 → S4-3 → S4-4 → S4-10 → S4-9` bei ≥16 PW roh gegenüber **10 Wochen**.
   - *Korrektur:* Wie in Stufe 0 die kritische Kette je Stufe als Untergrenze ansetzen, solange Pakete unteilbar bleiben.

2. **Stufe 1 (`S1-1`–`S1-7`) & Abschnitt 4 – Versteckte UIs, blockierte Parallelisierung**
   - *Problem:* Admin- und Konfigurations-UIs fehlen beim Modul `Oberfläche` und stecken implizit in Backend-Paketen; `S1-2` sperrt fast das ganze Team.
   - *Beleg:* Nur `S1-6` nennt `Oberfläche`, obwohl `S1-1`, `S1-2`, `S1-3` und `S1-5` laut Konzept (4.3, 5.6, 8, 9) eigene UIs verlangen (Rollen/Sichtbarkeit, Typen/Felder, Listen-Editor, Filter-Baukasten). Die Zweispurigkeit „Server / Oberfläche“ (Abschnitt 4) greift so nicht; bis `S1-2` (5–10 PW) steht, laufen maximal drei Stränge (`S1-1`, `S1-2`, `S1-9`).
   - *Korrektur:* API-/Outbox-/SSE-Gerüst aus `S1-7` vorziehen und UIs von `S1-1` bis `S1-5` getrennt ausweisen.

3. **Abschnitt 2 & 6 – Zu knapper Zuschlag, fehlender Wartungsabzug**
   - *Problem:* 15–25 % decken die gelisteten Querschnitte nicht; zudem bleibt die Kapazität ab Stufe 2 trotz Eigenbetrieb ungekürzt.
   - *Beleg:* Der Zuschlag soll Review jeder KI-Änderung (15.1), Integration, Lasttest, arc42/ADR-Doku **und** Eigennutzungs-Fixes tragen. Dennoch bleibt die Kapazität für 2–3 Personen in Stufe 0–4 identisch (`1,6–1,9` bzw. `2,2–2,7`), obwohl Abschnitt 9 warnt: „Eigennutzung erzeugt laufend Korrekturarbeit“.
   - *Korrektur:* Zuschlag auf 25–35 % anheben oder ab Stufe 2 einen Wartungsabzug in der Kapazität ansetzen.

4. **Abschnitt 5 (`G5`) & 9 – Teamgröße erst nach Stufe 0 entschieden**
   - *Problem:* `G5` legt Teamgröße und Zeitrahmen erst nach Stufe 0 fest, obwohl Stufe 0 bereits ein Team benötigt und die KI-Wirkung dort kaum messbar ist.
   - *Beleg:* Abschnitt 9: „Zeitrahmen und Teamgröße legt der Auftraggeber vor Stufe 1 fest (G5)“, Abschnitt 2: „sagt wenig über die Wirkung der KI“. Zudem liefert Stufe 0 kein benutzbares Produkt (Abweichung von Konzept 15).
   - *Korrektur:* Start-Teamgröße vor Stufe 0 festlegen und Stufe 0 als produktlose Vorlaufphase formal bestätigen lassen.

5. **Stufe 1 – Eigennutzung vor `S1-8` und `S1-10`**
   - *Problem:* Produktive Eigennutzung startet ohne Anhänge und Benachrichtigungen.
   - *Beleg:* Stufe 1: „Die Eigennutzung beginnt, sobald Board und Tabelle stehen (S1-6) und die eigene Instanz läuft (S1-9). S1-4, S1-8 und S1-10 bis S1-12 folgen im laufenden Betrieb.“ Ohne Anhänge (`S1-10`) und Mails (`S1-8`) weicht das Team faktisch in Jira/Chat aus.
   - *Korrektur:* `S1-8` und `S1-10` vor Start der Eigennutzung abschließen.

6. **Stufe 0 & 1 / Konzept 12 & 14 – Fehlende Technik-Fundamente**
   - *Problem:* Verbindliche Qualitäts- und Sicherheitsanforderungen des Konzepts fehlen in den Arbeitspaketen.
   - *Beleg:* Konzept 12 und 14 fordern Rich-Text-Bereinigung, strenge CSP, Playwright-E2E und echte PostgreSQL-Tests; weder Stufe 0 noch Stufe 1 nennen diese Arbeiten explizit.
   - *Korrektur:* CI-/Testgerüst (Playwright, PostgreSQL) in Stufe 0 verankern; Rich-Text-Sanitizing und CSP `S1-2` bzw. `S1-7` zuordnen.

7. **Stufe 2 (`S2-7`) & Abschnitt 9 – Unvollständiger Usability-Test**
   - *Problem:* `S2-7` prüft das GANTT vor Release-Markierungen und Projektprofilen ohne definiertes Bestehenskriterium.
   - *Beleg:* Vorbedingung für `S2-7` sind nur `S2-2, S2-3` (ohne `S2-6`, `S2-9`). Abschnitt 9: „Anzahl der Probanden und Regel für das Bestehen sind offen.“ Mehr als zwei Durchgänge sind nicht eingerechnet.
   - *Korrektur:* `S2-6` und `S2-9` vor `S2-7` legen; Probandenzahl und Abbruchkriterium in Stufe 1 festlegen.

8. **Stufe 3 (`S3-12`) – Zu schwache Vorbedingungen für den Umstieg**
   - *Problem:* Der unumkehrbare Jira-Umstieg (`S3-12`) hängt bei parallelem Lauf von 3a/3b nicht von OIDC/2FA oder Planung ab.
   - *Beleg:* `S3-12` nennt als Vorbedingung nur `S3-5, S3-11`.
   - *Korrektur:* `S3-6` (und mindestens `S3-2`) als Vorbedingung für den Stichtag ergänzen.

### 2. Aufwand

Die **Gesamtspanne (166–393 PW)** ist am oberen Ende plausibel, am unteren ohne Team-Istwerte zu optimistisch. Die **Kalenderspannen** passen rechnerisch für 2 Personen, sind für 3 und 5 Personen in Stufen 1–4 wegen fehlender Pfad-Untergrenze, zu kleinem Zuschlag, fehlendem Wartungsabzug sowie ausgeklammerten Wartezeiten (Gates, `G4`, Jira-Parallelbetrieb) zu knapp. *(Rechenhinweis: Stufe 4 bei 5 Personen liefert `84 / 2,8 = 30,0`, die Tabelle nennt `31`.)*

**Am stärksten unterschätzt:**
1. **`S1-6` (G: 5–10 PW):** App-Shell, SSE-Invalidierung, editierbare Tabelle, Kanban-Board mit Übergangs-Rückfragen, Swimlanes, WIP-Limits, LexoRank-Sperre/Rebalancing und komplette Ticketseite sprengen 10 PW deutlich.
2. **`S1-2` (G: 5–10 PW):** Acht feste plus freie Typen, 6 Fähigkeiten, JSONB-Validierung, Feldtyp-Migration mit Probelauf (4.3), `ltree`-Hierarchie mit Vererbung, Historie und Typ-/Feld-UI sind zu groß für ein G-Paket.
3. **`S1-1` (M: 2–5 PW):** Konten, Sessions, Gruppen, wiederverwendbare Rollenschemata (13+ Aktionen), Sichtbarkeitsstufen, SQL-Rechtegrundlage und Admin-UI brauchen realistisch 6–10 PW.

**Am stärksten überschätzt:**
1. **`S3-14` (K: 1–2 PW, 2-Wochen-Zeitbox):** Nur lesende REST-Abfrage einer einzigen (der eigenen) Jira-Instanz mit Zählbericht dauert mit KI 1–3 Tage.
2. **`S4-7` (K: 1–2 PW):** Da seit `S0-3` kein Text fest im Code steht, ist die Übersetzung der Sprachdateien ins Englische samt Review unter 1 PW.
3. **`S0-6a` + `S0-6b` (4–10 PW):** Laut Konzept 5.5 ist der Automat klein und alle Kernbausteine sind identisch; für einen reinen Speicherort-Spike plus Lauf gegen den fertigen Generator (`S0-4`) sind 4–10 PW (bis 12,5 PW mit Zuschlag) überdimensioniert.

### 3. Reihenfolge

1. **Stufe 1:** API-/Outbox-/SSE-Gerüst aus `S1-7` vorziehen und parallel zu `S1-2` bauen, um den Start-Flaschenhals zu öffnen.
2. **Stufe 1:** `S1-8` und `S1-10` parallel zu `S1-6` *vor* den Start der Eigennutzung legen.
3. **Stufe 4:** Die Screenreader-Tabellenansicht des GANTT und das WCAG-Audit für Bestandsmasken aus `S4-10` ab Tag 1 parallel starten statt nach Funktionsstopp, um den Stau vor `S4-9` zu vermeiden.

### 4. Fehlt

1. **Explizite CI-/Test- und Security-Grundpakete** (Playwright, PostgreSQL-Integration, XSS-Sanitizing, CSP).
2. **Steuerungsprozess für KI-Reviews und Sicherheitsprüfungen** (Kapazitätsbindung für menschliche Prüfung nach 15.1).
3. **Saubere Trennung von Server- und UI-Paketen** inklusive API-Verträgen für paralleles Arbeiten.
4. **Eskalations- und Abbruchregeln** für `G3` (Hardware S scheitert), einen gescheiterten zweiten `S2-7`-Durchgang und überkomplexes Jira nach `S3-14`.

### 5. Urteil

Als Entscheidungsvorlage für den Auftraggeber ist die Roadmap stark, aber zur operativen Führung eines 2–5er-Teams erst tauglich, wenn versteckte UI-Umfänge getrennt, fehlende Technik-Fundamente ergänzt und die kritischen Pfad-Untergrenzen der Stufen 1 bis 4 korrigiert sind.
