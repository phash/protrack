# S1-7: REST-Regeln, Tokens im Auftrag und Ereignisse – Entwurf

Stand: 2026-12-26. Paket S1-7 der Roadmap (Stufe 1, Größe G, übergreifend, Konzept v3 §3.3, §9, §10.1, §12; Agenten-Entwurf
`2026-12-15-agenten-api-design.md`, im Folgenden „AE“). Festlegungen stammen von Claude im Auftrag „Pakete durchziehen“ (MR,
Auftraggeber, 2026-12-25) und stehen dem Auftraggeber zur Nachprüfung offen (E-S1-1).

## 1. Zweck und Aufteilung

Programme und KI-Agenten arbeiten im Auftrag eines Menschen mit ProTrack, nie mit mehr Rechten als dieser. Die Oberfläche erfährt
von Änderungen, ohne ständig nachzufragen. Das Paket entsteht in zwei Teilen mit je eigenem Merge:

- **Teil 1:** Tokens im Auftrag, `GET /api/v1/me`, Idempotenz, Grenzen für Anfragen, OpenAPI.
- **Teil 2:** Outbox mit Worker, SSE-Invalidierung, Content Security Policy, Ende-zu-Ende-Gerüst gegen einen echten Server.

## 2. Nicht-Ziele

- Audit-Log und Ratenbegrenzung: S1-12. MCP-Server: S1-13. OAuth2, Webhooks, Plugins: Stufen 3 und 4.
- Autonome Agenten mit eigener Identität. Links zwischen Tickets und Anhänge gibt es noch nicht.
- Auslieferung der Oberfläche durch den Server oder einen Webserver: S1-9.

## 3. Anti-Ziele

- Ein Token kann etwas, das sein Mensch, sein Zuschnitt oder die Agentengrenze des Projekts nicht erlaubt.
- Ein neuer Endpunkt ist für Tokens offen, weil niemand daran gedacht hat.
- Ein Klartext-Token steht in Datenbank, Protokoll, Fehlermeldung oder Adresse.
- Eine Wiederholung nach einem Abbruch legt ein Ticket doppelt an.
- Ein Ereignis nennt jemandem ein Ticket oder Projekt, das er nicht sehen darf.

## 4. Teil 1: Tokens im Auftrag

### 4.1 Token

- Name (1 bis 80 Zeichen), Projekte (Liste von 1 bis 100 oder „alle, in denen ich Mitglied bin“, beim Aufruf ausgewertet), Aktionen (Teilmenge
  der nicht gesperrten Aktionen, Vorgabe nur „ansehen“; „ansehen“ ist immer dabei), Ablauf in 1 bis 90 Tagen, Vorgabe 30.
- Zuschnitt und Ablauf ändern sich nie; dafür entsteht ein neuer Token. Höchstens 50 gültige Tokens je Konto.
- Klartext: `ptk_` und 32 Zufallsbytes in Base64url, nur in der Antwort auf das Anlegen. Gespeichert wird SHA-256; bei 256 Bit Zufall genügt
  ein schneller Hash.
- Widerruf durch den Menschen selbst oder einen Administrator, sofort wirksam und endgültig. Die Zeile bleibt, denn Historie und Kommentare
  verweisen darauf.
- Ein gesperrtes Konto macht alle seine Tokens unwirksam. Setzt jemand das Passwort über einen Link neu, werden alle Tokens des Kontos
  widerrufen; das Ändern des eigenen Passworts lässt sie bestehen.

### 4.2 Wirksame Rechte

`wirksam = Rechte des Menschen ∩ Zuschnitt ∩ Agentengrenze ∩ nicht gesperrte Aktionen` (AE 6.1, 6.4). Der Projektverwalter sieht, welche
Tokens in seinem Projekt zuletzt gewirkt haben (Name, Mensch, Zeitpunkt), und sperrt einzelne für sein Projekt oder gibt sie wieder frei.

- Jede Rechteabfrage nimmt den Handelnden (`Actor`), nicht mehr die Konto-ID. Für Menschen bleiben Ergebnis und SQL unverändert, auch der
  Wortlaut von `AccessPredicate` und die gemessenen Wege.
- Für Agenten kommt in derselben SQL-Anweisung eine Bedingung hinzu, die Zuschnitt, Grenze und Sperre über eine View prüft.
- Das Admin-Kennzeichen des Menschen gilt für Tokens nicht.

### 4.3 Endpunkte

- `Authorization: Bearer`. Mit dieser Kopfzeile zählt nur der Token, nie eine Sitzung daneben; es entsteht keine Sitzung, und CSRF entfällt. Ein
  Token in Adresse oder Körper wird nicht gelesen.
- **Offen nur auf Ansage:** Jeder Endpunkt ist für Tokens geschlossen, bis er mit seiner Aktion gekennzeichnet ist. Ein Test zählt alle Endpunkte
  auf und vergleicht mit einer eingecheckten Liste.
- Offen sind: `me`, sichtbare Projekte lesen, Tickets lesen, suchen, anlegen, bearbeiten, umhängen, Kommentare, Historie, Ablauf lesen, Übergang und
  Wiedereröffnen, Typen, Felder und Status lesen. Geschlossen sind Verwaltung, Mitglieder, Workflows ändern, Migrationen, Konten und Tokens.
- Umhängen und Sichtbarkeit brauchen „verwalten“, sobald sich Stufen ändern; das ist Tokens damit verwehrt.
- Ein Agent bearbeitet und löscht nur Kommentare desselben Tokens, auch wenn sein Mensch mehr dürfte.

### 4.4 Antworten

- Unbekannter, abgelaufener oder widerrufener Token: immer dieselbe Antwort 401 `token.invalid`.
- Fehlt ein Recht: 403 `token.forbidden` mit `cause` `user`, `token` oder `project` und der fehlenden Aktion. Ein Projekt, das der Mensch nicht sehen
  darf, antwortet 404 wie ein fehlendes. Ein Projekt, das er sieht, aber der Token nicht umfasst, nennt die Ursache.
- `GET /api/v1/me`: Konto, Art des Handelnden, bei Tokens Name, Ablauf und Zuschnitt, dazu je sichtbarem Projekt die wirksamen Aktionen.
- Historie und Kommentare nennen bei Agenten Namen des Tokens und Menschen. Die Suche filtert nach Token und zeigt dessen Namen, soweit er in
  sichtbaren Projekten gewirkt hat.

### 4.5 Idempotenz

- `Idempotency-Key` (1 bis 200 druckbare ASCII-Zeichen) bei `POST`, die etwas anlegen oder auslösen: Ticket, Kommentar, Übergang, Wiedereröffnen. Für
  Tokens Pflicht (400 `request.idempotencyKeyRequired`), für Sitzungen freiwillig. Suchen braucht keinen.
- Der Schlüssel gilt je Token, sonst je Konto, 24 Stunden. Gleiche Anfrage: gespeicherte Antwort ohne neue Wirkung, sofern der Handelnde das Recht
  noch hat. Andere Anfrage mit gleichem Schlüssel: 422 `request.idempotencyKeyReused`.
- Schlüssel, Wirkung und Antwort stehen in einer Transaktion. Gleichzeitige Wiederholungen warten aufeinander. Gespeichert werden nur Erfolge.
- `If-Match` bleibt, wie es ist (412); `PATCH`, `PUT` und `DELETE` sind dadurch wiederholbar.

### 4.6 Grenzen und offene Punkte früherer Pakete

- Ein Anfragekörper hat höchstens 2 MiB, sonst 413 `request.tooLarge`, geprüft beim Lesen, nicht nur an der Kopfzeile.
- Kindtickets und Kommentare bekommen Seiten (Vorgabe 50, höchstens 200). Kindtickets kommen ohne Beschreibung.
- Unpassendes `Accept` wird überall vor dem Schreiben abgelehnt.
- Der Wechsel eines Datentyps bleibt in einer Transaktion und endet nach 5 Minuten mit 422.
- Verliert jemand durch geänderte Rechte die Sicht, bleibt er als Verantwortlicher eingetragen (Konzept 9).

### 4.7 OpenAPI

`GET /api/v1/openapi.json` für Angemeldete, erzeugt aus den Controllern, eingecheckt unter `docs/api/openapi.json`; ein Test vergleicht beides. Jeder
Endpunkt nennt Aktion, Zugang für Tokens, Fehlerschlüssel, `If-Match` und `Idempotency-Key`. Bibliothek: springdoc, wenn Version und Lizenz zu
Spring Boot 4.2 passen, sonst eigener Erzeuger.

### 4.8 Oberfläche

- Konto: Tokens anlegen (Klartext einmal mit Kopieren), ansehen, widerrufen. Administratoren: Tokens eines Kontos ansehen und widerrufen.
- Projekteinstellungen: Tokens, die im Projekt gewirkt haben, sperren und freigeben, neben der vorhandenen Agentengrenze.

### 4.9 Umsetzung

Tokens gehören dem Modul `project`, denn ihr Zuschnitt nennt Projekte und Aktionen und `identity` kennt beide nicht. Tabellen: `access_token`,
`access_token_project`, `access_token_action`, `project_token_block`, `project_token_use` (höchstens eine Schreibung je Minute). `activity.token_id`
und Kommentare bekommen einen Fremdschlüssel mit `ON DELETE RESTRICT`.

## 5. Teil 2: Ereignisse, CSP, Ende-zu-Ende

- **Outbox:** Fachliche Änderungen schreiben ihr Ereignis in derselben Transaktion (Art, Projekt, Ticket, Handelnder, Zeit; keine Inhalte). Ein
  Worker je Server holt mit `SKIP LOCKED`, liefert mindestens einmal, wiederholt mit wachsendem Abstand und legt nach 10 Versuchen als fehlgeschlagen
  ab. Erledigtes verschwindet nach 7 Tagen.
- **SSE:** `GET /api/v1/events` sendet nur „Projekt X hat sich geändert“ und „Ticket Y hat sich geändert“. Vor jedem Senden entscheidet die heutige
  Rechteprüfung. Höchstens 5 Verbindungen je Konto; sie enden mit Sitzung, Sperre oder Widerruf. Nach einer Lücke lädt die Oberfläche neu.
- **Mehrere Server:** Benachrichtigung über `LISTEN/NOTIFY`, kein Broker.
- **CSP:** Antworten der API verbieten alles (`default-src 'none'; frame-ancestors 'none'`). Die Richtlinie der Oberfläche steht an einer Stelle im
  Repository, ohne `unsafe-inline` für Skripte, und gilt schon in der Vorschau; S1-9 liefert sie aus.
- **Ende-zu-Ende:** Playwright gegen echten Server und Datenbank in `./ci.sh`; die vorhandenen Tests mit nachgestellten Antworten bleiben.

## 6. Prüfung

- Angriffstests (Abnahme der Stufe 1): Für jede Kombination aus Recht des Menschen, Zuschnitt, Grenze und Sperre kann der Token genau die
  Schnittmenge, auf jedem offenen Endpunkt und in der Suche; keine gesperrte Aktion ist je erreichbar; es gibt keinen Token ohne Zuschnitt.
- Widerruf, Ablauf, Kontosperre und Projektsperre wirken beim nächsten Aufruf, auch während eines laufenden.
- Klartext in keiner Tabelle, keinem Protokoll und keiner Fehlermeldung.
- Idempotenz unter Gleichzeitigkeit, nach Abbruch, nach Rechteverlust und mit anderem Körper.
- Menschliche Wege: gleiche Ergebnisse, Planform-Tests unverändert grün.
- Rauchtest über REST und Browser gegen einen echten Server, samt Aktualisierung vom Stand `main`.
