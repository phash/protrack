# Drittkomponenten und Lizenzen

Stand: 2026-12-06, ergänzt 2026-12-25 (commonmark-java, OWASP Java HTML Sanitizer, jsoup) und 2026-12-26 (springdoc-openapi, json-schema-validator). Erhoben aus `:app` und `:perf` (`runtimeClasspath`, Lizenzangaben der POM-Dateien) und `web/` (`pnpm licenses list`). Vor jedem Release neu erheben.

## Laufzeit Server (`runtimeClasspath`)

| Lizenz | Komponenten (Auswahl) | Verträglich mit AGPL-3.0 |
|---|---|---|
| Apache-2.0 | Spring Framework, Spring Boot, Spring Modulith, Flowable 8.0.0, Kotlin stdlib, Jackson 3, Flyway, HikariCP, MyBatis (über Flowable), Log4j-API, OWASP Java HTML Sanitizer (`com.googlecode.owasp-java-html-sanitizer:owasp-java-html-sanitizer`) | ja (Apache-2.0 → GPLv3/AGPLv3); NOTICE-Dateien in Binärverteilungen mitliefern |
| MIT | SLF4J, Checker Framework qual | ja |
| BSD-2-Clause | PostgreSQL JDBC (`org.postgresql:postgresql`), commonmark-java (`org.commonmark:commonmark`, `commonmark-ext-gfm-tables`, `commonmark-ext-gfm-strikethrough`) | ja |
| EDL-1.0 (BSD-3-Clause) | `jakarta.activation-api`, `angus-activation` | ja |
| EPL-2.0 mit GPL-2.0 Classpath Exception | `jakarta.annotation-api`, `jakarta.mail-api`, `angus-mail` | ja, über die Secondary-License-/Classpath-Regel |
| EPL-2.0 oder LGPL-2.1 (Wahl) | Logback (`logback-classic`, `logback-core`) | ja, unter LGPL-2.1 gewählt |

Flowable-Starter-Artefakte (`flowable-spring-boot-starter-process`, `flowable-spring-boot-autoconfigure`) tragen keine Lizenz im POM; das Flowable-Projekt steht unter Apache-2.0.

## Laufzeit Weboberfläche (`dependencies`)

Alle 32 Pakete stehen unter MIT, darunter React, react-dom, react-router, i18next, react-i18next und `@svar-ui/react-gantt` (MIT-Kern).

## Nur Build und Test (wird nicht verteilt)

- Server: JUnit 6 (EPL-2.0), AssertJ, Testcontainers, jsoup (MIT), ArchUnit, Kotest (Apache-2.0), springdoc-openapi mit Swagger Core (`org.springdoc:springdoc-openapi-starter-webmvc-api`, `io.swagger.core.v3`), json-schema-validator (`com.networknt:json-schema-validator`, alle Apache-2.0), ktlint (MIT). springdoc erzeugt nur im Test `docs/api/openapi.json`; `ShippedArtefactTest` prüft, dass es nicht ausgeliefert wird.
- Web: überwiegend MIT, dazu Apache-2.0 (TypeScript, Playwright), ISC, BSD-2/3-Clause, BlueOak-1.0.0 (`lru-cache`, `minimatch`), MPL-2.0 (`lightningcss`), CC-BY-4.0 (`caniuse-lite`, Daten).

## Nicht verwendet

- `wx-react-gantt` (GPLv3, abgekündigt) ist ausgeschlossen.
- bpmn-js (eigene Lizenz mit Wasserzeichen-Pflicht) wird erst nach der Lizenzprüfung (Gate G4) eingebaut.
