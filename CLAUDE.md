# ProTrack – Hinweise für Claude

## Dokumente
- `docs/nachweise/stufe-0-nachweisbericht.md` ist generiert (`DecisionRecordTest` vergleicht exakt) – nie von Hand ändern.
- `docs/vorlagen/entscheidungen-vor-beginn.md`: 7 Spalten, Kopf endet `| Antwort | Datum | Name |` (`RepositoryLayoutTest`). Chat-Entscheidungen: Name „MR (Auftraggeber)“, Antwort endet „(Zusage im Chat, eingetragen durch Claude)“.
- Blöcke mit „wörtlich:“ (z. B. in `stufe-0-kalibrierung.md`) sind Zitate – nicht ändern, Nachträge darunter.
- Umfang einer Stufe ändern zieht nach: Roadmap §6 (Spanne + Kalender + Summe, Regeln §2/§6), `docs/nachweise/stufe-0-kalibrierung.md`, `docs/vorlagen/g5-zeitrahmen.md`; Ist-Aufwand-Zeile in `docs/nachweise/stufe-0-ist-aufwand.md`.
- Projektstand ermitteln: `docs/nachweise/stufe-0-ist-aufwand.md` (erledigte Aufgaben mit Datum), `Status:` in `docs/adr/*.md`, `docs/nachweise/sicherheitspruefungen.md`, Ergebniszeilen in `stufe-0-nachweisbericht.md`.
- Nach Meilensteinen den Block „Stand am …“ in Roadmap Abschnitt 3 und den Status im `README.md` mitziehen, mit Nachtrag in der Prüfhistorie (Roadmap Abschnitt 10).
- Strikte Roadmap: neue Anforderungen erst als Entwurf `docs/superpowers/specs/`, dann Konzept/Roadmap ändern; Code erst in der vorgesehenen Stufe.

## Prüfen
- Doku-Änderungen: `./gradlew :app:test --tests "*RepositoryLayoutTest*" :perf:test --tests "*DecisionRecordTest*"` über `tb-run` auf testbox (~40 s).
- rsync nach testbox zusätzlich `--exclude .superpowers` (Plan-Arbeitsordner).
- Gesamtlauf: `./ci.sh` (`./ci.sh fast` = nur Unit-Tests und Lint); Web einzeln: `pnpm --dir web run ci`.
- Gradle: `--rerun` hinter jede einzelne Aufgabe schreiben (`:app:test --rerun :app:integrationTest --rerun`), nicht einmal am Ende.
- `PostgresTestBase.cleanDatabase()` leert alle Tabellen samt Startdaten aus Migrationen; Startdaten nur auf einer eigens migrierten Datenbank prüfen.

## Code
- Fremdschlüssel über Modulgrenzen nur `ON DELETE RESTRICT` (`OwnershipScanner`); Aufräumen per synchronem Ereignis wie `identity.GroupDeleting`.
- Views `v_*_v1` sind Verträge (`view-contracts/*.txt`); `ViewContractTest` verbietet `CREATE OR REPLACE`, Ausnahmen nur eng benannt.
- Neuer Fehlerschlüssel: zugleich in `web/src/api/errorKeys.ts`, `web/src/locales/de/errors.json` und `errorKeys.test.ts` eintragen.
- Nach Commits von Subagenten den Trailer prüfen: `git log --format='%h %(trailers:key=Co-Authored-By,valueonly)' main..HEAD`.

## Performance
- G3/Performance-Gates zurückgestellt (E-G3-16); Messrechner ist manuelcachyPC (E-G3-17), nicht testbox. Skripte: `perf/diagnose/2026-12-15-kontrolllauf-manuelcachypc/skripte/`.
