# ProTrack

Modularer Monolith (Kotlin, Spring Boot, Flowable, PostgreSQL). Voraussetzungen: Temurin 25, Docker; für `web/` Node 26.14.0 und pnpm 12.26.0.

- Bauen: `./gradlew build`
- Testen (Unit-Tests): `./gradlew :app:test`, Stil: `./gradlew ktlintCheck`
- Ganze Suiten, Testcontainers, Playwright und Messungen laufen auf `testbox` über `tb-run`:
  `rsync -a --delete --exclude node_modules --exclude build --exclude .gradle ./ testbox:work/protrack/`, dann
  `ssh testbox "tb-run 'protrack:<was>' -- bash -lc 'cd ~/work/protrack && <befehl>'"`
- Plan und Vorgehen: `docs/superpowers/plans/`, Entscheidungen: `docs/adr/`
