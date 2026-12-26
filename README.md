# ProTrack

Selbst gehostetes Projekt- und Ticket-Werkzeug: Tickets, Kanban, Scrum (Backlog und Sprints) und klassische Terminplanung (GANTT) auf **einer** Datenbasis, mit konfigurierbaren Workflows.
*Self-hosted project and issue tracker: issues, Kanban, Scrum and classic scheduling (GANTT) on one shared data model, with configurable workflows.*

> **Status: Stufe 0 abgeschlossen bis auf G3, Stufe 1 begonnen, nicht benutzbar.** Bisher stehen Nachweise und Gerüst: Build mit erzwungenen Modulgrenzen, Rechteprüfung in SQL, Workflow-Laufzeit, Rechenkern, Ausdrucksprüfer, GANTT-Adapter und Weboberflächen-Gerüst. Gate G5 ist am 2026-12-18 entschieden. Stufe 1 hat begonnen: Die Pakete S1-1a (lokale Konten, Anmeldung, Sitzung, Gruppen mit Verwaltungsoberfläche) und S1-1b (Projekte, Rollen, Rechte- und Sichtbarkeitsschemata, Projektmitglieder, Agentengrenze) sind gebaut und in `main`, ebenso S1-2a (Tickets mit Typen, Hierarchie, Sichtbarkeit je Baum, Kommentaren und Historie über REST, Oberfläche bisher nur für die Typen) und S1-2b (freie Felder mit Bindung an Typen und Wechsel des Datentyps, Werte am Ticket bisher nur über REST) und S1-3 (Workflows mit Vorlagen, Versionen, Bedingungen und Listen-Editor, Status am Ticket bisher nur über REST) und S1-5 (Suche mit Filter-Baukasten und Volltext, über REST und in der Oberfläche) und der erste Teil von S1-7 (Zugangstokens für Programme und KI-Agenten im Auftrag eines Menschen, Idempotenzschlüssel, Grenzen für Anfragen, [OpenAPI-Beschreibung](docs/api/openapi.json)); es folgen Ereignisse und Echtzeit (S1-7, zweiter Teil), Ticketansicht, Tabelle und Board. Stand und offene Punkte stehen in der [Roadmap](docs/roadmap.md).

## Architektur

- Modularer Monolith in **Kotlin** auf **Spring Boot 4** (Spring Modulith). Jedes Fachmodul besitzt eigene Tabellen. Über Modulgrenzen wird nur über versionierte SQL-Leseviews gelesen, der Build bricht bei Verstößen.
- **PostgreSQL** ist die einzige Datenbank. Rechte und Sichtbarkeit werden in SQL geprüft, vor Sortierung und Paginierung.
- **Flowable** läuft eingebettet als Workflow-Laufzeit hinter einer eigenen Schnittstelle. Die Messung in Stufe 0 hat Variante B entschieden: Der Zustand steht in Tabellen, Engine-Instanzen entstehen nur für Timer und asynchrone Aktionen ([ADR 0003](docs/adr/0003-workflow-laufzeit.md)).
- **API** `/api/v1` (REST, OpenAPI) für Oberfläche, Integrationen und lokale KI-Agenten; Agenten arbeiten mit zugeschnittenen Tokens im Auftrag eines Entwicklers, dazu ein mitgelieferter MCP-Server (geplant in Stufe 1).
- Weboberfläche mit **React**, TypeScript und Vite; GANTT mit DHTMLX Gantt hinter eigenem Adapter ([ADR 0006](docs/adr/0006-gantt-bibliothek.md)). Alle Texte stehen im Übersetzungskatalog (i18next), erste Sprache ist Deutsch.

Details: [Technisches Konzept](docs/konzept-v3.md) · [Roadmap](docs/roadmap.md) · [Architekturentscheidungen](docs/adr/) · [Ausführungsplan Stufe 0](docs/superpowers/plans/)

## Entwicklung

Modularer Monolith (Kotlin, Spring Boot, Flowable, PostgreSQL). Voraussetzungen: Temurin 25, Docker; für `web/` Node 26.14.0 und pnpm 12.26.0.

- Bauen: `./gradlew build`
- Testen (Unit-Tests): `./gradlew :app:test`, Stil: `./gradlew ktlintCheck`
- Ganze Suiten, Testcontainers, Playwright und Messungen laufen auf `testbox` über `tb-run`:
  `rsync -a --delete --exclude node_modules --exclude build --exclude .gradle --exclude .superpowers ./ testbox:work/protrack/`, dann
  `ssh testbox "tb-run 'protrack:<was>' -- bash -lc 'cd ~/work/protrack && <befehl>'"`
- `ci.sh` ist der einzige Einstieg für vollständige Läufe (auch für die lokale CI `tb-ci`):
  - `./ci.sh` führt alles außer Messungen aus (`./gradlew check` mit `integrationTest`, Skripttests unter `tools/tests/`, sobald `web/` existiert dessen Skript `ci`),
  - `./ci.sh fast` führt nur Unit-Tests und Lint aus,
  - `./ci.sh versions` schreibt den Versionsbericht nach `build/reports/versions/` (`gradle.md`, `web.json`) und bricht nie den Build,
  - `./ci.sh perf-smoke` führt die Messkette mit dem Datensatz `ci-small` aus.
  - Mit `PROTRACK_CI_DRY_RUN=1` zeigt `ci.sh` nur die Befehle an.
- Regel: Vor jeder Stufe und bei jedem Abhängigkeits-Update `./ci.sh versions` ausführen und den Bericht mit der Abweichungstabelle in ADR 0001 abgleichen (`docs/adr/0001-versionskombination.md`); jede Zeile `veraltet`, die dort fehlt, geht als Befund an den Auftraggeber.
- Lokal starten: PostgreSQL bereitstellen (Vorgabe `jdbc:postgresql://localhost:5432/protrack`, Benutzer und Passwort `protrack`, änderbar über `PROTRACK_DB_URL`, `PROTRACK_DB_USER`, `PROTRACK_DB_PASSWORD`), dann `./gradlew :app:bootRun --args=--spring.profiles.active=dev` und `pnpm --dir web run dev`. Ohne aktiven Administrator steht beim Start ein Einladungslink für das Konto `admin` im Log („Kein aktiver Administrator. Einladungslink: …“); er zeigt auf `PROTRACK_BASE_URL` (Vorgabe `http://localhost:5173`, der Vite-Server leitet `/api` an Port 8080 weiter).
- Plan und Vorgehen: `docs/superpowers/plans/`, Entscheidungen: `docs/adr/`

## Lizenz

ProTrack steht unter der **GNU Affero General Public License v3.0** (`AGPL-3.0-only`), siehe [LICENSE](LICENSE). Wer eine geänderte Fassung als Netzdienst anbietet, muss den Quelltext dieser Fassung den Nutzern zugänglich machen.

Alle verwendeten Bibliotheken stehen unter Lizenzen, die mit der AGPL-3.0 verträglich sind: Apache-2.0, MIT, BSD, EPL-2.0 mit Classpath-Ausnahme bzw. LGPL-2.1 als Wahl, EDL-1.0. Hinweise zu Drittkomponenten stehen in [NOTICE](NOTICE) und [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
