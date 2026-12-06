# ProTrack

Modularer Monolith (Kotlin, Spring Boot, Flowable, PostgreSQL). Voraussetzungen: Temurin 25, Docker; für `web/` Node 26.14.0 und pnpm 12.26.0.

- Bauen: `./gradlew build`
- Testen (Unit-Tests): `./gradlew :app:test`, Stil: `./gradlew ktlintCheck`
- Ganze Suiten, Testcontainers, Playwright und Messungen laufen auf `testbox` über `tb-run`:
  `rsync -a --delete --exclude node_modules --exclude build --exclude .gradle ./ testbox:work/protrack/`, dann
  `ssh testbox "tb-run 'protrack:<was>' -- bash -lc 'cd ~/work/protrack && <befehl>'"`
- `ci.sh` ist der einzige Einstieg für vollständige Läufe (auch für die lokale CI `tb-ci`):
  - `./ci.sh` führt alles außer Messungen aus (`./gradlew check` mit `integrationTest`, Skripttests unter `tools/tests/`, sobald `web/` existiert dessen Skript `ci`),
  - `./ci.sh fast` führt nur Unit-Tests und Lint aus,
  - `./ci.sh versions` schreibt den Versionsbericht nach `build/reports/versions/` (`gradle.md`, `web.json`) und bricht nie den Build,
  - `./ci.sh perf-smoke` führt die Messkette mit dem Datensatz `ci-small` aus.
  - Mit `PROTRACK_CI_DRY_RUN=1` zeigt `ci.sh` nur die Befehle an.
- Regel: Vor jeder Stufe und bei jedem Abhängigkeits-Update `./ci.sh versions` ausführen und den Bericht mit der Abweichungstabelle in ADR 0001 abgleichen (`docs/adr/0001-versionskombination.md`); jede Zeile `veraltet`, die dort fehlt, geht als Befund an den Auftraggeber.
- Plan und Vorgehen: `docs/superpowers/plans/`, Entscheidungen: `docs/adr/`
